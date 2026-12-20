package net.synchro.mod.gametest;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.minecraft.network.packet.s2c.common.CustomPayloadS2CPacket;
import net.synchro.mod.network.CarryStatePayload;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.packet.c2s.common.CustomPayloadC2SPacket;
import net.minecraft.network.packet.s2c.play.EntityPassengersSetS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPositionS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.server.network.ServerCommonNetworkHandler;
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

    private static final class Capture extends ChannelOutboundHandlerAdapter {
        final List<EntityPassengersSetS2CPacket> packets = new ArrayList<>();
        final List<CarryStatePayload> states = new ArrayList<>();
        final List<EntityPositionS2CPacket> positions = new ArrayList<>();
        final List<EntityVelocityUpdateS2CPacket> velocities = new ArrayList<>();
        @Override public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) throws Exception {
            if (message instanceof EntityPassengersSetS2CPacket packet) packets.add(packet);
            if (message instanceof EntityPositionS2CPacket packet) positions.add(packet);
            if (message instanceof EntityVelocityUpdateS2CPacket packet) velocities.add(packet);
            if (message instanceof CustomPayloadS2CPacket packet && packet.payload() instanceof CarryStatePayload state) states.add(state);
            super.write(ctx, message, promise);
        }
        boolean contains(int carrierId, int... expected) {
            return packets.stream().anyMatch(packet -> packet.getEntityId() == carrierId
                    && Arrays.equals(packet.getPassengerIds(), expected));
        }
        boolean containsState(int carrierId, int passengerId) {
            return states.stream().anyMatch(state -> state.carrierId() == carrierId && state.passengerId() == passengerId);
        }
    }

    private static void registerCarryChannel(ServerPlayerEntity player) {
        player.networkHandler.onCustomPayload(new CustomPayloadC2SPacket(
                new RegistrationPayload(RegistrationPayload.REGISTER, List.of(CarryStatePayload.ID.id()))));
    }

    private static EmbeddedChannel connectionChannel(ServerPlayerEntity player) {
        try {
            Field connectionField = Arrays.stream(ServerCommonNetworkHandler.class.getDeclaredFields())
                    .filter(field -> field.getType() == ClientConnection.class).findFirst().orElseThrow();
            connectionField.setAccessible(true);
            ClientConnection connection = (ClientConnection) connectionField.get(player.networkHandler);
            Field channelField = Arrays.stream(ClientConnection.class.getDeclaredFields())
                    .filter(field -> field.getType() == Channel.class).findFirst().orElseThrow();
            channelField.setAccessible(true);
            return (EmbeddedChannel) channelField.get(connection);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot observe test connection", e);
        }
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void passengersAreSentToCarrierAndObserver(TestContext context) {
        ServerPlayerEntity player = setup(context);
        ServerPlayerEntity observer = context.createMockCreativeServerPlayerInWorld();
        observer.teleport(context.getWorld(), player.getX() - 2, player.getY(), player.getZ(), 0, 0);
        context.getWorld().getChunkManager().updatePosition(player);
        context.getWorld().getChunkManager().updatePosition(observer);
        registerCarryChannel(player);
        registerCarryChannel(observer);
        context.assertTrue(ServerPlayNetworking.canSend(player, CarryStatePayload.ID), "carrier channel was not registered");
        context.assertTrue(ServerPlayNetworking.canSend(observer, CarryStatePayload.ID), "observer channel was not registered");
        EmbeddedChannel carrierChannel = connectionChannel(player);
        EmbeddedChannel observerChannel = connectionChannel(observer);
        Capture carrierPackets = new Capture();
        Capture observerPackets = new Capture();
        carrierChannel.pipeline().addLast("synchro-capture", carrierPackets);
        observerChannel.pipeline().addLast("synchro-capture", observerPackets);
        context.runAtTick(10, () -> {
            context.assertTrue(PlayerLookup.tracking(player).contains(observer), "observer is not tracking carrier");
            SynchroDummyEntity dummy = pickUp(context, player);
            carrierChannel.runPendingTasks();
            observerChannel.runPendingTasks();
            context.assertTrue(carrierPackets.contains(player.getId(), dummy.getId()), "carrier did not receive mount packet");
            context.assertTrue(observerPackets.contains(player.getId(), dummy.getId()), "observer did not receive mount packet");
            context.assertTrue(carrierPackets.containsState(player.getId(), dummy.getId()), "carrier did not receive carry state");
            context.assertTrue(observerPackets.containsState(player.getId(), dummy.getId()), "observer did not receive carry state");
            player.setSneaking(true);
            CarryService.tick(player.getServer());
            carrierChannel.runPendingTasks();
            observerChannel.runPendingTasks();
            context.assertTrue(carrierPackets.contains(player.getId()), "carrier did not receive dismount packet");
            context.assertTrue(observerPackets.contains(player.getId()), "observer did not receive dismount packet");
            context.assertTrue(carrierPackets.containsState(player.getId(), -1), "carrier did not receive cleared carry state");
            context.assertTrue(observerPackets.containsState(player.getId(), -1), "observer did not receive cleared carry state");
            carrierChannel.pipeline().remove(carrierPackets);
            observerChannel.pipeline().remove(observerPackets);
            SessionManager.unlink(player.getUuid());
            context.complete();
        });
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
        context.assertTrue(!dummy.getBoundingBox().intersects(player.getBoundingBox()), "release overlaps carrier");
        context.assertTrue(dummy.velocityModified, "throw did not mark velocity modified");
        context.assertTrue(dummy.getVelocity().squaredDistanceTo(expected) < 1e-8, "incorrect throw impulse: " + dummy.getVelocity());
        context.assertTrue(!CarryService.throwPassenger(player, new ThrowRequestPayload(dummy.getId(), token)), "duplicate throw accepted");
        SessionManager.unlink(player.getUuid());
        context.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void throwAndImmediatelyRepickDummySyncsAndRejectsDuplicates(TestContext context) {
        ServerPlayerEntity player=setup(context);
        ServerPlayerEntity observer=context.createMockCreativeServerPlayerInWorld();
        observer.teleport(context.getWorld(),player.getX()-2,player.getY(),player.getZ(),0,0);
        context.getWorld().getChunkManager().updatePosition(player);
        context.getWorld().getChunkManager().updatePosition(observer);
        registerCarryChannel(player); registerCarryChannel(observer);
        var carrierChannel=connectionChannel(player); var observerChannel=connectionChannel(observer);
        var carrierPackets=new Capture(); var observerPackets=new Capture();
        carrierChannel.pipeline().addLast("synchro-repick",carrierPackets);
        observerChannel.pipeline().addLast("synchro-repick",observerPackets);
        context.runAtTick(10, () -> {
            context.assertTrue(PlayerLookup.tracking(player).contains(observer),"observer not tracking carrier");
            var dummy=pickUp(context,player); var old=CarryService.find(player);
            var request=new ThrowRequestPayload(dummy.getId(),old.token());
            context.assertTrue(CarryService.throwPassenger(player,request),"initial throw failed");
            int cooldown=((net.synchro.mod.mixin.EntityRidingCooldownAccessor)(net.minecraft.entity.Entity)dummy).synchro$getRidingCooldown();
            context.assertTrue(cooldown>0 && dummy.getVehicle()==null && dummy.getY()>player.getY()+player.getHeight(),"throw did not set cooldown or release above ground");
            ServerPlayerEntity stranger=context.createMockCreativeServerPlayerInWorld();
            stranger.refreshPositionAndAngles(player.getX()+1,player.getY(),player.getZ(),0,0);
            context.assertTrue(!CarryService.pickup(player,stranger,Hand.MAIN_HAND),"unlinked pickup accepted");
            context.assertTrue(CarryService.pickup(player,dummy,Hand.MAIN_HAND),"could not immediately pick up airborne dummy");
            context.assertTrue(dummy.getVehicle()==player && player.getPassengerList().size()==1,"remount produced incorrect passengers");
            context.assertTrue(((net.synchro.mod.mixin.EntityRidingCooldownAccessor)(net.minecraft.entity.Entity)dummy).synchro$getRidingCooldown()==cooldown,"remount changed unrelated vanilla cooldown");
            context.assertTrue(CarryService.find(player).token()!=old.token(),"remount reused token");
            context.assertTrue(!CarryService.throwPassenger(player,request) && !CarryService.pickup(player,dummy,Hand.MAIN_HAND),"duplicate request accepted");
            context.assertTrue(dummy.getVehicle()==player && player.getPassengerList().size()==1,"duplicate changed carry");
            carrierChannel.runPendingTasks(); observerChannel.runPendingTasks();
            context.assertTrue(carrierPackets.contains(player.getId()) && observerPackets.contains(player.getId())
                    && carrierPackets.contains(player.getId(),dummy.getId()) && observerPackets.contains(player.getId(),dummy.getId()),"missing dismount/remount packets");
            context.assertTrue(carrierPackets.packets.stream().filter(p -> p.getEntityId()==player.getId() && Arrays.equals(p.getPassengerIds(),new int[]{dummy.getId()})).count()>=2
                    && observerPackets.packets.stream().filter(p -> p.getEntityId()==player.getId() && Arrays.equals(p.getPassengerIds(),new int[]{dummy.getId()})).count()>=2,"remount packet missing");
            context.assertTrue(carrierPackets.containsState(player.getId(),-1) && carrierPackets.containsState(player.getId(),dummy.getId())
                    && observerPackets.containsState(player.getId(),-1) && observerPackets.containsState(player.getId(),dummy.getId()),"missing dismount/remount state");
            carrierChannel.pipeline().remove(carrierPackets); observerChannel.pipeline().remove(observerPackets);
            SessionManager.unlink(player.getUuid()); context.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 80)
    public void throwRequestThroughNetworkHandler(TestContext context) {
        ServerPlayerEntity player = setup(context);
        EmbeddedChannel channel = connectionChannel(player);
        Capture packets = new Capture();
        channel.pipeline().addLast("synchro-capture", packets);
        SynchroDummyEntity dummy = pickUp(context, player);
        long token = CarryService.find(player).token();
        player.networkHandler.onCustomPayload(new CustomPayloadC2SPacket(new ThrowRequestPayload(dummy.getId(), token)));
        context.runAtTick(2, () -> {
            channel.runPendingTasks();
            context.assertTrue(dummy.getVehicle() == null, "network request did not dismount passenger");
            context.assertTrue(CarryService.find(player) == null, "network request did not clear carry state");
            context.assertTrue(dummy.getVelocity().lengthSquared() > 0.05, "network throw gave no impulse");
            context.assertTrue(packets.contains(player.getId()), "network throw did not send dismount packet to carrier");
            channel.pipeline().remove(packets);
            SessionManager.unlink(player.getUuid());
            context.complete();
        });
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
        context.assertTrue(CarryService.pickup(carrier,passenger,Hand.MAIN_HAND) && passenger.getVehicle()==carrier,
                "could not immediately repick linked player");
        context.assertTrue(!CarryService.throwPassenger(carrier,new ThrowRequestPayload(passenger.getId(),carry.token()))
                && carrier.getPassengerList().size()==1,"old request disrupted remounted player");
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
    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void thrownEntityPacketsAndWaterPhysics(TestContext context) {
        ServerPlayerEntity player = setup(context);
        ServerPlayerEntity observer = context.createMockCreativeServerPlayerInWorld();
        observer.teleport(context.getWorld(), player.getX() - 2, player.getY(), player.getZ(), 0, 0);
        context.getWorld().getChunkManager().updatePosition(player);
        context.getWorld().getChunkManager().updatePosition(observer);
        SynchroDummyEntity dummy = (SynchroDummyEntity) SessionManager.find(player.getUuid()).second();
        EmbeddedChannel carrierChannel = connectionChannel(player);
        EmbeddedChannel observerChannel = connectionChannel(observer);
        Capture carrierPackets = new Capture();
        Capture observerPackets = new Capture();
        carrierChannel.pipeline().addLast("synchro-throw-capture", carrierPackets);
        observerChannel.pipeline().addLast("synchro-throw-capture", observerPackets);
        context.runAtTick(10, () -> {
            context.assertTrue(PlayerLookup.tracking(dummy).contains(player), "carrier does not track dummy");
            context.assertTrue(PlayerLookup.tracking(dummy).contains(observer), "observer does not track dummy");
            for (int x = -1; x <= 7; x++) for (int z = 3; z <= 12; z++) {
                context.setBlockState(x, 1, z, Blocks.STONE);
                context.setBlockState(x, 2, z, Blocks.WATER);
                context.setBlockState(x, 3, z, Blocks.WATER);
            }
            pickUp(context, player);
            player.setPitch(-10);
            context.assertTrue(CarryService.throwPassenger(player, new ThrowRequestPayload(dummy.getId(), CarryService.find(player).token())), "throw failed");
            context.assertTrue(!dummy.getBoundingBox().intersects(player.getBoundingBox()), "release intersects carrier");
            carrierChannel.runPendingTasks();
            observerChannel.runPendingTasks();
            context.assertTrue(carrierPackets.velocities.stream().anyMatch(p -> p.getEntityId() == dummy.getId()), "carrier missed velocity packet");
            context.assertTrue(observerPackets.velocities.stream().anyMatch(p -> p.getEntityId() == dummy.getId()), "observer missed velocity packet");
        });
        context.runAtTick(15, () -> {
            carrierChannel.runPendingTasks();
            observerChannel.runPendingTasks();
            context.assertTrue(carrierPackets.positions.stream().anyMatch(p -> p.getEntityId() == dummy.getId()), "carrier missed absolute position packet");
            context.assertTrue(observerPackets.positions.stream().anyMatch(p -> p.getEntityId() == dummy.getId()), "observer missed absolute position packet");
        });
        context.runAtTick(50, () -> {
            context.assertTrue(dummy.getVehicle() == null && dummy.getY() < player.getY() + player.getHeight(), "dummy did not fall after throw: " + dummy.getPos());
            context.assertTrue(dummy.isTouchingWater(), "dummy did not enter water: " + dummy.getPos());
            float before = dummy.getHealth();
            dummy.damage(context.getWorld().getDamageSources().playerAttack(player), 1);
            context.assertTrue(dummy.getHealth() < before, "first hit failed");
        });
        context.runAtTick(75, () -> {
            float before = dummy.getHealth();
            context.assertTrue(dummy.timeUntilRegen == 0, "damage cooldown did not expire");
            dummy.damage(context.getWorld().getDamageSources().playerAttack(player), 1);
            context.assertTrue(dummy.getHealth() < before, "later hit failed");
            carrierChannel.pipeline().remove(carrierPackets);
            observerChannel.pipeline().remove(observerPackets);
            SessionManager.unlink(player.getUuid());
            context.complete();
        });
    }

}
