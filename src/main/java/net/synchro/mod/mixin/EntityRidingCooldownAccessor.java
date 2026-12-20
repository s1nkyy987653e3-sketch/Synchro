package net.synchro.mod.mixin;

import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Entity.class)
public interface EntityRidingCooldownAccessor {
    @Accessor("ridingCooldown") int synchro$getRidingCooldown();
    @Accessor("ridingCooldown") void synchro$setRidingCooldown(int ticks);
}
