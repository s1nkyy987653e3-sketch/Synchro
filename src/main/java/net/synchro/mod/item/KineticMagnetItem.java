package net.synchro.mod.item;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;
import net.synchro.mod.gadget.MagnetService;

public final class KineticMagnetItem extends Item {
    public KineticMagnetItem(Settings settings) { super(settings); }

    public static void begin(World world, PlayerEntity player, Hand hand) {
        if (player.isSpectator() || !player.isAlive()) return;
        player.setCurrentHand(hand);
        if (!world.isClient && player instanceof ServerPlayerEntity serverPlayer) {
            MagnetService.release(serverPlayer);
            MagnetService.onUse(serverPlayer);
        }
    }

    @Override public TypedActionResult<ItemStack> use(World world, PlayerEntity player, Hand hand) {
        if (player.isSpectator() || !player.isAlive()) return TypedActionResult.fail(player.getStackInHand(hand));
        begin(world, player, hand);
        return TypedActionResult.consume(player.getStackInHand(hand));
    }

    @Override public int getMaxUseTime(ItemStack stack, LivingEntity user) { return 72000; }

    @Override public void usageTick(World world, LivingEntity user, ItemStack stack, int remainingUseTicks) {
        if (!world.isClient && user instanceof ServerPlayerEntity player) MagnetService.pullTick(player);
    }
    @Override public void onStoppedUsing(ItemStack stack, World world, LivingEntity user, int remainingUseTicks) {
        if (!world.isClient && user instanceof ServerPlayerEntity player) MagnetService.release(player);
    }

}
