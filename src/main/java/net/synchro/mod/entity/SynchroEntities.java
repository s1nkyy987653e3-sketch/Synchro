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

    private SynchroEntities() {}

    public static void register() {
        FabricDefaultAttributeRegistry.register(DUMMY, ZombieEntity.createZombieAttributes());
    }
}
