package net.synchro.mod.entity;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.mob.HuskEntity;
import net.minecraft.world.World;

/** A no-AI husk keeps normal gravity, collision and damage handling. */
public final class SynchroDummyEntity extends HuskEntity {
    public SynchroDummyEntity(EntityType<? extends HuskEntity> type, World world) {
        super(type, world);
        setAiDisabled(true);
        setSilent(true);
        setPersistent();
        experiencePoints = 0;
    }
    @Override
    protected boolean isDisallowedInPeaceful() { return false; }

    @Override
    protected boolean canConvertInWater() { return false; }
}
