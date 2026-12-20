package net.synchro.mod.mixin;

import java.util.function.Consumer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.TrackedPosition;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.EntityPositionS2CPacket;
import net.minecraft.server.network.EntityTrackerEntry;
import net.synchro.mod.carry.ThrowTracking;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityTrackerEntry.class)
public abstract class EntityTrackerEntryMixin implements net.synchro.mod.tracking.TrackerPositionSync {
    @Shadow @Final private Entity entity;
    @Shadow @Final private TrackedPosition trackedPos;
    @Shadow @Final private Consumer<Packet<?>> receiver;

    @Inject(method = "tick", at = @At("HEAD"))
    private void synchro$syncThrownPosition(CallbackInfo ci) {
        if (!ThrowTracking.consume(entity)) return;
        synchro$syncPositionNow();
    }

    @Override public void synchro$syncPositionNow() {
        // Set the same baseline on the server as the absolute packet installs on clients.
        // Otherwise the next relative movement packet would be applied to a different origin.
        trackedPos.setPos(entity.getPos());
        receiver.accept(new EntityPositionS2CPacket(entity));
    }
}
