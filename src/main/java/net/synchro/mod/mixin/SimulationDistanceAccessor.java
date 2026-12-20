package net.synchro.mod.mixin;

import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.SimulationDistanceLevelPropagator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(SimulationDistanceLevelPropagator.class)
public interface SimulationDistanceAccessor {
    @Invoker("add") <T> void synchro$add(ChunkTicketType<T> type, ChunkPos pos, int level, T argument);
    @Invoker("remove") <T> void synchro$remove(ChunkTicketType<T> type, ChunkPos pos, int level, T argument);
}
