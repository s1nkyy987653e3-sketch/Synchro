package net.synchro.mod.entity;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public final class SynchroEntities {
    public static final EntityType<SynchroDummyEntity> DUMMY = Registry.register(
            Registries.ENTITY_TYPE, Identifier.of("synchro", "dummy"),
            EntityType.Builder.create(SynchroDummyEntity::new, SpawnGroup.MISC)
                    .dimensions(0.6f, 1.95f).trackingTickInterval(1).disableSaving().disableSummon()
                    .build("synchro:dummy"));

    public static final EntityType<TrapGuardEntity> TRAP_GUARD = Registry.register(
            Registries.ENTITY_TYPE, Identifier.of("synchro", "trap_guard"),
            EntityType.Builder.create(TrapGuardEntity::new, SpawnGroup.MISC)
                    .dimensions(0.6f,1.95f).trackingTickInterval(1).disableSaving().disableSummon()
                    .build("synchro:trap_guard"));
    public static final EntityType<TwoFacedBossEntity> TWO_FACED = Registry.register(
            Registries.ENTITY_TYPE, Identifier.of("synchro", "two_faced"),
            EntityType.Builder.create(TwoFacedBossEntity::new, SpawnGroup.MISC)
                    .dimensions(1.4f, 2.7f).trackingTickInterval(1).disableSaving().disableSummon()
                    .build("synchro:two_faced"));
    private SynchroEntities() {}

    public static void register() {
        FabricDefaultAttributeRegistry.register(DUMMY, ZombieEntity.createZombieAttributes());
        FabricDefaultAttributeRegistry.register(TRAP_GUARD, ZombieEntity.createZombieAttributes());
        FabricDefaultAttributeRegistry.register(TWO_FACED, net.minecraft.entity.passive.IronGolemEntity.createIronGolemAttributes());
    }
}
