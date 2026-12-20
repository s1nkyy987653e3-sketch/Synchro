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
    private MagnetService() {}

    public static void onUse(ServerPlayerEntity player) {
        if (player.isSpectator() || !player.isAlive() || player.hasVehicle()) return;
        long now = player.getServerWorld().getTime();
        Long previous = LAST_SWITCH.get(player.getUuid());
        if (previous != null && now - previous < 6) return;
        GadgetRaycast.Ray ray = GadgetRaycast.cast(player, RANGE, RaycastContext.ShapeType.OUTLINE);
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
        if (!player.isAlive() || player.isSpectator() || player.hasVehicle()) return;
        LivingEntity target = partner(player);
        if (target == null || !target.isAlive() || target.isRemoved() || target.getWorld() != player.getWorld()
                || target.hasVehicle() || target.hasPassengers()) return;
        GadgetRaycast.Ray ray = GadgetRaycast.cast(player, RANGE, RaycastContext.ShapeType.OUTLINE);
        if (!GadgetRaycast.hitsBeforeBlock(ray, target)) return;
        Vec3d toPlayer = player.getEyePos().subtract(target.getBoundingBox().getCenter());
        double distance = toPlayer.length();
        if (distance > 1.5) {
            Vec3d velocity = target.getVelocity().multiply(0.65).add(toPlayer.normalize().multiply(0.18));
            if (velocity.lengthSquared() > 0.65 * 0.65) velocity = velocity.normalize().multiply(0.65);
            target.setVelocity(velocity);
            target.velocityModified = true;
            if (target instanceof ServerPlayerEntity targetPlayer && targetPlayer.networkHandler != null)
                targetPlayer.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(target));
        }
        if (!target.isOnGround() && target.fallDistance > 0) target.fallDistance = 0;
        if (player.age % 4 == 0) {
            Vec3d midpoint = ray.start().add(target.getBoundingBox().getCenter()).multiply(0.5);
            player.getServerWorld().spawnParticles(ParticleTypes.ELECTRIC_SPARK, midpoint.x, midpoint.y, midpoint.z, 2, 0.05, 0.05, 0.05, 0.0);
        }
    }

    private static LivingEntity partner(ServerPlayerEntity player) {
        var session = SessionManager.find(player.getUuid());
        return session == null ? null : session.partner(player.getUuid());
    }
    public static void clear(UUID player) { LAST_SWITCH.remove(player); }
    public static void clearAll() { LAST_SWITCH.clear(); }
}
