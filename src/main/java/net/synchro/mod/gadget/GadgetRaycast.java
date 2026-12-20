package net.synchro.mod.gadget;

import java.util.Optional;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/** Server-side raycasts, refusing paths that would touch unloaded chunks. */
public final class GadgetRaycast {
    private GadgetRaycast() {}

    public record Ray(Vec3d start, Vec3d end, BlockHitResult blockHit) {}

    public static Ray cast(ServerPlayerEntity player, double range, RaycastContext.ShapeType shape) {
        ServerWorld world = player.getServerWorld();
        Vec3d start = player.getEyePos();
        Vec3d end = start.add(player.getRotationVec(1.0f).multiply(range));
        if (!chunksLoaded(world, start, end)) return null;
        BlockHitResult hit = world.raycast(new RaycastContext(start, end, shape, RaycastContext.FluidHandling.NONE, player));
        return new Ray(start, end, hit);
    }

    public static boolean chunksLoaded(ServerWorld world, Vec3d start, Vec3d end) {
        int minX = Math.min(BlockPos.ofFloored(start).getX() >> 4, BlockPos.ofFloored(end).getX() >> 4);
        int maxX = Math.max(BlockPos.ofFloored(start).getX() >> 4, BlockPos.ofFloored(end).getX() >> 4);
        int minZ = Math.min(BlockPos.ofFloored(start).getZ() >> 4, BlockPos.ofFloored(end).getZ() >> 4);
        int maxZ = Math.max(BlockPos.ofFloored(start).getZ() >> 4, BlockPos.ofFloored(end).getZ() >> 4);
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) if (!world.isChunkLoaded(x, z)) return false;
        return true;
    }

    public static boolean hitsBeforeBlock(Ray ray, LivingEntity target) {
        if (ray == null) return false;
        Optional<Vec3d> hit = target.getBoundingBox().expand(0.15).raycast(ray.start(), ray.end());
        if (hit.isEmpty() && target.getBoundingBox().expand(0.15).contains(ray.start())) return true;
        if (hit.isEmpty()) return false;
        return ray.blockHit().getType() == HitResult.Type.MISS
                || ray.start().squaredDistanceTo(hit.get()) < ray.start().squaredDistanceTo(ray.blockHit().getPos());
    }
}
