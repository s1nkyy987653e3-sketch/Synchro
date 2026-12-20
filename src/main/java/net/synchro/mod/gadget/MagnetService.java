package net.synchro.mod.gadget;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.block.AbstractPressurePlateBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ButtonBlock;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.PressurePlateBlock;
import net.minecraft.block.WeightedPressurePlateBlock;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.event.GameEvent;
import net.synchro.mod.session.SessionManager;

/** All methods execute on the logical server. */
public final class MagnetService {
    public static final double RANGE = 18.0;
    private static final Map<UUID, Long> LAST_SWITCH = new HashMap<>();
    private static final Map<UUID, UUID> LOCKS = new HashMap<>();
    private MagnetService() {}

    public static void onUse(ServerPlayerEntity player) {
        if (player.isSpectator() || !player.isAlive() || player.hasVehicle()) return;
        long now = player.getServerWorld().getTime();
        Long previous = LAST_SWITCH.get(player.getUuid());
        if (previous != null && now - previous < 6) return;
        if (net.synchro.mod.dungeon.DungeonService.activateRaftSwitch(player,true)) return;
        if (net.synchro.mod.dungeon.DungeonService.activateTrap(player,true)) return;
        GadgetRaycast.Ray ray = GadgetRaycast.castMagnet(player, RANGE, RaycastContext.ShapeType.OUTLINE);
        if (ray == null || ray.blockHit().getType() != HitResult.Type.BLOCK) return;
        LivingEntity partner = partner(player);
        if (partner != null && GadgetRaycast.hitsBeforeBlock(ray, partner)) return;
        BlockHitResult hit = ray.blockHit();
        ServerWorld world = player.getServerWorld();
        BlockPos pos = hit.getBlockPos();
        BlockState state = world.getBlockState(pos);
        Block block = state.getBlock();
        if (!(block instanceof LeverBlock || block instanceof ButtonBlock || block instanceof AbstractPressurePlateBlock)) return;
        if (!player.canModifyBlocks() || !world.canPlayerModifyAt(player, pos)) return;
        LAST_SWITCH.put(player.getUuid(), now);
        if (block instanceof LeverBlock || block instanceof ButtonBlock) {
            state.onUse(world, player, hit);
            return;
        }
        BlockState powered;
        if (state.contains(PressurePlateBlock.POWERED)) powered = state.with(PressurePlateBlock.POWERED, true);
        else if (state.contains(WeightedPressurePlateBlock.POWER)) powered = state.with(WeightedPressurePlateBlock.POWER, 15);
        else return;
        if (powered.equals(state)) return;
        world.setBlockState(pos, powered, Block.NOTIFY_ALL);
        world.updateNeighborsAlways(pos, block);
        world.updateNeighborsAlways(pos.down(), block);
        world.scheduleBlockTick(pos, block, 20);
        world.playSound(null, pos, SoundEvents.BLOCK_STONE_PRESSURE_PLATE_CLICK_ON, SoundCategory.BLOCKS, 0.3f, 0.6f);
        world.emitGameEvent(player, GameEvent.BLOCK_ACTIVATE, pos);
    }

    public static void pullTick(ServerPlayerEntity player) {
        if (!player.isAlive() || player.isSpectator() || player.hasVehicle()) { release(player); return; }
        if (net.synchro.mod.boss.BossEncounter.pull(player)) { release(player); return; }
        LivingEntity target = partner(player);
        if (target == null || !target.isAlive() || target.isRemoved() || target.getWorld() != player.getWorld()
                || target.hasVehicle() || target.hasPassengers()) { release(player); return; }
        ServerWorld world = player.getServerWorld();
        Vec3d eye = player.getEyePos();
        Vec3d center = target.getBoundingBox().getCenter();
        Vec3d direction = player.getRotationVec(1.0f).normalize();
        Vec3d offset = center.subtract(eye);
        double along = offset.dotProduct(direction);
        boolean locked = target.getUuid().equals(LOCKS.get(player.getUuid()));
        double radius = locked ? 3.0 : 1.8;
        double sideways = offset.subtract(direction.multiply(along)).lengthSquared();
        if (along < 0 || offset.lengthSquared() > RANGE * RANGE || sideways > radius * radius
                || !GadgetRaycast.chunksLoaded(world, eye, center)) { release(player); return; }
        BlockHitResult visibility = GadgetRaycast.magnetRaycast(world, player, eye, center, RaycastContext.ShapeType.COLLIDER);
        if (visibility.getType() != HitResult.Type.MISS) { release(player); return; }
        if (!locked) {
            LOCKS.put(player.getUuid(), target.getUuid());
            Vec3d v = target.getVelocity();
            target.setVelocity(v.x, Math.max(0, v.y), v.z);
        }
        target.fallDistance = 0;
        // Keep the target's centre ahead of the eyes, shortening the point if a wall is close.
        Vec3d end = eye.add(direction.multiply(2.5));
        BlockHitResult near = world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, player));
        double distance = near.getType() == HitResult.Type.BLOCK ? Math.max(0.5, eye.distanceTo(near.getPos()) - 0.4) : 2.5;
        Vec3d desired = eye.add(direction.multiply(distance));
        Vec3d velocity = target.getVelocity().multiply(0.65).add(desired.subtract(center).multiply(0.14));
        if (!locked && velocity.y < 0) velocity = new Vec3d(velocity.x, 0, velocity.z);
        if (velocity.lengthSquared() > 0.65 * 0.65) velocity = velocity.normalize().multiply(0.65);
        target.setVelocity(velocity);
        target.velocityModified = true;
        if (target instanceof ServerPlayerEntity targetPlayer && targetPlayer.networkHandler != null)
            targetPlayer.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(target));
        if (player.age % 4 == 0) {
            Vec3d midpoint = eye.add(center).multiply(0.5);
            world.spawnParticles(ParticleTypes.ELECTRIC_SPARK, midpoint.x, midpoint.y, midpoint.z, 2, 0.05, 0.05, 0.05, 0.0);
        }
    }

    public static void release(ServerPlayerEntity player) { LOCKS.remove(player.getUuid()); }
    private static LivingEntity partner(ServerPlayerEntity player) {
        var session = SessionManager.find(player.getUuid());
        return session == null ? null : session.partner(player.getUuid());
    }
    public static void clear(UUID player) { LAST_SWITCH.remove(player); LOCKS.remove(player); }
    public static void clearAll() { LAST_SWITCH.clear(); LOCKS.clear(); }
}
