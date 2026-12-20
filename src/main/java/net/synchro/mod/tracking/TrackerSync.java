package net.synchro.mod.tracking;

import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;
import net.synchro.mod.mixin.ServerChunkManagerAccessor;
import net.synchro.mod.mixin.ServerChunkLoadingManagerAccessor;
import net.synchro.mod.mixin.ServerEntityTrackerAccessor;

public final class TrackerSync {
    private TrackerSync() {}
    public static boolean synchronizeNow(ServerWorld world, Entity entity) {
        var manager=((ServerChunkManagerAccessor)world.getChunkManager()).synchro$getChunkLoadingManager();
        Object tracker=((ServerChunkLoadingManagerAccessor)manager).synchro$getEntityTrackers().get(entity.getId());
        if (!(tracker instanceof ServerEntityTrackerAccessor accessor)) return false;
        ((TrackerPositionSync)accessor.synchro$getEntry()).synchro$syncPositionNow();
        return true;
    }
}
