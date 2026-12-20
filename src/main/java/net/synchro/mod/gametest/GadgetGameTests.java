package net.synchro.mod.gametest;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeverBlock;
import net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.entity.effect.StatusEffects;
import net.synchro.mod.soul.SoulLinkService;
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
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void softLockArrestsFallAndTracksView(TestContext c) {
        ServerPlayerEntity p = player(c);
        command(p, "synchro test_dummy");
        var target = SessionManager.find(p.getUuid()).second();
        Vec3d pos = center(c, 3, 2, 7);
        target.setPosition(pos.x, pos.y - .5, pos.z);
        p.lookAt(EntityAnchor.EYES, center(c, 2, 3, 7));
        target.setVelocity(0, -2, 0);
        target.fallDistance = 20;
        MagnetService.pullTick(p);
        c.assertTrue(target.getVelocity().y >= 0 && target.fallDistance == 0, "soft lock did not arrest fall");
        c.assertTrue(target.getVelocity().z < 0, "soft lock did not pull near miss");
        target.setVelocity(Vec3d.ZERO);
        p.lookAt(EntityAnchor.EYES, center(c, 2, 5, 7));
        MagnetService.pullTick(p);
        c.assertTrue(target.getVelocity().y > 0, "soft lock did not follow raised view");
        MagnetService.release(p);
        command(p, "synchro clear_dummy");
        c.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void grapplePartialBlocksAndStableTension(TestContext c) {
        ServerPlayerEntity p = player(c);
        p.setStackInHand(Hand.MAIN_HAND, new ItemStack(SynchroItems.GRAPPLE));
        for (var block : new net.minecraft.block.Block[] {Blocks.OAK_LEAVES, Blocks.OAK_FENCE, Blocks.OAK_SLAB}) {
            GrappleService.clear(p);
            c.setBlockState(2, 3, 7, block);
            p.lookAt(EntityAnchor.EYES, center(c, 2, 3, 7).add(0, -.25, 0));
            c.assertTrue(GrappleService.toggle(p, Hand.MAIN_HAND), "cannot anchor on " + block);
            c.setBlockState(2, 3, 5, Blocks.STONE);
            GrappleService.tick(p.getServer());
            c.assertTrue(GrappleService.isActive(p), "false line-of-sight break on " + block);
            c.setBlockState(2, 3, 5, Blocks.AIR);
        }
        p.setSneaking(true);
        GrappleService.tick(p.getServer());
        c.assertTrue(!GrappleService.isActive(p), "sneaking did not detach");
        GrappleService.clear(p);
        c.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void partnerTotemSavesLethalDummyDamage(TestContext c) {
        ServerPlayerEntity p = player(c);
        command(p, "synchro test_dummy");
        var session = SessionManager.find(p.getUuid());
        var dummy = session.second();
        p.setStackInHand(Hand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        dummy.damage(c.getWorld().getDamageSources().generic(), 100);
        c.assertTrue(SessionManager.find(p.getUuid()) == session, "totem failed to preserve link");
        c.assertTrue(p.isAlive() && dummy.isAlive(), "totem failed to save both participants");
        c.assertTrue(p.getHealth() == 1 && dummy.getHealth() == 1 && session.health().current() == 1, "totem health is not shared one");
        c.assertTrue(p.getOffHandStack().isEmpty(), "totem was not consumed");
        c.assertTrue(p.hasStatusEffect(StatusEffects.REGENERATION) && dummy.hasStatusEffect(StatusEffects.ABSORPTION), "totem effects missing");
        command(p, "synchro clear_dummy");
        c.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120)
    public void sharedTotemFromEitherPlayer(TestContext c) {
        ServerPlayerEntity first = player(c);
        ServerPlayerEntity second = player(c);
        first.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
        second.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
        var session = SessionManager.link(first, second);
        SoulLinkService.initialize(session);
        second.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        for (int x = 0; x < 6; x++) for (int z = 0; z < 6; z++) c.setBlockState(x, 1, z, Blocks.STONE);
        c.runAtTick(80, () -> {
            c.assertTrue(first.damage(c.getWorld().getDamageSources().generic(), 100), "lethal damage was not accepted");
            c.assertTrue(first.isAlive() && second.isAlive(), "partner totem did not save players");
            c.assertTrue(first.getHealth() == 1 && second.getHealth() == 1, "health not shared after totem: " + first.getHealth() + ", " + second.getHealth() + ", pool=" + session.health().current());
            c.assertTrue(second.getMainHandStack().isEmpty(), "partner totem not consumed");
            SessionManager.unlink(first.getUuid());
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void magnetSeesThroughGlassAndBarsButNotStone(TestContext c) {
        ServerPlayerEntity p = player(c);
        command(p, "synchro test_dummy");
        var dummy = SessionManager.find(p.getUuid()).second();
        Vec3d target = center(c, 2, 2, 7);
        dummy.setPosition(target.x, target.y - .5, target.z);
        p.lookAt(EntityAnchor.EYES, dummy.getBoundingBox().getCenter());
        for (var block : new net.minecraft.block.Block[] {Blocks.GLASS, Blocks.IRON_BARS}) {
            c.setBlockState(2, 2, 5, block);
            c.setBlockState(2, 3, 5, block);
            dummy.setVelocity(Vec3d.ZERO);
            dummy.fallDistance = 10;
            MagnetService.release(p);
            MagnetService.pullTick(p);
            c.assertTrue(dummy.fallDistance == 0 && dummy.getVelocity().lengthSquared() > 0,
                    "magnet failed to see target through " + block);
        }
        c.setBlockState(2, 2, 5, Blocks.STONE);
        c.setBlockState(2, 3, 5, Blocks.STONE);
        dummy.setVelocity(Vec3d.ZERO);
        MagnetService.pullTick(p);
        c.assertTrue(dummy.getVelocity().lengthSquared() == 0, "magnet pulled through stone");
        command(p, "synchro clear_dummy");
        c.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void magnetActivatesLeverThroughGlass(TestContext c) {
        ServerPlayerEntity p = player(c);
        c.setBlockState(2, 2, 7, Blocks.STONE);
        c.setBlockState(2, 3, 7, Blocks.LEVER);
        c.setBlockState(2, 3, 5, Blocks.GLASS);
        p.lookAt(EntityAnchor.EYES, center(c, 2, 3, 7));
        MagnetService.onUse(p);
        c.assertTrue(c.getBlockState(new BlockPos(2, 3, 7)).get(LeverBlock.POWERED), "lever behind glass not activated");
        MagnetService.clear(p.getUuid());
        c.complete();
    }

}
