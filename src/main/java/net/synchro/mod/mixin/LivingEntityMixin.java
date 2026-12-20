package net.synchro.mod.mixin;

import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.synchro.mod.entity.SynchroDummyEntity;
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

    @Unique private boolean synchro$isParticipant() {
        return !((LivingEntity) (Object) this).getWorld().isClient
                && ((Object) this instanceof ServerPlayerEntity || (Object) this instanceof SynchroDummyEntity);
    }

    @Inject(method = "damage", at = @At("HEAD"))
    private void synchro$beforeDamage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if (synchro$isParticipant()) synchro$damageHealth.push(((LivingEntity) (Object) this).getHealth());
    }

    @Inject(method = "damage", at = @At("RETURN"))
    private void synchro$afterDamage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if (synchro$isParticipant()) SoulLinkService.afterDamage((LivingEntity) (Object) this, synchro$damageHealth.pop(), source);
    }

    @Inject(method = "heal", at = @At("HEAD"))
    private void synchro$beforeHeal(float amount, CallbackInfo ci) {
        if (synchro$isParticipant()) synchro$healingHealth.push(((LivingEntity) (Object) this).getHealth());
    }

    @Inject(method = "heal", at = @At("RETURN"))
    private void synchro$afterHeal(float amount, CallbackInfo ci) {
        if (synchro$isParticipant()) SoulLinkService.afterHealing((LivingEntity) (Object) this, synchro$healingHealth.pop());
    }
}
