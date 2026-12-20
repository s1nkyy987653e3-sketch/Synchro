package net.synchro.mod.mixin;

import net.minecraft.server.world.ChunkTicket;
import net.minecraft.server.world.ChunkTicketManager;
import net.minecraft.util.collection.SortedArraySet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ChunkTicketManager.class)
public interface ChunkTicketManagerAccessor {
    @Accessor("simulationDistanceTracker") net.minecraft.world.SimulationDistanceLevelPropagator synchro$getSimulationTracker();
    @Invoker("getTicketSet") SortedArraySet<ChunkTicket<?>> synchro$getTicketSet(long pos);
}
