package net.synchro.mod.gametest;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeverBlock;
import net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.synchro.mod.gadget.GrappleService;
import net.synchro.mod.gadget.MagnetService;
import net.synchro.mod.item.SynchroItems;
import net.synchro.mod.session.SessionManager;

public final class GadgetGameTests implements FabricGameTest {
    private static ServerPlayerEntity player(TestContext c) {
        ServerPlayerEntity p = c.createMockCreativeServerPlayerInWorld();
        BlockPos pos = c.getAbsolutePos(new BlockPos(2, 2, 2));
        p.refreshPositionAndAngles(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        return p;
    }
    private static Vec3d center(TestContext c, int x, int y, int z) {
        return Vec3d.ofCenter(c.getAbsolutePos(new BlockPos(x, y, z)));
    }
    private static void command(ServerPlayerEntity p, String s) {
        p.getServer().getCommandManager().executeWithPrefix(p.getCommandSource().withLevel(2).withSilent(), s);
    }
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void magnetPullAndOcclusion(TestContext c) {
        ServerPlayerEntity p = player(c);
        command(p, "synchro test_dummy");
        var session = SessionManager.find(p.getUuid());
        c.assertTrue(session != null, "missing linked dummy");
        var target = session.second();
        Vec3d pos = center(c, 2, 2, 7);
        target.setPosition(pos.x, pos.y - .5, pos.z);
        p.lookAt(EntityAnchor.EYES, target.getBoundingBox().getCenter());
        target.fallDistance = 8;
        MagnetService.pullTick(p);
        c.assertTrue(target.getVelocity().lengthSquared() > 0, "magnet did not pull target");
        c.assertTrue(target.fallDistance == 0, "magnet did not reset fall distance");
        target.setVelocity(Vec3d.ZERO);
        c.setBlockState(2, 3, 5, Blocks.STONE);
        c.setBlockState(2, 2, 5, Blocks.STONE);
        MagnetService.pullTick(p);
        c.assertTrue(target.getVelocity().lengthSquared() == 0, "magnet pulled through wall");
        command(p, "synchro clear_dummy");
        c.complete();
    }
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void magnetActivatesLever(TestContext c) {
        ServerPlayerEntity p = player(c);
        c.setBlockState(2, 2, 7, Blocks.STONE);
        c.setBlockState(2, 3, 7, Blocks.LEVER);
        p.lookAt(EntityAnchor.EYES, center(c, 2, 3, 7));
        MagnetService.onUse(p);
        c.assertTrue(c.getBlockState(new BlockPos(2, 3, 7)).get(LeverBlock.POWERED), "lever not powered");
        MagnetService.clear(p.getUuid());
        c.complete();
    }
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void grappleAttachPullCancel(TestContext c) {
        ServerPlayerEntity p = player(c);
        p.setStackInHand(Hand.MAIN_HAND, new ItemStack(SynchroItems.GRAPPLE));
        c.setBlockState(2, 3, 7, Blocks.STONE);
        p.lookAt(EntityAnchor.EYES, center(c, 2, 3, 7));
        c.assertTrue(GrappleService.toggle(p, Hand.MAIN_HAND), "grapple did not attach");
        p.fallDistance = 8;
        GrappleService.tick(p.getServer());
        c.assertTrue(p.getVelocity().lengthSquared() > 0, "grapple did not pull");
        c.assertTrue(p.fallDistance == 0, "grapple did not reset fall distance");
        p.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
        GrappleService.tick(p.getServer());
        c.assertTrue(!GrappleService.isActive(p), "grapple persisted after item change");
        GrappleService.clear(p);
        c.complete();
    }
}
