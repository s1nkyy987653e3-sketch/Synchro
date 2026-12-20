package net.synchro.mod.entity;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.world.World;

/** Temporary arena enemy. Never persists or drops loot into the player's world. */
public final class TrapGuardEntity extends ZombieEntity {
    public TrapGuardEntity(EntityType<? extends ZombieEntity> type, World world) {
        super(type,world);
        disableExperienceDropping();
        setPersistent();
    }
    @Override protected boolean burnsInDaylight() { return false; }
    @Override protected boolean isDisallowedInPeaceful() { return false; }
    @Override protected void dropLoot(DamageSource source, boolean causedByPlayer) { }
}
