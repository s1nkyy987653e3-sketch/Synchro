package net.synchro.mod.carry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPassengersSetS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.synchro.mod.network.CarryStatePayload;
import net.synchro.mod.network.ThrowRequestPayload;
import net.synchro.mod.session.SessionManager;
import net.synchro.mod.session.SessionManager.Session;

/** Server-thread confined. One unique token per mount prevents stale throw requests. */
public final class CarryService {
    private static final Map<UUID, Carry> CARRIES = new HashMap<>();
    private static final Map<UUID, Long> LAST_ATTEMPT = new HashMap<>();
    // Weak keys avoid retaining unloaded entities. A grace belongs only to the
    // original carrier and is never used to bypass normal interaction checks.
    private static final Map<LivingEntity, RecentThrow> RECENT_THROWS = new java.util.WeakHashMap<>();
    private record RecentThrow(UUID carrier, net.minecraft.registry.RegistryKey<net.minecraft.world.World> dimension, long tick) {}
    private static long nextToken;
    private static final double MAX_REACH_SQUARED = 9.0;
    private CarryService() {}
    public record Carry(ServerPlayerEntity carrier, LivingEntity passenger, Session session, long token) {}

    public static Carry find(ServerPlayerEntity carrier) { return CARRIES.get(carrier.getUuid()); }
    public static boolean isCarrying(Entity carrier, Entity passenger) {
        if (!(carrier instanceof ServerPlayerEntity player)) return false;
        Carry carry = find(player);
        return carry != null && carry.passenger() == passenger && passenger.getVehicle() == carrier;
    }

    public static boolean pickup(ServerPlayerEntity carrier, LivingEntity passenger, Hand hand) {
        Session session = SessionManager.find(carrier.getUuid());
        if (hand != Hand.MAIN_HAND || !carrier.getMainHandStack().isEmpty() || session == null
                || session.partner(carrier.getUuid()) != passenger || carrier == passenger
                || !carrier.isAlive() || !passenger.isAlive() || carrier.isSpectator()
                || passenger instanceof PlayerEntity player && player.isSpectator()
                || carrier.getWorld() != passenger.getWorld() || carrier.squaredDistanceTo(passenger) > MAX_REACH_SQUARED
                || !carrier.canSee(passenger) || carrier.isSneaking() || carrier.hasVehicle() || carrier.hasPassengers()
                || passenger.hasVehicle() || passenger.hasPassengers() || find(carrier) != null) return false;
        // Check the passenger's entire bounding box at shoulder height before mounting.
        Vec3d shoulder = carrier.getPos().add(0, carrier.getHeight() + 0.05, 0);
        if (!spaceFor(passenger, shoulder)) return false;
        RecentThrow recent=RECENT_THROWS.get(passenger);
        long elapsed=recent==null ? -1 : carrier.getServerWorld().getTime()-recent.tick();
        boolean rethrowPickup=recent!=null && recent.carrier().equals(carrier.getUuid())
                && recent.dimension().equals(carrier.getWorld().getRegistryKey()) && elapsed>=0 && elapsed<60;
        boolean mounted;
        if (rethrowPickup) {
            // Clear only for this validated mount attempt; do not bypass any other
            // canStartRiding/canAddPassenger checks or change cooldown for vehicles.
            var cooldown=(net.synchro.mod.mixin.EntityRidingCooldownAccessor)passenger;
            int previous=cooldown.synchro$getRidingCooldown();
            cooldown.synchro$setRidingCooldown(0);
            try { mounted=passenger.startRiding(carrier); }
            finally { cooldown.synchro$setRidingCooldown(previous); }
        } else mounted=passenger.startRiding(carrier);
        if (!mounted) return false;
        RECENT_THROWS.remove(passenger);
        Carry carry = new Carry(carrier, passenger, session, ++nextToken);
        CARRIES.put(carrier.getUuid(), carry);
        carrier.updatePassengerPosition(passenger);
        publish(carry, true);
        syncPassengers(carry);
        return true;
    }

    public static boolean throwPassenger(ServerPlayerEntity carrier, ThrowRequestPayload request) {
        Carry carry = find(carrier);
        if (!valid(carry) || carry.token() != request.token() || carry.passenger().getId() != request.passengerId()
                || carrier.isSpectator() || carrier.isSneaking()) return false;
        long tick = carrier.getServerWorld().getTime();
        Long last = LAST_ATTEMPT.get(carrier.getUuid());
        if (last != null && tick - last < 4) return false;
        LAST_ATTEMPT.put(carrier.getUuid(), tick);
        Vec3d look = carrier.getRotationVec(1.0f);
        Vec3d horizontal = new Vec3d(look.x, 0, look.z).normalize();
        if (horizontal.lengthSquared() < 1.0e-6) horizontal = new Vec3d(0, 0, 1);
        Vec3d release = carrier.getPos().add(horizontal.multiply(1.0)).add(0, carrier.getHeight() + 0.1, 0);
        Vec3d shoulder = carrier.getPos().add(0, carrier.getHeight() + 0.05, 0);
        if (!carrier.getServerWorld().isChunkLoaded(BlockPos.ofFloored(release))
                || !spaceAlong(carry.passenger(), shoulder, release)) return false;
        LivingEntity passenger = carry.passenger();
        end(carry, release);
        RECENT_THROWS.put(passenger,new RecentThrow(carrier.getUuid(),carrier.getWorld().getRegistryKey(),tick));
        passenger.setVelocity(look.multiply(1.25).add(0, 0.35, 0));
        net.synchro.mod.boss.BossEncounter.thrown(carrier,passenger);
        passenger.velocityModified = true;
        // The tracker sends an absolute position with its relative-movement baseline reset.
        ThrowTracking.request(passenger);
        carrier.getServerWorld().getChunkManager().sendToOtherNearbyPlayers(passenger,
                new EntityVelocityUpdateS2CPacket(passenger));
        if (passenger instanceof ServerPlayerEntity player && player.networkHandler != null) {
            player.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(passenger));
        }
        return true;
    }

    public static void tick(MinecraftServer server) {
        for (Carry carry : new ArrayList<>(CARRIES.values())) {
            if (carry.carrier().getServer() != server) continue;
            if (!valid(carry)) {
                end(carry, null);
            } else if (carry.carrier().isSneaking()) {
                Vec3d landing = findLanding(carry);
                if (landing != null) end(carry, landing);
            }
        }
    }

    public static void releaseSession(Session session) {
        for (Carry carry : new ArrayList<>(CARRIES.values())) {
            if (carry.session() == session) end(carry, findLanding(carry));
        }
    }

    public static void onTracking(Entity tracked, ServerPlayerEntity viewer) {
        for (Carry carry : CARRIES.values()) {
            if (tracked == carry.carrier() || tracked == carry.passenger()) send(viewer, state(carry, true));
        }
    }

    private static boolean valid(Carry c) {
        return c != null && c.carrier().isAlive() && c.passenger().isAlive()
                && !c.carrier().isRemoved() && !c.passenger().isRemoved()
                && c.passenger().getVehicle() == c.carrier()
                && c.carrier().getWorld() == c.passenger().getWorld()
                && SessionManager.find(c.carrier().getUuid()) == c.session()
                && c.session().partner(c.carrier().getUuid()) == c.passenger();
    }

    private static void end(Carry carry, Vec3d release) {
        if (!CARRIES.remove(carry.carrier().getUuid(), carry)) return;
        LAST_ATTEMPT.remove(carry.carrier().getUuid());
        if (carry.passenger().getVehicle() == carry.carrier()) {
            carry.passenger().stopRiding();
            syncPassengers(carry);
            if (release != null && !carry.passenger().isRemoved()) carry.passenger().requestTeleport(release.x, release.y, release.z);
        } else {
            syncPassengers(carry);
        }
        publish(carry, false);
    }

    private static Vec3d findLanding(Carry carry) {
        ServerWorld world = carry.carrier().getServerWorld();
        double[][] offsets = {{1.2, 0}, {-1.2, 0}, {0, 1.2}, {0, -1.2}};
        for (double[] offset : offsets) {
            Vec3d pos = carry.carrier().getPos().add(offset[0], 0, offset[1]);
            BlockPos feet = BlockPos.ofFloored(pos);
            BlockPos floor = feet.down();
            if (world.isChunkLoaded(feet) && world.isChunkLoaded(floor)
                    && world.getBlockState(floor).isSolidBlock(world, floor)
                    && world.getFluidState(feet).isEmpty() && world.getFluidState(feet.up()).isEmpty()
                    && spaceFor(carry.passenger(), pos)) return pos;
        }
        return null;
    }

    private static boolean spaceFor(LivingEntity passenger, Vec3d pos) {
        Box box = passenger.getBoundingBox().offset(pos.subtract(passenger.getPos()));
        return passenger.getWorld().isSpaceEmpty(passenger, box);
    }

    private static boolean spaceAlong(LivingEntity passenger, Vec3d start, Vec3d end) {
        Box startBox = passenger.getBoundingBox().offset(start.subtract(passenger.getPos()));
        return passenger.getWorld().isSpaceEmpty(passenger, startBox.stretch(end.subtract(start)));
    }

    private static CarryStatePayload state(Carry c, boolean active) {
        return new CarryStatePayload(c.carrier().getId(), active ? c.passenger().getId() : -1, active ? c.token() : 0);
    }
    private static void send(ServerPlayerEntity player, CarryStatePayload payload) {
        if (player.networkHandler != null && ServerPlayNetworking.canSend(player, CarryStatePayload.ID)) ServerPlayNetworking.send(player, payload);
    }
    private static HashSet<ServerPlayerEntity> viewers(Carry carry) {
        HashSet<ServerPlayerEntity> viewers = new HashSet<>(PlayerLookup.tracking(carry.carrier()));
        viewers.add(carry.carrier());
        if (carry.passenger() instanceof ServerPlayerEntity player) viewers.add(player);
        return viewers;
    }

    private static void syncPassengers(Carry carry) {
        EntityPassengersSetS2CPacket packet = new EntityPassengersSetS2CPacket(carry.carrier());
        for (ServerPlayerEntity viewer : viewers(carry)) {
            if (viewer.networkHandler != null) viewer.networkHandler.sendPacket(packet);
        }
    }

    private static void publish(Carry carry, boolean active) {
        CarryStatePayload payload = state(carry, active);
        viewers(carry).forEach(player -> send(player, payload));
    }
}
