package net.synchro.mod.gametest;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.synchro.mod.entity.SynchroDummyEntity;
import net.synchro.mod.session.SessionManager;

public final class DummyGameTests implements FabricGameTest {
    private static ServerPlayerEntity playerAt(TestContext context, int x, int y, int z) {
        ServerPlayerEntity player = context.createMockCreativeServerPlayerInWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(x, y, z));
        player.refreshPositionAndAngles(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
        return player;
    }

    private static void command(ServerPlayerEntity player, String command) {
        player.getServer().getCommandManager().executeWithPrefix(player.getCommandSource().withLevel(2).withSilent(), command);
    }

    private static SynchroDummyEntity linkedDummy(TestContext context, ServerPlayerEntity player) {
        var session = SessionManager.find(player.getUuid());
        context.assertTrue(session != null, "test_dummy did not create a session");
        context.assertTrue(session.second() instanceof SynchroDummyEntity, "the partner is not a dummy");
        return (SynchroDummyEntity) session.second();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void commandsAndHit(TestContext context) {
        ServerPlayerEntity player = playerAt(context, 2, 2, 2);
        command(player, "synchro test_dummy");
        SynchroDummyEntity dummy = linkedDummy(context, player);
        context.assertTrue(!dummy.isSilent(), "dummy hurt sound is muted");
        float initial = player.getHealth();
        dummy.damage(context.getWorld().getDamageSources().playerAttack(player), 4.0f);
        context.assertTrue(player.getHealth() < initial, "player did not receive mirrored damage");
        context.assertTrue(Math.abs(player.getHealth() - dummy.getHealth()) < 0.001f, "health differs after hit");
        command(player, "synchro test_dummy");
        context.assertTrue(SessionManager.find(player.getUuid()).second() == dummy, "duplicate command replaced dummy");
        command(player, "synchro clear_dummy");
        context.assertTrue(SessionManager.find(player.getUuid()) == null, "clear_dummy did not unlink");
        context.assertTrue(dummy.isRemoved(), "clear_dummy did not remove the dummy");
        context.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void lethalDummyDamageEndsSession(TestContext context) {
        ServerPlayerEntity player = playerAt(context, 2, 2, 2);
        command(player, "synchro test_dummy");
        SynchroDummyEntity dummy = linkedDummy(context, player);
        dummy.damage(context.getWorld().getDamageSources().playerAttack(player), 100.0f);
        context.assertTrue(player.getHealth() <= 0.0f, "fatal dummy damage did not affect player");
        context.assertTrue(dummy.isRemoved(), "fatal dummy damage did not remove dummy");
        context.assertTrue(SessionManager.find(player.getUuid()) == null, "fatal damage did not end session");
        context.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120)
    public void actualFall(TestContext context) {
        for (int x = 0; x < 6; x++) for (int z = 0; z < 6; z++) context.setBlockState(x, 0, z, Blocks.STONE);
        ServerPlayerEntity player = playerAt(context, 2, 2, 2);
        command(player, "synchro test_dummy");
        SynchroDummyEntity dummy = linkedDummy(context, player);
        dummy.setPosition(dummy.getX(), dummy.getY() + 7.0, dummy.getZ());
        float initial = player.getHealth();
        context.runAtTick(60, () -> {
            context.assertTrue(dummy.isOnGround(), "dummy did not land: pos=" + dummy.getPos() + " removed=" + dummy.isRemoved() + " hp=" + dummy.getHealth() + " session=" + (SessionManager.find(player.getUuid()) != null));
            context.assertTrue(dummy.getHealth() < initial, "fall did not damage the dummy");
            context.assertTrue(Math.abs(player.getHealth() - dummy.getHealth()) < 0.001f, "fall damage was not mirrored");
            command(player, "synchro clear_dummy");
            context.assertTrue(dummy.isRemoved() && SessionManager.find(player.getUuid()) == null, "cleanup failed");
            context.complete();
        });
    }
}
