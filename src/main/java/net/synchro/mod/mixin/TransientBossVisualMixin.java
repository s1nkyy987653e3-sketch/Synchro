package net.synchro.mod.mixin;

import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.synchro.mod.boss.BossVisuals;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Temporary display entities belong to an in-memory dungeon, not the saved world. */
@Mixin(Entity.class)
public abstract class TransientBossVisualMixin {
    @Inject(method = {"saveNbt", "saveSelfNbt"}, at = @At("HEAD"), cancellable = true)
    private void synchro$dontSaveBossVisual(NbtCompound nbt, CallbackInfoReturnable<Boolean> result) {
        if (BossVisuals.isTransient((Entity)(Object)this)) result.setReturnValue(false);
    }
}
