package net.synchro.mod.mixin;

import net.minecraft.server.world.ServerChunkLoadingManager;
import net.minecraft.server.world.ServerChunkManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ServerChunkManager.class)
public interface ServerChunkManagerAccessor {
    @Accessor("ticketManager") net.minecraft.server.world.ChunkTicketManager synchro$getTicketManager();
    @Accessor("chunkLoadingManager") ServerChunkLoadingManager synchro$getChunkLoadingManager();
}
