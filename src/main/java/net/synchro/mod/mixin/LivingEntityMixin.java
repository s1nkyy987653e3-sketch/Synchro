package net.synchro.mod.mixin;

import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.synchro.mod.soul.SoulLinkService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Unique private final Deque<Float> synchro$damageHealth = new ArrayDeque<>();
    @Unique private final Deque<Float> synchro$healingHealth = new ArrayDeque<>();

    @Inject(method = "damage", at = @At("HEAD"))
    private void synchro$beforeDamage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerPlayerEntity player) synchro$damageHealth.push(player.getHealth());
    }

    @Inject(method = "damage", at = @At("RETURN"))
    private void synchro$afterDamage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerPlayerEntity player) {
            SoulLinkService.afterDamage(player, synchro$damageHealth.pop(), source);
        }
    }

    @Inject(method = "heal", at = @At("HEAD"))
    private void synchro$beforeHeal(float amount, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayerEntity player) synchro$healingHealth.push(player.getHealth());
    }

    @Inject(method = "heal", at = @At("RETURN"))
    private void synchro$afterHeal(float amount, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayerEntity player) {
            SoulLinkService.afterHealing(player, synchro$healingHealth.pop());
        }
    }
}
