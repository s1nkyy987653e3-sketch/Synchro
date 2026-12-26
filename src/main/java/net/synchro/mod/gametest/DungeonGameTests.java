package net.synchro.mod.gametest;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.WeightedPressurePlateBlock;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.synchro.mod.dungeon.DungeonGenerator;
import net.synchro.mod.dungeon.DungeonService;
import net.synchro.mod.dungeon.DungeonStage;
import net.synchro.mod.session.SessionManager;

public final class DungeonGameTests implements FabricGameTest {
    private static io.netty.channel.embedded.EmbeddedChannel channel(ServerPlayerEntity player) {
        try {
            var f=java.util.Arrays.stream(net.minecraft.server.network.ServerCommonNetworkHandler.class.getDeclaredFields())
                    .filter(field -> field.getType()==net.minecraft.network.ClientConnection.class).findFirst().orElseThrow();
            f.setAccessible(true);
            var connection=(net.minecraft.network.ClientConnection)f.get(player.networkHandler);
            var channel=java.util.Arrays.stream(net.minecraft.network.ClientConnection.class.getDeclaredFields())
                    .filter(field -> field.getType()==io.netty.channel.Channel.class).findFirst().orElseThrow();
            channel.setAccessible(true);
            return (io.netty.channel.embedded.EmbeddedChannel)channel.get(connection);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
    private static final class SpawnCapture extends io.netty.channel.ChannelOutboundHandlerAdapter {
        final java.util.List<net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket> packets=new java.util.ArrayList<>();
        @Override public void write(io.netty.channel.ChannelHandlerContext ctx,Object message,io.netty.channel.ChannelPromise promise) throws Exception {
            collect(message);
            super.write(ctx,message,promise);
        }
        void collect(Object message) {
            if (message instanceof net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket packet) packets.add(packet);
            else if (message instanceof net.minecraft.network.packet.BundlePacket<?> bundle)
                for (var packet:bundle.getPackets()) collect(packet);
        }
        boolean at(int id,Vec3d pos) {
            return packets.stream().anyMatch(packet -> packet.getEntityId()==id &&
                    new Vec3d(packet.getX(),packet.getY(),packet.getZ()).squaredDistanceTo(pos)<4);
        }
    }
    private static final class LifeCapture extends io.netty.channel.ChannelOutboundHandlerAdapter {
        final java.util.List<Float> health=new java.util.ArrayList<>();
        final java.util.List<Byte> statuses=new java.util.ArrayList<>();
        int deathMessages;
        @Override public void write(io.netty.channel.ChannelHandlerContext ctx,Object message,io.netty.channel.ChannelPromise promise) throws Exception {
            collect(message); super.write(ctx,message,promise);
        }
        void collect(Object message) {
            if (message instanceof net.minecraft.network.packet.s2c.play.HealthUpdateS2CPacket packet) health.add(packet.getHealth());
            else if (message instanceof net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket packet) statuses.add(packet.getStatus());
            else if (message instanceof net.minecraft.network.packet.s2c.play.DeathMessageS2CPacket) deathMessages++;
            else if (message instanceof net.minecraft.network.packet.BundlePacket<?> bundle)
                for (var packet:bundle.getPackets()) collect(packet);
        }
        boolean sawDeath() { return deathMessages>0 || health.stream().anyMatch(value -> value<=0) || statuses.contains((byte)3); }
    }
    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 200)
    public void generatorChecksSpaceAndBuildsBothRooms(TestContext c) {
        BlockPos origin=c.getAbsolutePos(new BlockPos(0,30,25));
        var w=c.getWorld();
        BlockPos occupied=origin.add(5,3,5);
        w.setBlockState(occupied,Blocks.DIAMOND_BLOCK.getDefaultState());
        boolean rejected=false;
        try { DungeonGenerator.generate(w,origin); } catch (IllegalStateException expected) { rejected=true; }
        c.assertTrue(rejected && w.getBlockState(occupied).isOf(Blocks.DIAMOND_BLOCK), "generation overwrote an occupied volume");
        c.assertTrue(w.getBlockState(origin).isAir(), "failed preflight placed blocks");
        w.setBlockState(occupied,Blocks.AIR.getDefaultState());
        var s=DungeonGenerator.generate(w,origin);
        c.assertTrue(w.getBlockState(s.pos(8,4,4)).isOf(Blocks.POLISHED_DEEPSLATE),"missing climbing wall");
        c.assertTrue(w.getBlockState(s.lever()).isOf(Blocks.LEVER),"missing lever");
        c.assertTrue(w.getBlockState(s.pos(25,8,4)).isAir() && w.getBlockState(s.pos(25,9,5)).isAir(),"window is blocked");
        c.assertTrue(w.getBlockState(s.pos(25,7,4)).isOf(Blocks.GLASS),"missing glass divider");
        c.assertTrue(w.getBlockState(s.pos(30,0,5)).isAir(),"pit was filled");
        c.assertTrue(w.getBlockState(s.pos(30,-5,5)).isOf(Blocks.BLACK_CONCRETE),"pit bottom is missing");
        for (int y=-5;y<0;y++) {
            for (int x=26;x<=33;x++) for (int z:new int[]{0,10})
                c.assertTrue(w.getBlockState(s.pos(x,y,z)).isOf(Blocks.BLACK_CONCRETE),"pit side wall has a gap");
            for (int z=1;z<=9;z++) for (int x:new int[]{25,34})
                c.assertTrue(w.getBlockState(s.pos(x,y,z)).isOf(Blocks.BLACK_CONCRETE),"pit end wall has a gap");
        }
        for (int x=26;x<=33;x++) for (int z=1;z<=9;z++) for (int y=-4;y<=-3;y++)
            c.assertTrue(w.getBlockState(s.pos(x,y,z)).isAir(),"falling shaft was filled");
        Vec3d[] directions={new Vec3d(1,0,0),new Vec3d(-1,0,0),new Vec3d(0,0,1),new Vec3d(0,0,-1),new Vec3d(0,-1,0)};
        for (double x:new double[]{26.5,30.5,33.5}) for (double z:new double[]{1.5,5.5,9.5}) for (var direction:directions) {
            Vec3d from=s.point(x,-3.5,z);
            var hit=w.raycast(new net.minecraft.world.RaycastContext(from,from.add(direction.multiply(20)),
                    net.minecraft.world.RaycastContext.ShapeType.COLLIDER,net.minecraft.world.RaycastContext.FluidHandling.NONE,
                    net.minecraft.block.ShapeContext.absent()));
            c.assertTrue(hit.getType()==net.minecraft.util.hit.HitResult.Type.BLOCK && w.getBlockState(hit.getBlockPos()).isOf(Blocks.BLACK_CONCRETE),"open sightline below pit: "+from+" / "+direction);
        }
        c.assertTrue(w.getBlockState(s.plate()).isOf(Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE),"plate missing");
        c.assertTrue(w.getBlockState(s.pos(50,0,8)).isOf(Blocks.STONE_BRICKS),"arena floor missing");
        c.assertTrue(w.getBlockState(s.pos(4,0,1)).isOf(Blocks.SEA_LANTERN)
                && w.getBlockState(s.pos(46,0,15)).isOf(Blocks.SEA_LANTERN),"perimeter lights missing");
        c.assertTrue(w.getBlockState(s.pos(3,2,1)).isOf(Blocks.CHISELED_DEEPSLATE)
                && w.getBlockState(s.pos(3,3,1)).isOf(Blocks.SOUL_SOIL)
                && w.getBlockState(s.pos(3,4,1)).isOf(Blocks.SOUL_FIRE)
                && w.getBlockState(s.pos(49,4,15)).isOf(Blocks.SOUL_FIRE),"soul fire columns missing");
        c.assertTrue(w.getBlockState(s.pos(59,5,8)).isOf(Blocks.POLISHED_DEEPSLATE)
                && w.getBlockState(s.pos(50,5,16)).isOf(Blocks.POLISHED_DEEPSLATE),"arena walls missing");
        c.assertTrue(w.getBlockState(s.pos(42,1,5)).isOf(Blocks.POLISHED_DEEPSLATE),"arena entrance is not initially closed");
        w.setBlockState(s.pos(42,2,5),Blocks.DIAMOND_BLOCK.getDefaultState());
        c.assertTrue(!s.openArenaDoor() && w.getBlockState(s.pos(42,1,5)).isOf(Blocks.POLISHED_DEEPSLATE),"modified arena door was partially opened");
        w.setBlockState(s.pos(42,2,5),Blocks.POLISHED_DEEPSLATE.getDefaultState());
        c.assertTrue(s.openArenaDoor() && w.getBlockState(s.pos(42,1,5)).isAir(),"arena entrance did not open");
        BlockPos changed=s.pos(2,0,2);
        w.setBlockState(changed,Blocks.DIAMOND_BLOCK.getDefaultState());
        s.cleanup();
        c.assertTrue(w.getBlockState(changed).isOf(Blocks.DIAMOND_BLOCK),"cleanup removed player modification");
        c.assertTrue(w.getBlockState(s.pos(3,0,2)).isAir(),"cleanup left generated block");
        for (int x=0;x<DungeonGenerator.LENGTH;x++) for (int y=-5;y<=DungeonGenerator.HEIGHT;y++) for (int z=0;z<DungeonGenerator.WIDTH;z++) {
            BlockPos q=s.pos(x,y,z);
            if (!q.equals(changed)) c.assertTrue(w.getBlockState(q).isAir(),"cleanup left a generated block: "+q+" "+w.getBlockState(q));
        }
        var volume=new net.minecraft.util.math.Box(Vec3d.of(s.pos(0,-5,0)),Vec3d.of(s.pos(DungeonGenerator.LENGTH,DungeonGenerator.HEIGHT+1,DungeonGenerator.WIDTH)));
        c.assertTrue(w.getOtherEntities(null,volume).isEmpty(),"cleanup generated dropped items or left entities: "+w.getOtherEntities(null,volume).stream().map(e -> e.getType()+"@"+e.getPos()+ (e instanceof net.minecraft.entity.ItemEntity item ? " "+item.getStack() : "")).toList());
        w.setBlockState(changed,Blocks.AIR.getDefaultState());
        c.complete();
    }
    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 160, batchId = "arena_gate")
    public void arenaGateDoesNotEncloseEntitiesOrOverwriteBlocks(TestContext c) {
        var world=c.getWorld();
        var origin=c.getAbsolutePos(new BlockPos(5,30,7));
        var structure=DungeonGenerator.generate(world,origin);
        c.assertTrue(structure.openArenaDoor(),"could not open entrance");
        var player=c.createMockCreativeServerPlayerInWorld();
        player.teleport(world,origin.getX()+42.5,origin.getY()+1,origin.getZ()+5.5,0,0);
        c.assertTrue(!structure.closeArenaDoor(),"gate closed on a player");
        c.assertTrue(world.getBlockState(structure.pos(42,1,5)).isAir(),"gate partially closed around player");
        player.teleport(world,origin.getX()+45.5,origin.getY()+1,origin.getZ()+8.5,0,0);
        var changed=structure.pos(42,2,5);
        world.setBlockState(changed,Blocks.DIAMOND_BLOCK.getDefaultState());
        c.assertTrue(!structure.closeArenaDoor(),"gate overwrote a player block");
        c.assertTrue(world.getBlockState(structure.pos(42,1,5)).isAir(),"obstructed gate partly closed");
        world.setBlockState(changed,Blocks.AIR.getDefaultState());
        c.assertTrue(structure.closeArenaDoor(),"clear gate did not close");
        for (int y=1;y<=3;y++) for (int z=4;z<=6;z++)
            c.assertTrue(world.getBlockState(structure.pos(42,y,z)).isOf(Blocks.IRON_BARS),"gate missing bars");
        c.assertTrue(structure.openArenaDoor(),"bars did not reopen");
        player.teleport(world,origin.getX()-3,origin.getY()+1,origin.getZ()-3,0,0);
        structure.cleanup();
        c.assertTrue(world.getBlockState(structure.pos(42,1,5)).isAir(),"cleanup left arena gate");
        c.complete();
    }
    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 300)
    public void checkpointRecoveryAndLeave(TestContext c) {
        ServerPlayerEntity player=c.createMockCreativeServerPlayerInWorld();
        BlockPos pos=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        Vec3d start=player.getPos();
        player.getServer().getCommandManager().executeWithPrefix(player.getCommandSource().withLevel(2).withSilent(), "synchro dungeon start");
        var run=DungeonService.find(player);
        c.assertTrue(run!=null,"start did not create dungeon");
        c.runAtTick(20, () -> {
        c.assertTrue(run.session!=null && SessionManager.find(player.getUuid())==run.session,"start did not create linked dummy");
        var dummy=run.session.second();
        var s=run.structure;
        float health=run.session.health().current();
        dummy.setPosition(s.point(30,-4,5));
        dummy.setVelocity(0,-2,0); dummy.fallDistance=20;
        DungeonService.tick(player.getServer());
        c.assertTrue(dummy.getY()==s.origin.getY()+1 && dummy.fallDistance==0,"failed checkpoint zero recovery");
        c.assertTrue(run.session.health().current()==health,"recovery changed health");
        c.assertTrue(SessionManager.find(player.getUuid())==run.session,"session lost during first recovery");
        dummy.damage(c.getWorld().getDamageSources().lava(),100);
        c.assertTrue(dummy.isAlive() && run.session.health().current()==health, "lava bypassed recovery or damaged shared health");
        c.runAtTick(30, () -> {
        player.setPosition(s.point(8.5,5,6.5));
        player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES, Vec3d.ofBottomCenter(s.lever()).add(0,0.15,0));
        var ray = net.synchro.mod.gadget.GadgetRaycast.castMagnet(player,18,net.minecraft.world.RaycastContext.ShapeType.OUTLINE);
        c.assertTrue(ray != null && ray.blockHit().getBlockPos().equals(s.lever()), "magnet ray missed lever: " + (ray==null?"unloaded":ray.blockHit().getBlockPos()+" "+s.world.getBlockState(ray.blockHit().getBlockPos())) + " aim="+player.getRotationVec(1));
        net.synchro.mod.gadget.MagnetService.onUse(player);
        c.assertTrue(s.world.getBlockState(s.lever()).get(LeverBlock.POWERED), "magnet cannot activate generated caged lever");
        DungeonService.tick(player.getServer());
        c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO && s.world.getBlockState(s.pos(14,1,5)).isAir(),"first checkpoint failed");
        player.setPosition(s.point(30,-4,5));
        DungeonService.tick(player.getServer());
        c.assertTrue(player.getX()==s.origin.getX()+16.5 && run.checkpoint==DungeonStage.ROOM_TWO,"checkpoint one recovery failed");
        c.assertTrue(SessionManager.find(player.getUuid())==run.session,"session lost during checkpoint one recovery");
        c.runAtTick(60, () -> {
        dummy.setPosition(Vec3d.ofBottomCenter(s.plate()));
        c.assertTrue(SessionManager.find(player.getUuid())==run.session,"session lost moving dummy to plate");
        dummy.setVelocity(Vec3d.ZERO);
        // A participant in a prospective bridge block must defer the entire transition.
        player.setPosition(s.point(30.5,0,5.5));
        s.world.setBlockState(s.plate(),s.world.getBlockState(s.plate()).with(WeightedPressurePlateBlock.POWER,1));
        DungeonService.tick(player.getServer());
        c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO && s.world.getBlockState(s.pos(30,0,5)).isAir()
                && s.world.getBlockState(s.pos(25,1,5)).isOf(Blocks.GLASS),"bridge trapped an occupant or partly opened");
        player.teleport(s.world,s.origin.getX()+16.5,s.origin.getY()+1,s.origin.getZ()+2.5,0,0);
        s.resetPlate();
        c.assertTrue(DungeonService.find(player)==run && SessionManager.find(player.getUuid())==run.session && dummy.isAlive() && !dummy.isRemoved() && player.isAlive(), "invalid before bridge: run="+(DungeonService.find(player)==run)+" link="+(SessionManager.find(player.getUuid())==run.session)+" dummyAlive="+dummy.isAlive()+" dummyRemoved="+dummy.isRemoved()+" playerAlive="+player.isAlive()+" plate="+s.world.getBlockState(s.plate()));
        c.runAtTick(90, () -> {
        DungeonService.tick(player.getServer());
        c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO_COMPLETE && s.world.getBlockState(s.pos(30,0,5)).isOf(Blocks.STONE_BRICKS),"second checkpoint failed: cp="+run.checkpoint+" plate="+s.world.getBlockState(s.plate())+" dummy="+dummy.getPos()+" door="+s.world.getBlockState(s.pos(25,1,5))+" pit="+s.world.getBlockState(s.pos(30,0,5)));
        c.assertTrue(!dummy.isInsideWall() && s.world.isSpaceEmpty(dummy,dummy.getBoundingBox()),"plate occupant is inside bridge");
        float hp=dummy.getHealth();
        BlockPos generated=s.pos(3,0,3);
        c.runAtTick(130, () -> {
        c.assertTrue(dummy.isAlive() && !dummy.isInsideWall() && dummy.getHealth()==hp,"plate occupant suffocated after bridge opened");
        player.getServer().getCommandManager().executeWithPrefix(player.getCommandSource().withLevel(2).withSilent(), "synchro dungeon leave");
        c.assertTrue(player.getPos().squaredDistanceTo(start)<0.001,"leave did not restore original position");
        c.assertTrue(dummy.isRemoved() && DungeonService.find(player)==null,"leave leaked dummy or run");
        c.assertTrue(s.world.getBlockState(generated).isAir(),"leave did not clean generated blocks");
        c.complete();
        });
        });
        });
        });
        });
    }
    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 300)
    public void throwDummyThroughUpperWindow(TestContext c) {
        ServerPlayerEntity player=c.createMockCreativeServerPlayerInWorld();
        BlockPos pos=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        DungeonService.start(player);
        var run=DungeonService.find(player);
        var s=run.structure;
        c.runAtTick(60, () -> {
        c.assertTrue(run.session!=null,"dummy did not finish spawning");
        var dummy=run.session.second();
        c.runAtTick(70, () -> {
            player.teleport(s.world,s.origin.getX()+23.6,s.origin.getY()+6.0625,s.origin.getZ()+4.5,-90,13.4f);
            player.setYaw(-90); player.setPitch(13.4f);
            player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,net.minecraft.item.ItemStack.EMPTY);
            dummy.requestTeleport(s.origin.getX()+22.5,s.origin.getY()+6,s.origin.getZ()+4.5);
            c.assertTrue(net.synchro.mod.carry.CarryService.pickup(player,dummy,net.minecraft.util.Hand.MAIN_HAND),"could not pick up dummy on launch platform");
            var carry=net.synchro.mod.carry.CarryService.find(player);
            player.setYaw(-90); player.setPitch(13.4f); player.headYaw=-90; player.prevHeadYaw=-90;
            c.assertTrue(player.getRotationVec(1).x>0.9, "incorrect player launch aim: "+player.getRotationVec(1)+" yaw="+player.getYaw()+" pitch="+player.getPitch()+" prevYaw="+player.prevYaw+" prevPitch="+player.prevPitch);
            c.assertTrue(net.synchro.mod.carry.CarryService.throwPassenger(player,new net.synchro.mod.network.ThrowRequestPayload(dummy.getId(),carry.token())), "throw failed");
            c.assertTrue(dummy.getVelocity().x>1,"incorrect launch impulse: "+dummy.getVelocity());
        });
        c.runAtTick(73, () -> {
            double before=dummy.getVelocity().x;
            dummy.fallDistance=5;
            player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,dummy.getBoundingBox().getCenter());
            net.synchro.mod.gadget.MagnetService.pullTick(player);
            c.assertTrue(dummy.fallDistance==0 && dummy.getVelocity().x<before, "magnet did not catch thrown dummy through glass: "+dummy.getVelocity());
        });
        StringBuilder flight=new StringBuilder();
        for (int tick=73;tick<=79;tick++) { final int t=tick; c.runAtTick(tick, () -> flight.append(t).append(":").append(dummy.getX()-s.origin.getX()).append(",").append(dummy.getY()-s.origin.getY()).append("; ")); }
        c.runAtTick(80, () -> {
            c.assertTrue(dummy.getX()>s.origin.getX()+25.3,"thrown dummy did not cross window: " + dummy.getPos()+" velocity="+dummy.getVelocity()+" flight="+flight);
            DungeonService.leave(player);
            c.complete();
        });
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 160)
    public void twoPlayersReceiveRolesAndReturnToTheirOwnPositions(TestContext c) {
        ServerPlayerEntity a=c.createMockCreativeServerPlayerInWorld();
        ServerPlayerEntity b=c.createMockCreativeServerPlayerInWorld();
        BlockPos p=c.getAbsolutePos(new BlockPos(2,2,2));
        a.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        b.refreshPositionAndAngles(p.getX()+2.5,p.getY(),p.getZ()+.5,0,0);
        Vec3d beforeA=a.getPos(), beforeB=b.getPos();
        var link=SessionManager.link(a,b);
        net.synchro.mod.soul.SoulLinkService.initialize(link);
        DungeonService.start(b); // The initiator may be the session's second player.
        var run=DungeonService.find(b);
        c.assertTrue(run!=null && DungeonService.find(a)==run,"players did not join same dungeon");
        c.assertTrue(b.getInventory().contains(new net.minecraft.item.ItemStack(net.synchro.mod.item.SynchroItems.MAGNET)),"initiator did not receive magnet");
        c.assertTrue(a.getInventory().contains(new net.minecraft.item.ItemStack(net.synchro.mod.item.SynchroItems.GRAPPLE)),"partner did not receive grapple");
        a.setPosition(run.structure.point(30,-4,5));
        DungeonService.tick(a.getServer());
        c.assertTrue(a.getY()==run.structure.origin.getY()+1 && b.getY()==run.structure.origin.getY()+1,"fall did not recover both players");
        DungeonService.leave(b);
        c.assertTrue(a.getPos().squaredDistanceTo(beforeA)<.001 && b.getPos().squaredDistanceTo(beforeB)<.001,"players not returned to their own positions");
        c.assertTrue(SessionManager.find(a.getUuid())==null && SessionManager.find(b.getUuid())==null,"leave did not clear link");
        c.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 200)
    public void existingDummyIsTrackedAndTicksAfterLongDistanceTransfer(TestContext c) {
        ServerPlayerEntity player=c.createMockCreativeServerPlayerInWorld();
        BlockPos p=c.getAbsolutePos(new BlockPos(2,2,2));
        for (int x=0;x<7;x++) for (int z=0;z<7;z++) c.setBlockState(x,1,z,Blocks.STONE);
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        net.synchro.mod.entity.DummyService.create(player);
        var oldSession=SessionManager.find(player.getUuid());
        var dummy=oldSession.second();
        var id=dummy.getUuid();
        var wire=channel(player); wire.runPendingTasks();
        var packets=new SpawnCapture(); wire.pipeline().addLast("existing-dummy-spawn",packets);
        DungeonService.start(player);
        var run=DungeonService.find(player);
        c.assertTrue(run!=null,"start did not create run");
        int[] ageAtThirty={-1};
        c.runAtTick(30, () -> ageAtThirty[0]=dummy.age);
        c.runAtTick(60, () -> {
            c.assertTrue(run.session==oldSession && SessionManager.find(player.getUuid())==oldSession,"transfer lost original session");
            c.assertTrue(run.structure.world.getEntity(id)==dummy && dummy.isAlive() && !dummy.isRemoved(),"original dummy missing from server entity manager");
            c.assertTrue(dummy.getPos().squaredDistanceTo(run.structure.point(2.5,1,6.5))<2,"dummy not at dungeon start: "+dummy.getPos());
            c.assertTrue(net.fabricmc.fabric.api.networking.v1.PlayerLookup.tracking(dummy).contains(player),"carrier does not track transferred dummy");
            wire.runPendingTasks();
            c.assertTrue(packets.at(dummy.getId(),run.structure.point(2.5,1.5,6.5)),"carrier did not receive transferred dummy spawn packet at dungeon; packets="+packets.packets.stream().map(packet -> packet.getEntityId()+"@"+packet.getX()+","+packet.getY()+","+packet.getZ()).toList()+" dummy="+dummy.getPos());
            c.assertTrue(ageAtThirty[0]>=0 && dummy.age>ageAtThirty[0],"transferred dummy is not ticking after transfer");
            player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,net.minecraft.item.ItemStack.EMPTY);
            c.assertTrue(net.synchro.mod.carry.CarryService.pickup(player,dummy,net.minecraft.util.Hand.MAIN_HAND),"transferred dummy cannot be picked up");
            wire.pipeline().remove(packets);
            DungeonService.leave(player);
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 200)
    public void newDummySpawnsTrackedAndTempleIsLit(TestContext c) {
        ServerPlayerEntity player=c.createMockCreativeServerPlayerInWorld();
        BlockPos p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        var wire=channel(player); wire.runPendingTasks();
        var packets=new SpawnCapture(); wire.pipeline().addLast("new-dummy-spawn",packets);
        DungeonService.start(player);
        var run=DungeonService.find(player);
        c.assertTrue(run!=null,"start did not create run");
        c.runAtTick(60, () -> {
            c.assertTrue(run.session!=null && SessionManager.find(player.getUuid())==run.session,"new dummy has no session");
            var dummy=run.session.second();
            var w=run.structure.world;
            c.assertTrue(dummy instanceof net.synchro.mod.entity.SynchroDummyEntity && w.getEntity(dummy.getUuid())==dummy && dummy.isAlive() && !dummy.isRemoved(),"new dummy not registered");
            c.assertTrue(dummy.age>0 && dummy.getY()>=run.structure.origin.getY()+1 && dummy.getY()<=run.structure.origin.getY()+1.6,"dummy did not tick on the floor: "+dummy.getPos());
            c.assertTrue(net.fabricmc.fabric.api.networking.v1.PlayerLookup.tracking(dummy).contains(player),"new dummy not tracked by player");
            wire.runPendingTasks();
            c.assertTrue(packets.at(dummy.getId(),run.structure.point(2.5,1.5,6.5)),"player did not receive new dummy spawn packet at dungeon");
            for (int x:new int[]{3,10,17,23,35,39}) {
                var pos=run.structure.pos(x,(x==17 || x==23)?7:1,5);
                c.assertTrue(w.getLightLevel(net.minecraft.world.LightType.BLOCK,pos)>=8,"room is too dark at "+pos+": "+w.getLightLevel(net.minecraft.world.LightType.BLOCK,pos));
            }
            player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,net.minecraft.item.ItemStack.EMPTY);
            c.assertTrue(net.synchro.mod.carry.CarryService.pickup(player,dummy,net.minecraft.util.Hand.MAIN_HAND),"new dummy cannot be picked up");
            wire.pipeline().remove(packets);
            DungeonService.leave(player);
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 160)
    public void leaveDuringPendingDummyTransfer(TestContext c) {
        ServerPlayerEntity player=c.createMockCreativeServerPlayerInWorld();
        BlockPos p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        Vec3d original=player.getPos();
        net.synchro.mod.entity.DummyService.create(player);
        var dummy=SessionManager.find(player.getUuid()).second();
        DungeonService.start(player);
        var run=DungeonService.find(player);
        BlockPos floor=run.structure.pos(2,0,2);
        DungeonService.leave(player);
        c.assertTrue(DungeonService.find(player)==null && SessionManager.find(player.getUuid())==null && dummy.isRemoved(),"pending leave leaked session or dummy");
        c.assertTrue(player.getPos().squaredDistanceTo(original)<.001,"pending leave did not restore player");
        c.assertTrue(run.structure.world.getBlockState(floor).isAir(),"pending leave leaked structure");
        c.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 200)
    public void lethalDummyDamageResetsCheckpointWithoutTotem(TestContext c) {
        ServerPlayerEntity player=c.createMockCreativeServerPlayerInWorld();
        BlockPos p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        DungeonService.start(player);
        var run=DungeonService.find(player);
        c.runAtTick(40, () -> {
            c.assertTrue(run.session!=null,"dummy failed to spawn");
            var dummy=run.session.second();
            var s=run.structure;
            s.world.setBlockState(s.lever(),s.world.getBlockState(s.lever()).with(LeverBlock.POWERED,true));
            DungeonService.tick(player.getServer());
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO,"checkpoint one unavailable");
            run.session.health().damage(8);
            net.synchro.mod.soul.SoulLinkService.initialize(run.session);
            player.setStackInHand(net.minecraft.util.Hand.OFF_HAND,new net.minecraft.item.ItemStack(net.minecraft.item.Items.TOTEM_OF_UNDYING));
            var wire=channel(player);
            var packets=new LifeCapture(); wire.pipeline().addLast("dummy-soft-death",packets);
            s.world.setBlockState(s.plate(),s.world.getBlockState(s.plate()).with(WeightedPressurePlateBlock.POWER,1));
            dummy.damage(s.world.getDamageSources().inWall(),100);
            c.assertTrue(dummy.isAlive() && !dummy.isRemoved() && player.isAlive(),"lethal dummy damage killed a participant");
            c.assertTrue(SessionManager.find(player.getUuid())==run.session && DungeonService.find(player)==run,"death lost the session");
            c.assertTrue(dummy.getHealth()==dummy.getMaxHealth() && player.getHealth()==player.getMaxHealth()
                    && run.session.health().current()==run.session.health().maximum(),"soft reset did not restore full shared health");
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO && dummy.getX()==s.origin.getX()+16.5 && player.getX()==s.origin.getX()+16.5,"soft reset missed active checkpoint");
            c.assertTrue(s.world.getBlockState(s.plate()).get(WeightedPressurePlateBlock.POWER)==0,"unfinished room mechanism not reset");
            c.assertTrue(player.getOffHandStack().isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING),"dungeon reset consumed the totem");
            c.runAtTick(60, () -> {
                wire.runPendingTasks();
                c.assertTrue(!packets.sawDeath(),"death-screen packet sent for dummy reset");
                wire.pipeline().remove(packets);
                DungeonService.leave(player);
                c.complete();
            });
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 200)
    public void lethalPlayerDamageResetsBothPlayers(TestContext c) {
        ServerPlayerEntity a=c.createMockCreativeServerPlayerInWorld();
        ServerPlayerEntity b=c.createMockCreativeServerPlayerInWorld();
        BlockPos p=c.getAbsolutePos(new BlockPos(2,2,2));
        a.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        b.refreshPositionAndAngles(p.getX()+2.5,p.getY(),p.getZ()+.5,0,0);
        a.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
        b.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
        var link=SessionManager.link(a,b);
        net.synchro.mod.soul.SoulLinkService.initialize(link);
        DungeonService.start(a);
        var run=DungeonService.find(a);
        b.setStackInHand(net.minecraft.util.Hand.OFF_HAND,new net.minecraft.item.ItemStack(net.minecraft.item.Items.TOTEM_OF_UNDYING));
        var ca=channel(a); var cb=channel(b);
        var pa=new LifeCapture(); var pb=new LifeCapture();
        ca.pipeline().addLast("player-a-soft-death",pa); cb.pipeline().addLast("player-b-soft-death",pb);
        c.runAtTick(80, () -> {
            link.health().damage(7);
            net.synchro.mod.soul.SoulLinkService.initialize(link);
            a.damage(run.structure.world.getDamageSources().generic(),100);
            c.assertTrue(a.isAlive() && b.isAlive() && SessionManager.find(a.getUuid())==link,"first player death was not cancelled");
            c.assertTrue(a.getHealth()==a.getMaxHealth() && b.getHealth()==b.getMaxHealth() && link.health().current()==link.health().maximum(),"player reset failed to refill shared health");
            c.assertTrue(b.getOffHandStack().isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING),"player reset consumed partner totem");
        });
        c.runAtTick(110, () -> {
            b.damage(run.structure.world.getDamageSources().generic(),100);
            c.assertTrue(a.isAlive() && b.isAlive() && SessionManager.find(b.getUuid())==link,"second player death was not cancelled");
            c.assertTrue(a.getHealth()==a.getMaxHealth() && b.getHealth()==b.getMaxHealth(),"second reset health not full");
            c.assertTrue(b.getOffHandStack().isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING),"second reset consumed totem");
        });
        c.runAtTick(130, () -> {
            ca.runPendingTasks(); cb.runPendingTasks();
            c.assertTrue(!pa.sawDeath() && !pb.sawDeath(),"death-screen packet sent to players");
            ca.pipeline().remove(pa); cb.pipeline().remove(pb);
            DungeonService.leave(a);
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 150, batchId = "bypass_reset")
    public void bypassAndKillStillResetDungeon(TestContext c) {
        ServerPlayerEntity player=c.createMockCreativeServerPlayerInWorld();
        BlockPos p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        DungeonService.start(player);
        var run=DungeonService.find(player);
        c.runAtTick(40, () -> {
            c.assertTrue(run!=null && run.session!=null,"dummy not ready");
            var dummy=run.session.second();
            dummy.damage(run.structure.world.getDamageSources().outOfWorld(),100);
            c.assertTrue(dummy.isAlive() && player.isAlive() && SessionManager.find(player.getUuid())==run.session,"void bypass damage killed pair");
            dummy.timeUntilRegen=0;
            dummy.kill();
            c.assertTrue(dummy.isAlive() && !dummy.isRemoved() && player.isAlive() && SessionManager.find(player.getUuid())==run.session,"kill operation bypassed dungeon recovery");
            c.assertTrue(dummy.getHealth()==dummy.getMaxHealth() && player.getHealth()==player.getMaxHealth(),"kill operation did not restore full health");
            DungeonService.leave(player);
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 320, batchId = "dungeon_tickets")
    public void templeTicketsCoverArenaAndAreReleased(TestContext c) {
        var world=c.getWorld();
        // Deliberately unaligned to exercise partially covered chunks at both ends.
        var origin=c.getAbsolutePos(new BlockPos(5,30,7));
        var structure=DungeonGenerator.generate(world,origin);
        // An active run always has a participant in the world; the server also
        // applies simulation rules that are independent of ticket registration.
        var player=c.createMockCreativeServerPlayerInWorld();
        player.teleport(world,origin.getX()+2.5,origin.getY()+1,origin.getZ()+5.5,0,0);
        world.getChunkManager().updatePosition(player);
        var manager=((net.synchro.mod.mixin.ServerChunkManagerAccessor)world.getChunkManager()).synchro$getTicketManager();
        var tickets=(net.synchro.mod.mixin.ChunkTicketManagerAccessor)manager;
        var simulation=(net.synchro.mod.mixin.SimulationDistanceAccessor)tickets.synchro$getSimulationTracker();
        java.util.List<net.minecraft.util.math.ChunkPos> positions=new java.util.ArrayList<>();
        for (int x=origin.getX()>>4;x<=(origin.getX()+DungeonGenerator.LENGTH-1)>>4;x++)
            for (int z=origin.getZ()>>4;z<=(origin.getZ()+DungeonGenerator.WIDTH-1)>>4;z++) {
                var chunk=new net.minecraft.util.math.ChunkPos(x,z);
                positions.add(chunk);
                c.assertTrue(tickets.synchro$getTicketSet(chunk.toLong()).stream().anyMatch(DungeonGenerator::isDungeonTicket),"missing ticket for "+chunk);
                c.assertTrue(simulation.synchro$getTickets(chunk.toLong()).stream().anyMatch(DungeonGenerator::isDungeonTicket),"missing simulation ticket for "+chunk);
            }
        boolean[] finished={false};
        for (int tick=80;tick<=260;tick++) {
            final int current=tick;
            c.runAtTick(tick, () -> {
                if (finished[0]) return;
                boolean ready=positions.stream().allMatch(chunk -> world.shouldTickEntity(new BlockPos(chunk.getStartX(),origin.getY(),chunk.getStartZ())));
                if (!ready && current<260) return;
                c.assertTrue(ready,"ticketed chunks did not all become entity-ticking within 260 ticks");
                structure.cleanup();
                for (var chunk:positions) {
                    c.assertTrue(tickets.synchro$getTicketSet(chunk.toLong()).stream().noneMatch(DungeonGenerator::isDungeonTicket),"ticket leaked at "+chunk);
                    c.assertTrue(simulation.synchro$getTickets(chunk.toLong()).stream().noneMatch(DungeonGenerator::isDungeonTicket),"simulation ticket leaked at "+chunk);
                }
                finished[0]=true;
                c.complete();
            });
        }
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 350, batchId = "boss_full_run")
    public void soloBossVictoryReturnsAndRewards(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld();
        var p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        Vec3d start=player.getPos();
        DungeonService.start(player);
        var run=DungeonService.find(player);
        c.runAtTick(80, () -> {
            c.assertTrue(run!=null && run.session!=null,"dummy was not ready");
            var s=run.structure;
            s.world.setBlockState(s.lever(),s.world.getBlockState(s.lever()).with(LeverBlock.POWERED,true));
            DungeonService.tick(player.getServer());
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO,"lever failed");
            run.session.second().requestTeleport(s.origin.getX()+26.5,s.origin.getY()-1,s.origin.getZ()+4.5);
            s.world.setBlockState(s.plate(),s.world.getBlockState(s.plate()).with(WeightedPressurePlateBlock.POWER,1));
            DungeonService.tick(player.getServer());
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO_COMPLETE,"plate failed");
            player.teleport(s.world,s.origin.getX()+46.5,s.origin.getY()+1,s.origin.getZ()+7.5,0,0);
            run.session.second().requestTeleport(s.origin.getX()+46.5,s.origin.getY()+1,s.origin.getZ()+10.5);
            DungeonService.tick(player.getServer());
            c.assertTrue(run.checkpoint==DungeonStage.BOSS && run.boss!=null,"pair did not start arena fight");
            c.assertTrue(s.world.getBlockState(s.pos(42,1,5)).isOf(Blocks.IRON_BARS),"arena gate not closed");
            var visuals=run.boss.visuals();
            c.assertTrue(s.world.getEntity(visuals.shield().getUuid())==visuals.shield()
                    && s.world.getEntity(visuals.core().getUuid())==visuals.core(),"boss display entities missing");
            c.assertTrue(((net.synchro.mod.mixin.BlockDisplayEntityAccessor)visuals.shield()).synchro$getBlockState().isOf(Blocks.IRON_BLOCK)
                    && ((net.synchro.mod.mixin.BlockDisplayEntityAccessor)visuals.core()).synchro$getBlockState().isOf(Blocks.AMETHYST_BLOCK),"boss display block types incorrect");
            var shieldNbt=visuals.shield().writeNbt(new net.minecraft.nbt.NbtCompound());
            var shieldScale=shieldNbt.getCompound("transformation").getList("scale",net.minecraft.nbt.NbtElement.FLOAT_TYPE);
            c.assertTrue(Math.abs(shieldScale.getFloat(0)-.8f)<.001 && Math.abs(shieldScale.getFloat(1)-1.2f)<.001
                    && Math.abs(shieldScale.getFloat(2)-.15f)<.001,"shield scale incorrect");
            c.assertTrue(!visuals.shield().saveNbt(new net.minecraft.nbt.NbtCompound()) && !visuals.core().saveNbt(new net.minecraft.nbt.NbtCompound()),"temporary visuals would persist in world saves");
            player.teleport(s.world,s.origin.getX()+48.5,s.origin.getY()+1,run.boss.boss.getZ()+.35,0,0);
            player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,new Vec3d(run.boss.boss.getX()-.8,run.boss.boss.getY()+1.3,run.boss.boss.getZ()+.35));
            var ray=net.synchro.mod.gadget.GadgetRaycast.castMagnet(player,18,net.minecraft.world.RaycastContext.ShapeType.COLLIDER);
            c.assertTrue(ray!=null && visuals.shieldBounds().raycast(ray.start(),ray.end()).isPresent(),"test ray missed shield");
            c.assertTrue(net.synchro.mod.boss.BossEncounter.pull(player),"magnet failed to grab display shield");
        });
        for (int cycle=0;cycle<3;cycle++) {
            final int which=cycle;
            int startTick=90+cycle*25;
            for (int t=startTick;t<startTick+11;t++) c.runAtTick(t, () -> {
                var s=run.structure;
                player.teleport(s.world,s.origin.getX()+48.5,s.origin.getY()+1,s.origin.getZ()+8.5,0,0);
                player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,run.boss.boss.getBoundingBox().getCenter());
                net.synchro.mod.gadget.MagnetService.pullTick(player);
            });
            c.runAtTick(startTick+11, () -> {
                var s=run.structure;
                player.teleport(s.world,s.origin.getX()+55.5,s.origin.getY()+1,s.origin.getZ()+8.5,90,0);
                if (which<2) c.assertTrue(run.boss.boss.damage(s.world.getDamageSources().playerAttack(player),1),"exposed core did not accept rear hit");
                else {
                    var dummy=run.session.second();
                    dummy.requestTeleport(s.origin.getX()+55.5,s.origin.getY()+1,s.origin.getZ()+9.5);
                    player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,net.minecraft.item.ItemStack.EMPTY);
                    c.assertTrue(net.synchro.mod.carry.CarryService.pickup(player,dummy,net.minecraft.util.Hand.MAIN_HAND),"could not pick up dummy for boss throw");
                    var carry=net.synchro.mod.carry.CarryService.find(player);
                    player.setYaw(90); player.setPitch(0); player.headYaw=90; player.prevHeadYaw=90;
                    c.assertTrue(net.synchro.mod.carry.CarryService.throwPassenger(player,new net.synchro.mod.network.ThrowRequestPayload(dummy.getId(),carry.token())),"boss throw failed");
                }
            });
        }
        c.runAtTick(95, () -> {
            double shift=run.boss.visuals().shieldBounds().minZ-(run.boss.boss.getZ()-.4);
            c.assertTrue(shift>.1 && shift<2.4,"shield targeting skipped interpolation: "+shift);
        });
        c.runAtTick(100, () -> {
            var visuals=run.boss.visuals();
            c.assertTrue(Math.abs(visuals.shieldBounds().minZ-(run.boss.boss.getZ()+2.1))<.01,"shield did not shift 2.5 blocks");
            var nbt=visuals.core().writeNbt(new net.minecraft.nbt.NbtCompound());
            float scale=nbt.getCompound("transformation").getList("scale",net.minecraft.nbt.NbtElement.FLOAT_TYPE).getFloat(0);
            c.assertTrue(Math.abs(scale-.4f)<.001,"open core scale incorrect: "+scale);
        });
        c.runAtTick(170, () -> {
            var s=run.structure;
            c.assertTrue(run.boss.won(),"three core hits did not win");
            c.assertTrue(run.boss.visuals().shield().isRemoved() && run.boss.visuals().core().isRemoved(),"victory left boss displays behind");
            player.teleport(s.world,s.origin.getX()+51.5,s.origin.getY()+1,s.origin.getZ()+8.5,0,0);
            DungeonService.tick(player.getServer());
            c.assertTrue(DungeonService.find(player)==null && SessionManager.find(player.getUuid())==null,"portal did not end run");
            c.assertTrue(player.getPos().squaredDistanceTo(start)<.01,"portal missed original location");
            c.assertTrue(player.getInventory().count(net.minecraft.item.Items.DIAMOND)>=3
                    && player.getInventory().contains(new net.minecraft.item.ItemStack(net.minecraft.item.Items.NETHERITE_INGOT))
                    && player.getInventory().contains(new net.minecraft.item.ItemStack(net.minecraft.item.Items.TOTEM_OF_UNDYING)),"victory rewards missing");
            c.assertTrue(s.world.getBlockState(s.pos(51,0,8)).isAir(),"arena was not cleaned");
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 350, batchId = "boss_duo_run")
    public void duoBossAndOverflowRewards(TestContext c) {
        var a=c.createMockCreativeServerPlayerInWorld();
        var b=c.createMockCreativeServerPlayerInWorld();
        var p=c.getAbsolutePos(new BlockPos(2,2,2));
        a.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        b.refreshPositionAndAngles(p.getX()+2.5,p.getY(),p.getZ()+.5,0,0);
        Vec3d originalA=a.getPos(),originalB=b.getPos();
        a.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
        var session=SessionManager.link(a,b);
        net.synchro.mod.soul.SoulLinkService.initialize(session);
        DungeonService.start(a);
        var run=DungeonService.find(a);
        c.runAtTick(80, () -> {
            var s=run.structure;
            s.world.setBlockState(s.lever(),s.world.getBlockState(s.lever()).with(LeverBlock.POWERED,true));
            DungeonService.tick(a.getServer());
            b.teleport(s.world,s.origin.getX()+26.5,s.origin.getY()-1,s.origin.getZ()+4.5,0,0);
            s.world.setBlockState(s.plate(),s.world.getBlockState(s.plate()).with(WeightedPressurePlateBlock.POWER,1));
            DungeonService.tick(a.getServer());
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO_COMPLETE,"duo did not solve rooms");
            a.teleport(s.world,s.origin.getX()+48.5,s.origin.getY()+1,s.origin.getZ()+8.5,0,0);
            b.teleport(s.world,s.origin.getX()+46.5,s.origin.getY()+1,s.origin.getZ()+10.5,0,0);
            DungeonService.tick(a.getServer());
            c.assertTrue(run.checkpoint==DungeonStage.BOSS && run.boss!=null,"duo did not start boss");
            c.assertTrue(!run.boss.boss.damage(s.world.getDamageSources().playerAttack(b),1),"closed shield accepted hit");
        });
        for (int cycle=0;cycle<3;cycle++) {
            final int which=cycle;
            int startTick=90+cycle*25;
            for (int t=startTick;t<startTick+11;t++) c.runAtTick(t, () -> {
                var s=run.structure;
                a.teleport(s.world,s.origin.getX()+48.5,s.origin.getY()+1,s.origin.getZ()+8.5,0,0);
                a.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,run.boss.boss.getBoundingBox().getCenter());
                a.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,new net.minecraft.item.ItemStack(net.synchro.mod.item.SynchroItems.MAGNET));
                net.synchro.mod.item.SynchroItems.MAGNET.usageTick(s.world,a,a.getMainHandStack(),70000);
            });
            c.runAtTick(startTick+11, () -> {
                var s=run.structure;
                b.teleport(s.world,s.origin.getX()+48.5,s.origin.getY()+1,s.origin.getZ()+8.5,0,0);
                c.assertTrue(!run.boss.boss.damage(s.world.getDamageSources().playerAttack(b),1),"front hit bypassed shield");
                b.teleport(s.world,s.origin.getX()+54.5,s.origin.getY()+1,s.origin.getZ()+8.5,0,0);
                if (which==1) {
                    b.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,new net.minecraft.item.ItemStack(net.synchro.mod.item.SynchroItems.GRAPPLE));
                    b.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,run.boss.boss.getBoundingBox().getCenter());
                    c.assertTrue(net.synchro.mod.gadget.GrappleService.toggle(b,net.minecraft.util.Hand.MAIN_HAND),"grapple did not target core");
                } else c.assertTrue(run.boss.boss.damage(s.world.getDamageSources().playerAttack(b),1),"partner rear hit failed");
            });
        }
        c.runAtTick(112, () -> {
            c.assertTrue(session.health().current()<session.health().maximum(),"telegraphed strike did not damage the shared pool");
            c.assertTrue(a.getHealth()==b.getHealth() && a.getHealth()==session.health().current(),"boss attack was not mirrored to the partner");
        });
        c.runAtTick(170, () -> {
            var s=run.structure;
            c.assertTrue(run.boss.won(),"duo did not defeat boss");
            for (int slot=0;slot<36;slot++) b.getInventory().setStack(slot,new net.minecraft.item.ItemStack(net.minecraft.item.Items.STONE,64));
            a.teleport(s.world,s.origin.getX()+51.5,s.origin.getY()+1,s.origin.getZ()+8.5,0,0);
            DungeonService.tick(a.getServer());
            c.assertTrue(DungeonService.find(a)==null && SessionManager.find(b.getUuid())==null,"duo session not finished");
            c.assertTrue(a.getPos().squaredDistanceTo(originalA)<.01 && b.getPos().squaredDistanceTo(originalB)<.01,"duo did not return to original positions");
            c.assertTrue(a.getInventory().count(net.minecraft.item.Items.DIAMOND)>=3 && a.getInventory().count(net.minecraft.item.Items.NETHERITE_INGOT)>=1,"first player reward missing");
            var drops=s.world.getEntitiesByClass(net.minecraft.entity.ItemEntity.class,new net.minecraft.util.math.Box(originalB,originalB).expand(3),e -> true);
            c.assertTrue(drops.stream().filter(e -> e.getStack().isOf(net.minecraft.item.Items.DIAMOND)).mapToInt(e -> e.getStack().getCount()).sum()>=3
                    && drops.stream().anyMatch(e -> e.getStack().isOf(net.minecraft.item.Items.NETHERITE_INGOT))
                    && drops.stream().anyMatch(e -> e.getStack().isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING)),"full inventory did not drop rewards at return position");
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 200, batchId = "boss_visual_cleanup")
    public void bossDisplaysRemovedOnDisconnect(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld();
        var pos=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        DungeonService.start(player);
        var run=DungeonService.find(player);
        c.runAtTick(80, () -> {
            c.assertTrue(run!=null && run.session!=null,"dummy not ready");
            var s=run.structure;
            run.checkpoint=DungeonStage.ROOM_TWO_COMPLETE;
            player.teleport(s.world,s.origin.getX()+46.5,s.origin.getY()+1,s.origin.getZ()+7.5,0,0);
            run.session.second().requestTeleport(s.origin.getX()+46.5,s.origin.getY()+1,s.origin.getZ()+10.5);
            DungeonService.tick(player.getServer());
            c.assertTrue(run.boss!=null,"boss did not spawn");
            var shield=run.boss.visuals().shield(); var core=run.boss.visuals().core();
            c.assertTrue(!shield.saveSelfNbt(new net.minecraft.nbt.NbtCompound()) && !core.saveSelfNbt(new net.minecraft.nbt.NbtCompound()),"displays are serializable");
            DungeonService.onDisconnect(player);
            c.assertTrue(shield.isRemoved() && core.isRemoved() && DungeonService.find(player)==null,"disconnect leaked boss visuals");
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 260, batchId = "dungeon_warp")
    public void warpCommandsMovePairAndRestoreMechanisms(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld();
        var p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        DungeonService.start(player);
        var run=DungeonService.find(player);
        c.runAtTick(100, () -> {
            c.assertTrue(run!=null && run.session!=null,"dummy was not ready");
            var s=run.structure; var dummy=run.session.second();
            var commands=player.getServer().getCommandManager(); var source=player.getCommandSource().withLevel(2).withSilent();
            commands.executeWithPrefix(source,"synchro dungeon warp 2");
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO && player.getX()==s.origin.getX()+16.5 && dummy.getX()==player.getX(),"warp 2 missed the pair or checkpoint");
            c.assertTrue(s.world.getBlockState(s.pos(14,1,5)).isAir() && s.world.getBlockState(s.pos(25,1,5)).isOf(Blocks.GLASS)
                    && s.world.getBlockState(s.pos(30,0,5)).isAir(),"warp 2 mechanism state incorrect");
            commands.executeWithPrefix(source,"synchro dungeon warp boss");
            c.assertTrue(run.checkpoint==DungeonStage.BOSS && run.boss!=null && player.getX()==s.origin.getX()+46.5
                    && dummy.getX()==player.getX(),"warp boss did not start encounter with the pair");
            c.assertTrue(s.world.getBlockState(s.pos(42,1,5)).isOf(Blocks.IRON_BARS)
                    && s.world.getBlockState(s.pos(30,0,5)).isOf(Blocks.STONE_BRICKS),"warp boss mechanisms incorrect");
            var oldBoss=run.boss; var changed=s.pos(30,0,5); var previous=player.getPos();
            s.world.setBlockState(changed,Blocks.DIAMOND_BLOCK.getDefaultState());
            commands.executeWithPrefix(source,"synchro dungeon warp 2");
            c.assertTrue(run.checkpoint==DungeonStage.BOSS && run.boss==oldBoss && player.getPos().equals(previous)
                    && s.world.getBlockState(changed).isOf(Blocks.DIAMOND_BLOCK),"blocked warp modified the world or session");
            s.world.setBlockState(changed,Blocks.STONE_BRICKS.getDefaultState());
            commands.executeWithPrefix(source,"synchro dungeon warp 2");
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO && run.boss==null && oldBoss.boss.isRemoved()
                    && oldBoss.visuals().shield().isRemoved() && s.world.getBlockState(changed).isAir(),"warp 2 failed to reset boss or bridge");
            var obstruction=s.pos(2,1,4);
            s.world.setBlockState(obstruction,Blocks.DIAMOND_BLOCK.getDefaultState());
            commands.executeWithPrefix(source,"synchro dungeon warp 1");
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO && s.world.getBlockState(obstruction).isOf(Blocks.DIAMOND_BLOCK),"warp overwrote occupied destination");
            s.world.setBlockState(obstruction,Blocks.AIR.getDefaultState());
            commands.executeWithPrefix(player.getCommandSource().withLevel(0).withSilent(),"synchro dungeon warp 1");
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO,"warp bypassed operator permissions");
            commands.executeWithPrefix(source,"synchro dungeon warp 1");
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_ONE && player.getX()==s.origin.getX()+2.5 && dummy.getX()==player.getX()
                    && s.world.getBlockState(s.pos(14,1,5)).isOf(Blocks.POLISHED_DEEPSLATE)
                    && !s.world.getBlockState(s.lever()).get(LeverBlock.POWERED),"warp 1 did not reset the pair and door");
            player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,net.minecraft.item.ItemStack.EMPTY);
            c.assertTrue(net.synchro.mod.carry.CarryService.pickup(player,dummy,net.minecraft.util.Hand.MAIN_HAND),"could not set up carry before warp");
            commands.executeWithPrefix(source,"synchro dungeon warp boss");
            c.assertTrue(run.checkpoint==DungeonStage.BOSS && run.boss!=null && !dummy.hasVehicle() && !player.hasPassengers()
                    && dummy.getX()==player.getX(),"warp did not safely release and move carried dummy");
            DungeonService.leave(player);
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 260, batchId = "warp_create_new")
    public void warpCreatesOneDungeonAndDummyFromOverworld(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld();
        var pos=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        var original=player.getPos();
        var commands=player.getServer().getCommandManager(); var source=player.getCommandSource().withLevel(2).withSilent();
        commands.executeWithPrefix(source,"synchro dungeon warp boss");
        var cancelled=DungeonService.find(player);
        c.assertTrue(cancelled!=null && cancelled.session==null,"warp did not start asynchronous preparation");
        commands.executeWithPrefix(source,"synchro dungeon warp 1");
        c.assertTrue(DungeonService.find(player)==cancelled,"pending warp created a second dungeon");
        DungeonService.leave(player);
        c.assertTrue(DungeonService.find(player)==null && player.getPos().squaredDistanceTo(original)<.001,"cancelling pending warp did not roll back");
        commands.executeWithPrefix(source,"synchro dungeon warp boss");
        var run=DungeonService.find(player);
        c.assertTrue(run!=null && run!=cancelled,"warp did not start a fresh run after cancellation");
        commands.executeWithPrefix(source,"synchro dungeon warp boss");
        c.assertTrue(DungeonService.find(player)==run,"repeated pending warp created a second run");
        c.runAtTick(140, () -> {
            c.assertTrue(DungeonService.find(player)==run && run.session!=null && run.checkpoint==DungeonStage.BOSS && run.boss!=null,"queued boss warp did not complete");
            var dummy=run.session.second(); var s=run.structure;
            c.assertTrue(dummy instanceof net.synchro.mod.entity.SynchroDummyEntity && s.world.getEntity(dummy.getUuid())==dummy
                    && DungeonService.find(dummy)==run && player.getX()==s.origin.getX()+46.5 && dummy.getX()==player.getX(),"new dummy or player not at boss");
            var volume=new net.minecraft.util.math.Box(s.point(0,-5,0),s.point(DungeonGenerator.LENGTH,DungeonGenerator.HEIGHT+1,DungeonGenerator.WIDTH));
            c.assertTrue(s.world.getEntitiesByClass(net.synchro.mod.entity.SynchroDummyEntity.class,volume,e -> e.isAlive()).size()==1
                    && s.world.getEntitiesByClass(net.synchro.mod.entity.TwoFacedBossEntity.class,volume,e -> e.isAlive()).size()==1,"duplicate dummy or boss");
            var oldBoss=run.boss.boss;
            commands.executeWithPrefix(source,"synchro dungeon warp boss");
            c.assertTrue(DungeonService.find(player)==run && run.boss!=null && oldBoss.isRemoved()
                    && s.world.getEntitiesByClass(net.synchro.mod.entity.TwoFacedBossEntity.class,volume,e -> e.isAlive()).size()==1,"repeated active boss warp leaked a boss or run");
            DungeonService.leave(player);
            c.assertTrue(player.getPos().squaredDistanceTo(original)<.001 && dummy.isRemoved(),"auto-created run did not restore player");
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 260, batchId = "warp_existing_dummy")
    public void warpReusesLinkedDummyAndLastPendingDestination(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld();
        var pos=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        net.synchro.mod.entity.DummyService.create(player);
        var session=SessionManager.find(player.getUuid()); var original=session.second();
        var source=player.getCommandSource().withLevel(2).withSilent(); var commands=player.getServer().getCommandManager();
        commands.executeWithPrefix(source,"synchro dungeon warp 1");
        var run=DungeonService.find(player);
        commands.executeWithPrefix(source,"synchro dungeon warp 2");
        c.assertTrue(run!=null && DungeonService.find(player)==run && SessionManager.find(player.getUuid())==session,"pending request replaced original link or run");
        c.runAtTick(140, () -> {
            var s=run.structure;
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO && run.boss==null && run.session==session && SessionManager.find(player.getUuid())==session,"last queued target was not used");
            c.assertTrue(run.session.second()==original && !original.isRemoved() && s.world.getEntity(original.getUuid())==original
                    && player.getX()==s.origin.getX()+16.5 && original.getX()==player.getX(),"existing dummy was duplicated or not moved");
            var volume=new net.minecraft.util.math.Box(s.point(0,-5,0),s.point(DungeonGenerator.LENGTH,DungeonGenerator.HEIGHT+1,DungeonGenerator.WIDTH));
            c.assertTrue(s.world.getEntitiesByClass(net.synchro.mod.entity.SynchroDummyEntity.class,volume,e -> e.isAlive()).size()==1,"duplicate existing dummy");
            DungeonService.leave(player);
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 180, batchId = "warp_existing_players")
    public void warpCreatesRunForExistingPlayerPair(TestContext c) {
        var a=c.createMockCreativeServerPlayerInWorld(); var b=c.createMockCreativeServerPlayerInWorld();
        var pos=c.getAbsolutePos(new BlockPos(2,2,2));
        a.refreshPositionAndAngles(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        b.refreshPositionAndAngles(pos.getX()+2.5,pos.getY(),pos.getZ()+.5,0,0);
        var beforeA=a.getPos(); var beforeB=b.getPos();
        var session=SessionManager.link(a,b); net.synchro.mod.soul.SoulLinkService.initialize(session);
        var commands=a.getServer().getCommandManager(); var source=a.getCommandSource().withLevel(2).withSilent();
        commands.executeWithPrefix(source,"synchro dungeon warp 2");
        var run=DungeonService.find(a);
        c.assertTrue(run!=null && run.session==session && DungeonService.find(b)==run
                && a.getPos().equals(beforeA) && b.getPos().equals(beforeB),"pair moved during preparation");
        c.runAtTick(140, () -> {
            c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO && a.getX()==run.structure.origin.getX()+16.5 && b.getX()==a.getX(),"existing player pair not warped together");
            commands.executeWithPrefix(source,"synchro dungeon warp boss");
            c.assertTrue(DungeonService.find(a)==run && run.checkpoint==DungeonStage.BOSS && run.boss!=null,"active pair warp replaced the run or missed boss");
            DungeonService.leave(a);
            c.assertTrue(a.getPos().squaredDistanceTo(beforeA)<.001 && b.getPos().squaredDistanceTo(beforeB)<.001,"player return points not preserved");
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 300, batchId = "occupied_old_sites")
    public void warpFindsHighSiteWithoutChangingOccupiedOldSites(TestContext c) {
        var world=c.getWorld(); var spawn=world.getSpawnPos();
        int oldY=Math.min(120,world.getTopY()-DungeonGenerator.HEIGHT-4);
        int highY=world.getTopY()-DungeonGenerator.HEIGHT-4;
        c.assertTrue(oldY!=highY,"test world has no higher fallback");
        var previous=new java.util.LinkedHashMap<BlockPos,net.minecraft.block.BlockState>();
        for (int n=0;n<8;n++) {
            BlockPos p=new BlockPos(spawn.getX()+2048+n*128,oldY,spawn.getZ()+2048);
            previous.put(p,world.getBlockState(p));
            world.setBlockState(p,(n%2==0?Blocks.STONE_BRICKS:Blocks.STONE).getDefaultState());
        }
        var player=c.createMockCreativeServerPlayerInWorld(); var pos=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        var before=player.getPos();
        player.getServer().getCommandManager().executeWithPrefix(player.getCommandSource().withLevel(2).withSilent(),"synchro dungeon warp 1");
        var run=DungeonService.find(player);
        c.assertTrue(run!=null && run.structure.origin.getY()==highY && player.getPos().equals(before),"occupied sites did not trigger safe high fallback");
        c.runAtTick(140, () -> {
            c.assertTrue(run.session!=null && run.checkpoint==DungeonStage.ROOM_ONE && player.getWorld()==world
                    && player.getPos().squaredDistanceTo(run.structure.point(2.5,1,4.5))<.001
                    && run.session.second().getPos().squaredDistanceTo(run.structure.point(2.5,1,6.5))<.001,
                    "fallback warp did not move the pair to room one");
            DungeonService.leave(player);
            for (int n=0;n<8;n++) {
                BlockPos p=new BlockPos(spawn.getX()+2048+n*128,oldY,spawn.getZ()+2048);
                c.assertTrue(world.getBlockState(p).isOf(n%2==0?Blocks.STONE_BRICKS:Blocks.STONE),"occupied block overwritten");
            }
            previous.forEach((p,state) -> world.setBlockState(p,state));
            c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100, batchId = "candidate_diagnostics")
    public void occupiedCandidateReportsExactReasonWithoutEdits(TestContext c) {
        var world=c.getWorld(); var origin=c.getAbsolutePos(new BlockPos(0,30,25));
        var occupied=origin.add(5,3,5);
        world.setBlockState(occupied,Blocks.DIAMOND_BLOCK.getDefaultState());
        try {
            DungeonGenerator.generate(world,origin);
            throw new AssertionError("occupied candidate accepted");
        } catch (DungeonGenerator.CandidateRejected expected) {
            c.assertTrue(expected.getMessage().contains(occupied.toString()),"rejection omitted occupied position");
        }
        c.assertTrue(world.getBlockState(occupied).isOf(Blocks.DIAMOND_BLOCK)
                && world.getBlockState(origin).isAir(),"candidate rejection altered world");
        world.setBlockState(occupied,Blocks.AIR.getDefaultState());
        var generated=DungeonGenerator.generate(world,origin);
        generated.cleanup();
        c.assertTrue(world.getBlockState(origin).isAir(),"subsequent attempt leaked blocks");
        c.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 260, batchId = "warp_fresh_one")
    public void freshWarpOneFromOverworld(TestContext c) { freshWarp(c,0); }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 260, batchId = "warp_fresh_two")
    public void freshWarpTwoFromOverworld(TestContext c) { freshWarp(c,1); }

    private void freshWarp(TestContext c,int target) {
        var player=c.createMockCreativeServerPlayerInWorld(); var world=player.getServerWorld();
        var pos=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        var before=player.getPos();
        player.getServer().getCommandManager().executeWithPrefix(player.getCommandSource().withLevel(2).withSilent(),
                target==0?"synchro dungeon warp 1":"synchro dungeon warp 2");
        var run=DungeonService.find(player);
        c.assertTrue(run!=null && player.getPos().equals(before) && player.getServerWorld()==world,"player moved during preparation");
        c.runAtTick(140, () -> {
            var s=run.structure; var session=run.session;
            c.assertTrue(session!=null && DungeonService.find(player)==run && run.checkpoint==(target==0?DungeonStage.ROOM_ONE:DungeonStage.ROOM_TWO) && run.boss==null,"wrong run or checkpoint");
            var dummy=session.second(); double x=target==0?2.5:16.5;
            c.assertTrue(player.getServerWorld()==world && dummy.getWorld()==world
                    && player.getPos().squaredDistanceTo(s.point(x,1,target==0?4.5:2.5))<.001
                    && dummy.getPos().squaredDistanceTo(s.point(x,1,target==0?6.5:8.5))<.001,"wrong warp destination");
            c.assertTrue(s.world.getBlockState(s.lever()).get(LeverBlock.POWERED)==(target==1),"incorrect room mechanism");
            DungeonService.leave(player); c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 340, batchId = "warp_failure_retry_two")
    public void failedWarpOneThenRoomTwo(TestContext c) { failedWarpRetry(c,1); }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 340, batchId = "warp_failure_retry_boss")
    public void failedWarpOneThenBoss(TestContext c) { failedWarpRetry(c,3); }

    private void failedWarpRetry(TestContext c,int target) {
        var player=c.createMockCreativeServerPlayerInWorld();
        var pos=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        var original=player.getPos(); var world=player.getServerWorld();
        var commands=player.getServer().getCommandManager(); var source=player.getCommandSource().withLevel(2).withSilent();
        commands.executeWithPrefix(source,"synchro dungeon warp 1");
        var failed=DungeonService.find(player);
        c.assertTrue(failed!=null && player.getPos().equals(original),"player moved before room ready");
        // Force a deterministic preparation failure, without introducing a production test hook.
        var obstruction=failed.structure.pos(2,1,6);
        world.setBlockState(obstruction,Blocks.DIAMOND_BLOCK.getDefaultState());
        c.runAtTick(140, () -> {
            c.assertTrue(DungeonService.find(player)==null && SessionManager.find(player.getUuid())==null
                    && player.getServerWorld()==world && player.getPos().squaredDistanceTo(original)<.001,
                    "failed start leaked a run, link, or teleport");
            world.setBlockState(obstruction,Blocks.AIR.getDefaultState());
            commands.executeWithPrefix(source,target==1?"synchro dungeon warp 2":"synchro dungeon warp boss");
            var retry=DungeonService.find(player);
            c.assertTrue(retry!=null && retry!=failed && player.getPos().squaredDistanceTo(original)<.001,"retry did not start safely");
            c.runAtTick(290, () -> {
                var dummy=retry.session==null?null:retry.session.second(); var s=retry.structure;
                double x=target==1?16.5:46.5;
                c.assertTrue(DungeonService.find(player)==retry && retry.checkpoint==(target==1?DungeonStage.ROOM_TWO:DungeonStage.BOSS) && (retry.boss!=null)==(target==3)
                        && dummy!=null && dummy.getWorld()==world && player.getServerWorld()==world
                        && player.getX()==s.origin.getX()+x && dummy.getX()==player.getX(),"retry did not reach selected room together");
                DungeonService.leave(player);
                c.complete();
            });
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 300, batchId = "trap_arena_solo")
    public void warpThreeWavesResetExitAndCleanup(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld();
        var p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        var original=player.getPos(); var world=c.getWorld();
        var commands=player.getServer().getCommandManager(); var source=player.getCommandSource().withLevel(2).withSilent();
        commands.executeWithPrefix(source,"synchro dungeon warp 3");
        var run=DungeonService.find(player);
        c.assertTrue(run!=null && player.getPos().equals(original),"warp moved player before preparation");
        c.runAtTick(140, () -> {
            var arena=run.trapArena; var dummy=run.session==null?null:run.session.second();
            c.assertTrue(arena!=null && dummy!=null && run.checkpoint==DungeonStage.ROOM_THREE
                    && arena.wave()==1 && arena.enemies().stream().filter(e -> e.isAlive()).count()==2,
                    "solo arena or first wave missing: arena="+arena+" checkpoint="+run.checkpoint
                            +" linked="+(run.session!=null)+" wave="+(arena==null?-1:arena.wave())
                            +" alive="+(arena==null?-1:arena.enemies().stream().filter(e -> e.isAlive()).count())
                            +" active="+(DungeonService.find(player)==run));
            var arenaBounds=new net.minecraft.util.math.Box(arena.point(1,0,1),arena.point(16,9,16));
            c.assertTrue(arenaBounds.contains(player.getPos()) && arenaBounds.contains(dummy.getPos()),
                    "participants did not arrive inside arena: "+player.getPos()+" / "+dummy.getPos());
            var old=arena.enemies();
            commands.executeWithPrefix(source,"synchro dungeon warp 3");
            c.runAtTick(160, () -> {
                c.assertTrue(run.trapArena==arena && old.stream().allMatch(e -> e.isRemoved())
                        && arena.wave()==1 && arena.enemies().stream().filter(e -> e.isAlive()).count()==2
                        && run.session.second()==dummy,"repeat warp leaked enemies, arena or dummy");
                var beforeReset=arena.enemies();
                DungeonService.recover(run);
                c.assertTrue(beforeReset.stream().allMatch(e -> e.isRemoved()) && arena.wave()==1
                        && arena.enemies().stream().filter(e -> e.isAlive()).count()==2
                        && player.getPos().squaredDistanceTo(run.checkpoint.recoveryFirst(run.structure))<.001
                        && dummy.getPos().squaredDistanceTo(run.checkpoint.recoverySecond(run.structure))<.001,
                        "checkpoint reset did not restore pair and restart wave safely");
                for (var enemy:arena.enemies()) if (enemy.isAlive()) enemy.damage(world.getDamageSources().playerAttack(player),100);
            });
            c.runAtTick(170, () -> {
                c.assertTrue(arena.wave()==2 && arena.enemies().stream().filter(e -> e.isAlive()).count()==3,"second wave missing");
                for (var enemy:arena.enemies()) if (enemy.isAlive()) enemy.damage(world.getDamageSources().playerAttack(player),100);
            });
            c.runAtTick(180, () -> {
                c.assertTrue(arena.complete(),"arena did not complete after finite waves");
                var mobs=arena.enemies();
                var changed=arena.pos(0,4,0); world.setBlockState(changed,Blocks.DIAMOND_BLOCK.getDefaultState());
                var exit=arena.point(8.5,1,14.5);
                player.teleport(world,exit.x,exit.y,exit.z,0,0);
                DungeonService.tick(player.getServer());
                c.assertTrue(run.checkpoint==DungeonStage.ROOM_TWO_COMPLETE && run.session.second()==dummy,
                        "arena exit did not return the linked pair");
                var arenaFloor=arena.pos(2,0,2);
                DungeonService.leave(player);
                c.assertTrue(world.getBlockState(arenaFloor).isAir() && mobs.stream().allMatch(e -> e.isRemoved())
                        && world.getBlockState(changed).isOf(Blocks.DIAMOND_BLOCK)
                        && DungeonService.find(player)==null && player.getPos().squaredDistanceTo(original)<.001,
                        "arena leave leaked objects or modified an unrelated block");
                world.setBlockState(changed,Blocks.AIR.getDefaultState());
                c.complete();
            });
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 250, batchId = "trap_gadgets")
    public void trapTargetsRespondToMagnetAndGrapple(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld(); var p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        player.getServer().getCommandManager().executeWithPrefix(player.getCommandSource().withLevel(2).withSilent(),"synchro dungeon warp 3");
        var run=DungeonService.find(player);
        c.runAtTick(100, () -> {
            var arena=run.trapArena;
            c.assertTrue(arena!=null && run.checkpoint==DungeonStage.ROOM_THREE && !arena.enemies().isEmpty(),"arena not ready");
            var enemy=arena.enemies().get(0); enemy.setAiDisabled(true);
            var at=arena.point(9.5,1,9.5); enemy.refreshPositionAndAngles(at.x,at.y,at.z,0,0);
            var playerAt=arena.point(5.5,1,5.5); player.teleport(c.getWorld(),playerAt.x,playerAt.y,playerAt.z,0,0);
            player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,Vec3d.ofCenter(arena.pos(8,1,8)));
            float before=enemy.getHealth(); net.synchro.mod.gadget.MagnetService.onUse(player);
            c.assertTrue(enemy.getHealth()<before,"magnet target did not damage arena enemy");
            c.runAtTick(125, () -> {
                enemy.refreshPositionAndAngles(at.x,at.y,at.z,0,0); enemy.setHealth(8); enemy.timeUntilRegen=0;
                player.teleport(c.getWorld(),playerAt.x,playerAt.y,playerAt.z,0,0);
                player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,Vec3d.ofCenter(arena.pos(8,8,8)));
                player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,new net.minecraft.item.ItemStack(net.synchro.mod.item.SynchroItems.GRAPPLE));
                c.assertTrue(net.synchro.mod.gadget.GrappleService.toggle(player,net.minecraft.util.Hand.MAIN_HAND),"grapple target not activated");
                c.assertTrue(enemy.getHealth()<8 && !net.synchro.mod.gadget.GrappleService.isActive(player),
                        "grapple trap did not damage arena enemy: health="+enemy.getHealth()
                        +" ray="+net.synchro.mod.gadget.GadgetRaycast.cast(player,net.synchro.mod.gadget.GrappleService.RANGE,net.minecraft.world.RaycastContext.ShapeType.COLLIDER));
                DungeonService.leave(player); c.complete();
            });
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 260, batchId = "trap_failure_and_replace")
    public void occupiedTrapArenaIsSafeAndPendingTargetCanChange(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld(); var p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        var commands=player.getServer().getCommandManager(); var source=player.getCommandSource().withLevel(2).withSilent();
        commands.executeWithPrefix(source,"synchro dungeon warp 1");
        var run=DungeonService.find(player); var world=c.getWorld();
        c.runAtTick(100, () -> {
            c.assertTrue(run.session!=null && run.checkpoint==DungeonStage.ROOM_ONE,"first room not ready");
            var dummy=run.session.second(); var before=player.getPos();
            var occupied=run.structure.pos(5,0,29); world.setBlockState(occupied,Blocks.DIAMOND_BLOCK.getDefaultState());
            commands.executeWithPrefix(source,"synchro dungeon warp 3");
            c.assertTrue(DungeonService.find(player)==run && run.trapArena==null && run.session.second()==dummy
                    && player.getPos().equals(before) && world.getBlockState(occupied).isOf(Blocks.DIAMOND_BLOCK),
                    "blocked arena modified world or active run");
            world.setBlockState(occupied,Blocks.AIR.getDefaultState());
            commands.executeWithPrefix(source,"synchro dungeon warp 3");
            var arena=run.trapArena;
            c.assertTrue(arena!=null && player.getPos().equals(before),"arena preparation moved player");
            commands.executeWithPrefix(source,"synchro dungeon warp boss");
            c.runAtTick(150, () -> {
                c.assertTrue(DungeonService.find(player)==run && run.checkpoint==DungeonStage.BOSS && run.boss!=null
                        && run.session.second()==dummy && arena.enemies().isEmpty(),"pending boss did not replace pending room 3");
                var floor=arena.pos(2,0,2);
                DungeonService.leave(player);
                c.assertTrue(world.getBlockState(floor).isAir() && DungeonService.find(player)==null,"unused arena leaked after leave");
                c.complete();
            });
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 200, batchId = "trap_death_and_fall")
    public void trapArenaLethalDummyDamageAndFallResetPair(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld(); var p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        player.getServer().getCommandManager().executeWithPrefix(player.getCommandSource().withLevel(2).withSilent(),"synchro dungeon warp 3");
        var run=DungeonService.find(player);
        c.runAtTick(80, () -> {
            c.assertTrue(run.session!=null && run.checkpoint==DungeonStage.ROOM_THREE && run.trapArena!=null,"arena not ready");
            var dummy=run.session.second(); var arena=run.trapArena; var firstWave=arena.enemies();
            dummy.damage(c.getWorld().getDamageSources().inWall(),100);
            c.assertTrue(dummy.isAlive() && player.isAlive() && SessionManager.find(player.getUuid())==run.session
                    && firstWave.stream().allMatch(e -> e.isRemoved()) && arena.wave()==1
                    && player.getPos().squaredDistanceTo(run.checkpoint.recoveryFirst(run.structure))<.001
                    && dummy.getPos().squaredDistanceTo(run.checkpoint.recoverySecond(run.structure))<.001,
                    "lethal damage did not reset arena and pair");
            var secondWave=arena.enemies();
            dummy.requestTeleport(dummy.getX(),run.structure.origin.getY()-4,dummy.getZ());
            DungeonService.tick(player.getServer());
            c.assertTrue(secondWave.stream().allMatch(e -> e.isRemoved()) && arena.wave()==1
                    && dummy.getPos().squaredDistanceTo(run.checkpoint.recoverySecond(run.structure))<.001
                    && SessionManager.find(player.getUuid())==run.session,"fall did not reset arena and preserve link");
            DungeonService.leave(player); c.complete();
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 1400, batchId = "raft_complete")
    public void raftMovesPairStopsForBothGadgetsAndResets(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld(); var p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        var original=player.getPos(); var commands=player.getServer().getCommandManager();
        var source=player.getCommandSource().withLevel(2).withSilent();
        commands.executeWithPrefix(source,"synchro dungeon warp 4"); var run=DungeonService.find(player);
        c.assertTrue(run!=null && player.getPos().equals(original),"warp moved player during preparation");
        int[] phase={0}; boolean[] sections=new boolean[4]; var holder=new net.synchro.mod.dungeon.trial.RaftTrial[1]; var partner=new net.minecraft.entity.LivingEntity[1];
        c.runAtEveryTick(() -> {
            var raft=run.raftTrial;
            if (raft==null || run.session==null || run.checkpoint!=DungeonStage.ROOM_FOUR) return;
            var dummy=run.session.second();
            sections[raft.section()]=true;
            if (raft.windLane()>=0) {
                int safeLane=raft.windLane()<6?8:3;
                player.teleport(c.getWorld(),player.getX(),player.getY(),run.structure.origin.getZ()+48+safeLane+.5,player.getYaw(),player.getPitch());
            }
            c.assertTrue(Math.abs(dummy.getX()-player.getX())<.01 && raft.section()>=0 && raft.section()<4,
                    "pair separated during route");
            if (phase[0]==0 && raft.raftX()==10) {
                holder[0]=raft; partner[0]=dummy;
                for (int x=(run.structure.origin.getX()+net.synchro.mod.dungeon.trial.RaftTrial.MIN_X)>>4;
                     x<=(run.structure.origin.getX()+net.synchro.mod.dungeon.trial.RaftTrial.MAX_X)>>4;x++)
                    for (int z=(run.structure.origin.getZ()+48+net.synchro.mod.dungeon.trial.RaftTrial.MIN_Z)>>4;
                         z<=(run.structure.origin.getZ()+48+net.synchro.mod.dungeon.trial.RaftTrial.MAX_Z)>>4;z++) {
                        var chunk=new net.minecraft.util.math.ChunkPos(x,z);
                        c.assertTrue(c.getWorld().getChunkManager().isTickingFutureReady(chunk.toLong())
                                && c.getWorld().shouldTickEntity(new BlockPos(chunk.getStartX(),run.structure.origin.getY(),chunk.getStartZ())),
                                "route chunk not ticking: "+chunk);
                    }
                c.assertTrue(!raft.gateOpen(true) && Math.abs(player.getX()-(run.structure.origin.getX()+11.5))<.01
                        && Math.abs(dummy.getX()-player.getX())<.01,"raft did not transport player and dummy to first gate");
                player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,Vec3d.ofCenter(raft.pos(12,2,9)));
                net.synchro.mod.gadget.MagnetService.onUse(player);
                c.assertTrue(raft.gateOpen(true) && c.getWorld().getBlockState(raft.pos(14,1,4)).isAir(),"magnet did not open first gate");
                phase[0]=1;
            } else if (phase[0]==1 && raft.raftX()==20) {
                c.assertTrue(!raft.gateOpen(false) && Math.abs(dummy.getX()-player.getX())<.01,"raft missed second gate or lost dummy");
                player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,Vec3d.ofCenter(raft.pos(22,3,9)));
                player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,new net.minecraft.item.ItemStack(net.synchro.mod.item.SynchroItems.GRAPPLE));
                c.assertTrue(net.synchro.mod.gadget.GrappleService.toggle(player,net.minecraft.util.Hand.MAIN_HAND)
                        && raft.gateOpen(false) && !net.synchro.mod.gadget.GrappleService.isActive(player),"grapple did not open second gate");
                phase[0]=2;
            } else if (phase[0]==2 && raft.complete()) {
                c.assertTrue(raft.raftX()==net.synchro.mod.dungeon.trial.RaftTrial.FINISH_X && sections[0] && sections[1] && sections[2] && sections[3] && raft.windImpacts()==3 && raft.windHits()==0 && run.session.second()==partner[0] && Math.abs(dummy.getX()-player.getX())<.01,
                        "raft did not deliver pair to finish");
                commands.executeWithPrefix(source,"synchro dungeon warp 4"); phase[0]=3;
            } else if (phase[0]==3 && raft.raftX()==4 && !raft.complete()) {
                c.assertTrue(run.raftTrial==holder[0] && run.session.second()==partner[0] && !raft.gateOpen(true) && !raft.gateOpen(false)
                        && raft.windLane()==-1 && raft.windImpacts()==0 && raft.windHits()==0,
                        "repeat warp duplicated raft or failed to reset gates");
                var start=raft.pos(4,0,4); var end=raft.pos(net.synchro.mod.dungeon.trial.RaftTrial.FINISH_X,0,4);
                c.assertTrue(c.getWorld().getBlockState(end).isAir(),"repeat warp left old deck at finish");
                var changed=raft.pos(1,-5,1);
                c.getWorld().setBlockState(changed,Blocks.DIAMOND_BLOCK.getDefaultState());
                DungeonService.leave(player);
                c.assertTrue(c.getWorld().getBlockState(changed).isOf(Blocks.DIAMOND_BLOCK)
                        && c.getWorld().getBlockState(start).isAir() && c.getWorld().getBlockState(end).isAir()
                        && DungeonService.find(player)==null && player.getPos().squaredDistanceTo(original)<.001,"raft cleanup or return failed");
                c.getWorld().setBlockState(changed,Blocks.AIR.getDefaultState());
                phase[0]=4; c.complete();
            }
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 650, batchId = "raft_carry_recover")
    public void raftCarriesPassengerAndRecoversFromFallAndDeath(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld(); var p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        player.getServer().getCommandManager().executeWithPrefix(player.getCommandSource().withLevel(2).withSilent(),"synchro dungeon warp 4");
        var run=DungeonService.find(player); int[] phase={0};
        c.runAtEveryTick(() -> {
            var raft=run.raftTrial;
            if (raft==null || run.session==null || run.checkpoint!=DungeonStage.ROOM_FOUR) return;
            var dummy=run.session.second();
            if (phase[0]==0 && raft.raftX()==10) {
                player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,net.minecraft.item.ItemStack.EMPTY);
                c.assertTrue(net.synchro.mod.carry.CarryService.pickup(player,dummy,net.minecraft.util.Hand.MAIN_HAND),"could not pick up dummy on raft");
                player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,Vec3d.ofCenter(raft.pos(12,2,9)));
                net.synchro.mod.gadget.MagnetService.onUse(player);
                c.assertTrue(raft.gateOpen(true),"magnet failed while carrying"); phase[0]=1;
            } else if (phase[0]==1 && raft.raftX()>10) {
                c.assertTrue(net.synchro.mod.carry.CarryService.isCarrying(player,dummy)
                        && dummy.getY()>=player.getY()+player.getHeight()-.4,"moving raft lost carried dummy");
                DungeonService.recover(run);
                c.assertTrue(raft.raftX()==4 && dummy.getVehicle()==null
                        && player.getPos().squaredDistanceTo(run.checkpoint.recoveryFirst(run.structure))<.001
                        && dummy.getPos().squaredDistanceTo(run.checkpoint.recoverySecond(run.structure))<.001,
                        "checkpoint did not reset raft and safely release carry");
                dummy.damage(c.getWorld().getDamageSources().inWall(),100);
                c.assertTrue(dummy.isAlive() && player.isAlive() && run.checkpoint==DungeonStage.ROOM_FOUR
                        && raft.raftX()==4 && SessionManager.find(player.getUuid())==run.session,"death did not recover raft session");
                dummy.requestTeleport(dummy.getX(),run.structure.origin.getY()-4,dummy.getZ());
                DungeonService.tick(player.getServer());
                c.assertTrue(raft.raftX()==4 && dummy.getPos().squaredDistanceTo(run.checkpoint.recoverySecond(run.structure))<.001,
                        "fall did not recover raft session");
                phase[0]=2; DungeonService.leave(player); c.complete();
            }
        });
    }
    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 1000, batchId = "raft_wind_hit")
    public void raftWindWarnsAndPushesPlayerButNotPassiveDummy(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld(); var p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        player.getServer().getCommandManager().executeWithPrefix(player.getCommandSource().withLevel(2).withSilent(),"synchro dungeon warp 4");
        var run=DungeonService.find(player); int[] phase={0}, warningTicks={0};
        c.runAtEveryTick(() -> {
            var raft=run.raftTrial;
            if (raft==null || run.session==null || run.checkpoint!=DungeonStage.ROOM_FOUR) return;
            var dummy=run.session.second();
            if (phase[0]==0 && raft.raftX()==10) {
                player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,Vec3d.ofCenter(raft.pos(12,2,9)));
                net.synchro.mod.gadget.MagnetService.onUse(player);
                c.assertTrue(raft.gateOpen(true),"magnet failed"); phase[0]=1;
            } else if (phase[0]==1 && raft.raftX()==20) {
                player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,Vec3d.ofCenter(raft.pos(22,3,9)));
                player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,new net.minecraft.item.ItemStack(net.synchro.mod.item.SynchroItems.GRAPPLE));
                c.assertTrue(net.synchro.mod.gadget.GrappleService.toggle(player,net.minecraft.util.Hand.MAIN_HAND),"grapple failed"); phase[0]=2;
            } else if (phase[0]==2 && raft.windLane()>=0) {
                warningTicks[0]++;
                c.assertTrue(raft.windImpacts()==0 && raft.windHits()==0,"wind hit before warning ended");
            } else if (phase[0]==2 && raft.windImpacts()==1) {
                c.assertTrue(warningTicks[0]>=39 && raft.windHits()==1 && Math.abs(player.getVelocity().z)>=.4
                        && Math.abs(dummy.getZ()-(run.structure.origin.getZ()+55.5))<.01,
                        "wind did not warn and push only active player");
                DungeonService.recover(run);
                c.assertTrue(raft.windLane()==-1 && raft.windImpacts()==0 && raft.windHits()==0 && raft.raftX()==4
                        && dummy.getPos().squaredDistanceTo(run.checkpoint.recoverySecond(run.structure))<.001,
                        "wind or pair not reset after recovery");
                phase[0]=3; DungeonService.leave(player); c.complete();
            }
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 400, batchId = "raft_occupied")
    public void occupiedRaftAreaLeavesWorldAndSessionUnchanged(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld(); var p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        var commands=player.getServer().getCommandManager(); var source=player.getCommandSource().withLevel(2).withSilent();
        commands.executeWithPrefix(source,"synchro dungeon warp 1"); var run=DungeonService.find(player);
        c.runAtEveryTick(() -> {
            if (run.session==null || run.checkpoint!=DungeonStage.ROOM_ONE) return;
            var dummy=run.session.second(); var before=player.getPos();
            var occupied=run.structure.origin.add(90,0,53);
            c.getWorld().setBlockState(occupied,Blocks.DIAMOND_BLOCK.getDefaultState());
            commands.executeWithPrefix(source,"synchro dungeon warp 4");
            c.assertTrue(DungeonService.find(player)==run && run.raftTrial==null && run.session.second()==dummy
                    && player.getPos().equals(before) && c.getWorld().getBlockState(occupied).isOf(Blocks.DIAMOND_BLOCK),
                    "occupied raft area changed world or active session");
            DungeonService.leave(player);
            c.assertTrue(c.getWorld().getBlockState(occupied).isOf(Blocks.DIAMOND_BLOCK),"cleanup removed foreign block");
            c.getWorld().setBlockState(occupied,Blocks.AIR.getDefaultState()); c.complete();
        });
    }

    private static String raftChunkStatus(DungeonService.Run run) {
        var w=run.structure.world; var origin=run.structure.origin; var text=new StringBuilder();
        for (int x=origin.getX()>>4;x<=(origin.getX()+net.synchro.mod.dungeon.trial.RaftTrial.MAX_X)>>4;x++)
            for (int z=(origin.getZ()+48)>>4;z<=(origin.getZ()+60)>>4;z++) {
                var pos=new net.minecraft.util.math.ChunkPos(x,z);
                text.append(pos).append(':').append(w.getChunkManager().isTickingFutureReady(pos.toLong()))
                    .append('/').append(w.shouldTickEntity(new BlockPos(pos.getStartX(),origin.getY(),pos.getStartZ()))).append(' ');
            }
        return text.toString();
    }

}
