package net.synchro.mod.item;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;
import net.synchro.mod.gadget.GrappleService;

public final class EnergyGrappleItem extends Item {
    public EnergyGrappleItem(Settings settings) { super(settings); }

    public static void toggle(World world, PlayerEntity player, Hand hand) {
        if (!world.isClient && player instanceof ServerPlayerEntity serverPlayer) GrappleService.toggle(serverPlayer, hand);
    }

    @Override public TypedActionResult<ItemStack> use(World world, PlayerEntity player, Hand hand) {
        if (player.isSpectator() || !player.isAlive()) return TypedActionResult.fail(player.getStackInHand(hand));
        toggle(world, player, hand);
        return TypedActionResult.success(player.getStackInHand(hand), world.isClient);
    }
}
