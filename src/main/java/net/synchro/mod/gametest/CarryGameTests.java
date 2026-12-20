package net.synchro.mod.gametest;

import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.synchro.mod.soul.SoulLinkService;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.synchro.mod.carry.CarryService;
import net.synchro.mod.entity.SynchroDummyEntity;
import net.synchro.mod.network.ThrowRequestPayload;
import net.synchro.mod.session.SessionManager;

public final class CarryGameTests implements FabricGameTest {
    private static ServerPlayerEntity setup(TestContext context) {
        for (int x = -1; x <= 7; x++) for (int z = -1; z <= 7; z++) context.setBlockState(x, 1, z, Blocks.STONE);
        ServerPlayerEntity player = context.createMockCreativeServerPlayerInWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(2, 2, 2));
        player.refreshPositionAndAngles(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        player.getServer().getCommandManager().executeWithPrefix(player.getCommandSource().withLevel(2).withSilent(), "synchro test_dummy");
        context.assertTrue(SessionManager.find(player.getUuid()) != null, "no dummy session");
        return player;
    }

    private static SynchroDummyEntity pickUp(TestContext context, ServerPlayerEntity player) {
        SynchroDummyEntity dummy = (SynchroDummyEntity) SessionManager.find(player.getUuid()).second();
        ActionResult result = UseEntityCallback.EVENT.invoker().interact(player, context.getWorld(), Hand.MAIN_HAND, dummy, null);
        context.assertTrue(result == ActionResult.SUCCESS, "pickup callback returned " + result);
        context.assertTrue(dummy.getVehicle() == player, "dummy is not riding player");
        context.assertTrue(CarryService.find(player) != null, "carry state missing");
        context.assertTrue(dummy.getY() >= player.getY() + player.getHeight() - 0.4,
                "passenger was not positioned above the carrier: " + dummy.getPos());
        return dummy;
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void pickupThrowAndRejectStale(TestContext context) {
        ServerPlayerEntity player = setup(context);
        SynchroDummyEntity dummy = pickUp(context, player);
        long token = CarryService.find(player).token();
        context.assertTrue(!CarryService.throwPassenger(player, new ThrowRequestPayload(dummy.getId(), token + 1)), "accepted stale token");
        context.assertTrue(dummy.getVehicle() == player, "invalid request dismounted dummy");
        Vec3d expected = player.getRotationVec(1).multiply(1.25).add(0, .35, 0);
        context.assertTrue(CarryService.throwPassenger(player, new ThrowRequestPayload(dummy.getId(), token)), "valid throw failed");
        context.assertTrue(dummy.getVehicle() == null, "dummy still riding after throw");
        context.assertTrue(dummy.getVelocity().squaredDistanceTo(expected) < 1e-8, "incorrect throw impulse: " + dummy.getVelocity());
        context.assertTrue(!CarryService.throwPassenger(player, new ThrowRequestPayload(dummy.getId(), token)), "duplicate throw accepted");
        SessionManager.unlink(player.getUuid());
        context.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void carryLinkedPlayer(TestContext context) {
        ServerPlayerEntity carrier = context.createMockCreativeServerPlayerInWorld();
        ServerPlayerEntity passenger = context.createMockCreativeServerPlayerInWorld();
        BlockPos base = context.getAbsolutePos(new BlockPos(2, 2, 2));
        carrier.refreshPositionAndAngles(base.getX() + 0.5, base.getY(), base.getZ() + 0.5, 0, 0);
        passenger.refreshPositionAndAngles(base.getX() + 2.0, base.getY(), base.getZ() + 0.5, 0, 0);
        var session = SessionManager.link(carrier, passenger);
        SoulLinkService.initialize(session);
        carrier.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.STICK));
        context.assertTrue(!CarryService.pickup(carrier, passenger, Hand.MAIN_HAND), "pickup with item succeeded");
        carrier.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
        ActionResult result = UseEntityCallback.EVENT.invoker().interact(carrier, context.getWorld(), Hand.MAIN_HAND, passenger, null);
        context.assertTrue(result == ActionResult.SUCCESS && passenger.getVehicle() == carrier, "linked player was not mounted");
        var carry = CarryService.find(carrier);
        context.assertTrue(CarryService.throwPassenger(carrier, new ThrowRequestPayload(passenger.getId(), carry.token())), "player throw failed");
        context.assertTrue(passenger.getVehicle() == null && passenger.getVelocity().lengthSquared() > 1, "player throw did not apply velocity");
        SessionManager.unlink(carrier.getUuid());
        context.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void blockedThrowAndUnlink(TestContext context) {
        ServerPlayerEntity player = setup(context);
        SynchroDummyEntity dummy = pickUp(context, player);
        long token = CarryService.find(player).token();
        BlockPos obstruction = BlockPos.ofFloored(player.getX(), player.getY() + player.getHeight() + 0.1, player.getZ() + 1.0);
        context.getWorld().setBlockState(obstruction, Blocks.STONE.getDefaultState());
        context.assertTrue(!CarryService.throwPassenger(player, new ThrowRequestPayload(dummy.getId(), token)), "throw passed through obstruction");
        context.assertTrue(dummy.getVehicle() == player, "blocked throw dismounted passenger");
        SessionManager.unlink(player.getUuid());
        context.assertTrue(dummy.isRemoved() && CarryService.find(player) == null, "unlink leaked carry state");
        context.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void sneakDismountAndCleanup(TestContext context) {
        ServerPlayerEntity player = setup(context);
        SynchroDummyEntity dummy = pickUp(context, player);
        player.setSneaking(true);
        CarryService.tick(player.getServer());
        context.assertTrue(dummy.getVehicle() == null, "sneak did not dismount");
        context.assertTrue(CarryService.find(player) == null, "carry state leaked");
        context.assertTrue(!dummy.isRemoved(), "dismount removed dummy");
        SessionManager.unlink(player.getUuid());
        context.assertTrue(dummy.isRemoved(), "unlink did not clean dummy");
        context.complete();
    }
}
