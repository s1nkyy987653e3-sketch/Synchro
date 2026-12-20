package net.synchro.mod.dungeon.trial;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.synchro.mod.carry.CarryService;

/** Server-side vertical current. The owning trial decides when and where it is active. */
public final class WindCurrent {
    public static final double ACCELERATION = 0.12;
    public static final double MAX_UPWARD_SPEED = 0.42;
    private WindCurrent() {}

    /** Applies one tick of lift to one free participant inside the column. */
    public static boolean apply(ServerWorld world, Box column, LivingEntity entity) {
        if (entity.getWorld()!=world || !entity.isAlive() || entity.isRemoved() || entity.hasVehicle()
                || entity instanceof PlayerEntity player && player.isSpectator()
                || !column.contains(entity.getBoundingBox().getCenter())) return false;
        Vec3d velocity=entity.getVelocity();
        // Arrest a fall smoothly without touching horizontal motion. A faster
        // upward impulse (e.g. a throw) is never slowed by the current.
        double vertical=Math.max(velocity.y, Math.min(MAX_UPWARD_SPEED, Math.max(-ACCELERATION,velocity.y)+ACCELERATION));
        entity.setVelocity(velocity.x,vertical,velocity.z);
        entity.velocityModified=true;
        entity.fallDistance=0;
        if (entity instanceof ServerPlayerEntity player) {
            var carry=CarryService.find(player);
            if (carry!=null && CarryService.isCarrying(player,carry.passenger())) carry.passenger().fallDistance=0;
            if (player.networkHandler!=null) player.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(player));
        }
        return true;
    }
}
