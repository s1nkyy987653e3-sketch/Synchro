package net.synchro.mod.entity;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.world.World;
import net.synchro.mod.dungeon.DungeonService;

/** Immobile arena guardian. The server-side encounter owns its vulnerability and attacks. */
public final class TwoFacedBossEntity extends IronGolemEntity {
    public TwoFacedBossEntity(EntityType<? extends IronGolemEntity> type, World world) {
        super(type,world);
        setPersistent();
        experiencePoints=0;
    }
    @Override protected void initGoals() { }
    @Override public boolean damage(DamageSource source, float amount) {
        if (getWorld().isClient || amount<=0) return false;
        return DungeonService.hitBoss(this,source.getAttacker());
    }
}
