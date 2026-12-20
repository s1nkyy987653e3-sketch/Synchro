package net.synchro.mod.item;

import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public final class SynchroItems {
    public static final KineticMagnetItem MAGNET = register("kinetic_magnet", new KineticMagnetItem(new Item.Settings().maxCount(1)));
    public static final EnergyGrappleItem GRAPPLE = register("energy_grapple", new EnergyGrappleItem(new Item.Settings().maxCount(1)));
    private SynchroItems() {}

    private static <T extends Item> T register(String name, T item) {
        return Registry.register(Registries.ITEM, Identifier.of("synchro", name), item);
    }

    public static void register() { }
}
