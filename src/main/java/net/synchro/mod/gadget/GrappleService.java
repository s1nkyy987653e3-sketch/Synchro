package net.synchro.mod.gadget;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.synchro.mod.item.SynchroItems;

/** Temporary server-thread-only grapple anchors; no persistent world modifications. */
public final class GrappleService {
    public static final double RANGE = 22.0;
    private static final int MAX_TICKS = 200;
    private static final Map<UUID, Anchor> ACTIVE = new HashMap<>();
    private static final Map<UUID, Long> LAST_TOGGLE = new HashMap<>();
    private GrappleService() {}
    public record Anchor(ServerPlayerEntity player, ServerWorld world, BlockPos pos, Block block,
                         Direction face, Vec3d hit, Hand hand, long started) {}

    public static boolean isActive(ServerPlayerEntity player) { return ACTIVE.containsKey(player.getUuid()); }

    public static boolean toggle(ServerPlayerEntity player, Hand hand) {
        if (!player.isAlive() || player.isSpectator() || !player.getStackInHand(hand).isOf(SynchroItems.GRAPPLE)) return false;
        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        Long previous = LAST_TOGGLE.get(player.getUuid());
        if (previous != null && now - previous < 2) return false;
        LAST_TOGGLE.put(player.getUuid(), now);
        if (ACTIVE.remove(player.getUuid()) != null) {
            player.sendMessage(Text.translatable("message.synchro.grapple_detached"), true);
            return true;
        }
        if (player.hasVehicle() || player.hasPassengers() || player.isSneaking()) return false;
        GadgetRaycast.Ray ray = GadgetRaycast.cast(player, RANGE, RaycastContext.ShapeType.COLLIDER);
        if (ray == null || ray.blockHit().getType() != HitResult.Type.BLOCK) return false;
        BlockHitResult hit = ray.blockHit();
        BlockState state = world.getBlockState(hit.getBlockPos());
        if (!state.isSideSolidFullSquare(world, hit.getBlockPos(), hit.getSide())) return false;
        ACTIVE.put(player.getUuid(), new Anchor(player, world, hit.getBlockPos().toImmutable(), state.getBlock(),
                hit.getSide(), hit.getPos(), hand, now));
        player.sendMessage(Text.translatable("message.synchro.grapple_attached"), true);
        return true;
    }

    public static void tick(MinecraftServer server) {
        for (Anchor anchor : new ArrayList<>(ACTIVE.values())) {
            ServerPlayerEntity player = anchor.player();
            if (player.getServer() != server) continue;
            ServerWorld world = anchor.world();
            if (!player.isAlive() || player.isRemoved() || player.isSpectator() || player.isSneaking()
                    || player.hasVehicle() || player.hasPassengers() || player.getWorld() != world
                    || !player.getStackInHand(anchor.hand()).isOf(SynchroItems.GRAPPLE)
                    || world.getTime() - anchor.started() > MAX_TICKS || !world.isChunkLoaded(anchor.pos())) {
                cancel(player);
                continue;
            }
            BlockState state = world.getBlockState(anchor.pos());
            if (state.getBlock() != anchor.block() || !state.isSideSolidFullSquare(world, anchor.pos(), anchor.face())) {
                cancel(player);
                continue;
            }
            Vec3d eye = player.getEyePos();
            Vec3d beyondFace = anchor.hit().add(-anchor.face().getOffsetX() * 0.05,
                    -anchor.face().getOffsetY() * 0.05, -anchor.face().getOffsetZ() * 0.05);
            if (eye.squaredDistanceTo(anchor.hit()) > RANGE * RANGE || !GadgetRaycast.chunksLoaded(world, eye, beyondFace)) {
                cancel(player);
                continue;
            }
            BlockHitResult visibility = world.raycast(new RaycastContext(eye, beyondFace, RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE, player));
            if (visibility.getType() != HitResult.Type.BLOCK || !visibility.getBlockPos().equals(anchor.pos())) {
                cancel(player);
                continue;
            }
            player.fallDistance = 0;
            Vec3d delta = anchor.hit().subtract(eye);
            if (delta.lengthSquared() <= 1.4 * 1.4) {
                cancel(player);
                continue;
            }
            Vec3d velocity = player.getVelocity().multiply(0.65).add(delta.normalize().multiply(0.22));
            if (velocity.lengthSquared() > 0.75 * 0.75) velocity = velocity.normalize().multiply(0.75);
            player.setVelocity(velocity);
            player.velocityModified = true;
            if (player.networkHandler != null) player.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(player));
            if (player.age % 4 == 0) {
                Vec3d mid = eye.add(anchor.hit()).multiply(0.5);
                world.spawnParticles(ParticleTypes.END_ROD, mid.x, mid.y, mid.z, 2, 0.05, 0.05, 0.05, 0.0);
            }
        }
    }

    public static void cancel(ServerPlayerEntity player) { ACTIVE.remove(player.getUuid()); }
    public static void clear(ServerPlayerEntity player) { cancel(player); LAST_TOGGLE.remove(player.getUuid()); }
    public static void clearAll() { ACTIVE.clear(); LAST_TOGGLE.clear(); }
}
