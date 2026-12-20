package net.synchro.mod.gadget;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.world.World;
import net.synchro.mod.item.EnergyGrappleItem;
import net.synchro.mod.item.KineticMagnetItem;
import net.synchro.mod.item.SynchroItems;

/** Routes vanilla block/entity interaction packets through the same server-authoritative use logic. */
public final class GadgetInteractions {
    private GadgetInteractions() {}
    public static ActionResult use(PlayerEntity player, World world, Hand hand) {
        ItemStack held = player.getStackInHand(hand);
        if (!(held.isOf(SynchroItems.MAGNET) || held.isOf(SynchroItems.GRAPPLE))) return ActionResult.PASS;
        if (!player.isAlive() || player.isSpectator()) return ActionResult.FAIL;
        if (held.isOf(SynchroItems.MAGNET)) KineticMagnetItem.begin(world, player, hand);
        else EnergyGrappleItem.toggle(world, player, hand);
        return ActionResult.SUCCESS;
    }
}
