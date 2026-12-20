package net.synchro.mod.mixin;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.util.math.Vec3d;
import net.synchro.mod.carry.CarryService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class EntityCarryMixin {
    @Inject(method = "getPassengerAttachmentPos(Lnet/minecraft/entity/Entity;Lnet/minecraft/entity/EntityDimensions;F)Lnet/minecraft/util/math/Vec3d;", at = @At("RETURN"), cancellable = true)
    private void synchro$shoulder(Entity passenger, EntityDimensions dimensions, float scale, CallbackInfoReturnable<Vec3d> cir) {
        Entity carrier = (Entity) (Object) this;
        if (!carrier.getWorld().isClient && CarryService.isCarrying(carrier, passenger)) {
            cir.setReturnValue(new Vec3d(0, carrier.getHeight() + 0.05, 0));
        }
    }
}
