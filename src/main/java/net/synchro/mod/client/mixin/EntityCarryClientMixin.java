package net.synchro.mod.client.mixin;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.util.math.Vec3d;
import net.synchro.mod.client.ClientCarryState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class EntityCarryClientMixin {
    @Inject(method = "getPassengerAttachmentPos(Lnet/minecraft/entity/Entity;Lnet/minecraft/entity/EntityDimensions;F)Lnet/minecraft/util/math/Vec3d;", at = @At("RETURN"), cancellable = true)
    private void synchro$shoulderClient(Entity passenger, EntityDimensions dimensions, float scale, CallbackInfoReturnable<Vec3d> cir) {
        Entity carrier = (Entity) (Object) this;
        if (!carrier.getWorld().isClient) return;
        var state = ClientCarryState.get(carrier.getId());
        if (state != null && state.passengerId() == passenger.getId()) cir.setReturnValue(new Vec3d(0, carrier.getHeight() + 0.05, 0));
    }
}
