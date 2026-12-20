package net.synchro.mod.mixin;

import net.minecraft.server.network.EntityTrackerEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.server.world.ServerChunkLoadingManager$EntityTracker")
public interface ServerEntityTrackerAccessor {
    @Accessor("entry") EntityTrackerEntry synchro$getEntry();
}
