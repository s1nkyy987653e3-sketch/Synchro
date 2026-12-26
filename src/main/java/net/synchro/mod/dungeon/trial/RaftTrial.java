package net.synchro.mod.dungeon.trial;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.synchro.mod.carry.CarryService;
import net.synchro.mod.carry.ThrowTracking;
import net.synchro.mod.dungeon.DungeonService;
import net.synchro.mod.gadget.GadgetRaycast;
import net.synchro.mod.gadget.GrappleService;
import net.synchro.mod.gadget.MagnetService;
import net.synchro.mod.mixin.ChunkTicketManagerAccessor;
import net.synchro.mod.mixin.ServerChunkManagerAccessor;
import net.synchro.mod.mixin.SimulationDistanceAccessor;

/** Owned, server-controlled block raft in an isolated test chamber. */
public final class RaftTrial {
    private static final ChunkTicketType<Long> TICKET=ChunkTicketType.create("synchro_raft_trial",Comparator.<Long>naturalOrder());
    // Room-local geometry shared with warp readiness and the route tests.
    public static final int MIN_X=-1, MAX_X=103, MIN_Z=-1, MAX_Z=13;
    public static final int FINISH_X=95;
    private static final int[] SECTION_STARTS={4,28,52,76};
    private static final BlockState DECK=Blocks.SPRUCE_PLANKS.getDefaultState();
    private static final BlockState GATE=Blocks.IRON_BARS.getDefaultState();
    private final DungeonService.Run run;
    private final ServerWorld world;
    private final BlockPos origin;
    private final Map<BlockPos,BlockState> placed=new LinkedHashMap<>();
    private final List<ChunkPos> tickets=new ArrayList<>();
    private int raftX=4;
    private boolean active,firstGate,secondGate,complete;
    private long lastMove;
    private int windMask, windLane=-1, windImpacts, windHits;
    private long windDeadline;
    private String waiting="not started";
    private RaftTrial(DungeonService.Run run) { this.run=run; world=run.structure.world; origin=run.structure.origin.add(0,0,48); }
    public BlockPos pos(int x,int y,int z) { return origin.add(x,y,z); }
    public Vec3d point(double x,double y,double z) { return Vec3d.of(origin).add(x,y,z); }
    public int raftX() { return raftX; }
    public int section() {
        int section=0;
        for (int i=1;i<SECTION_STARTS.length;i++) if (raftX>=SECTION_STARTS[i]) section=i;
        return section;
    }
    public int windLane() { return windLane; }
    public int windImpacts() { return windImpacts; }
    public int windHits() { return windHits; }
    public String waiting() { return waiting; }
    public boolean complete() { return complete; }
    public boolean gateOpen(boolean magnet) { return magnet?firstGate:secondGate; }
    private SimulationDistanceAccessor simulation() {
        var manager=(ServerChunkManagerAccessor)world.getChunkManager();
        return (SimulationDistanceAccessor)((ChunkTicketManagerAccessor)manager.synchro$getTicketManager()).synchro$getSimulationTracker();
    }
    private void put(BlockPos p,BlockState state) {
        if (!world.setBlockState(p,state,Block.NOTIFY_LISTENERS)) throw new IllegalStateException("Не удалось изменить блок плота: "+p);
        if (state.isAir()) placed.remove(p); else placed.put(p.toImmutable(),state);
    }
    private void place(int x,int y,int z,BlockState state) { put(pos(x,y,z),state); }
    private boolean owned(BlockPos p,BlockState state) {
        BlockState recorded=placed.get(p), current=world.getBlockState(p);
        if (recorded==null) return false;
        // Bar connections update when neighboring bars change; ownership is by
        // block type, while unrelated replacement blocks remain protected.
        if (state.isOf(Blocks.IRON_BARS)) return recorded.isOf(Blocks.IRON_BARS) && current.isOf(Blocks.IRON_BARS);
        return state.equals(recorded) && state.equals(current);
    }
    public static RaftTrial create(DungeonService.Run run) {
        RaftTrial r=new RaftTrial(run);
        if (r.origin.getY()-5<r.world.getBottomY() || r.origin.getY()+8>=r.world.getTopY()
                || !r.world.getWorldBorder().contains(r.pos(MIN_X,0,MIN_Z)) || !r.world.getWorldBorder().contains(r.pos(MAX_X,0,MAX_Z)))
            throw new IllegalStateException("Маршрут плота выходит за границы мира.");
        for (int x=r.pos(MIN_X,0,0).getX()>>4;x<=r.pos(MAX_X,0,0).getX()>>4;x++)
            for (int z=r.pos(0,0,MIN_Z).getZ()>>4;z<=r.pos(0,0,MAX_Z).getZ()>>4;z++) r.world.getChunk(x,z);
        Box volume=new Box(Vec3d.of(r.pos(MIN_X,-5,MIN_Z)),Vec3d.of(r.pos(MAX_X+1,9,MAX_Z+1)));
        if (!r.world.getOtherEntities(null,volume).isEmpty()) throw new IllegalStateException("Маршрут плота занят существами.");
        for (int x=MIN_X;x<=MAX_X;x++) for (int z=MIN_Z;z<=MAX_Z;z++) for (int y=-5;y<=8;y++) {
            BlockPos p=r.pos(x,y,z);
            if (!r.world.getBlockState(p).isAir() || !r.world.getFluidState(p).isEmpty() || r.world.getBlockEntity(p)!=null)
                throw new IllegalStateException("Маршрут плота занят: "+p+" блок="+r.world.getBlockState(p)+" жидкость="+r.world.getFluidState(p)+" blockEntity="+(r.world.getBlockEntity(p)!=null));
        }
        if (!r.world.getOtherEntities(null,volume).isEmpty()) throw new IllegalStateException("Маршрут плота занят существами.");
        try {
            for (int x=0;x<=102;x++) for (int z=0;z<=12;z++) {
                r.place(x,-5,z,Blocks.BLACK_CONCRETE.getDefaultState());
                if (x==0 || x==102 || z==0 || z==12)
                    for (int y=-4;y<=7;y++) r.place(x,y,z,Blocks.POLISHED_DEEPSLATE.getDefaultState());
                if (x>=99 && x<=101 && z>=2 && z<=9) r.place(x,0,z,Blocks.STONE_BRICKS.getDefaultState());
                if (x>=1 && x<=3 && z>=2 && z<=9) r.place(x,0,z,Blocks.STONE_BRICKS.getDefaultState());
            }
            for (int x=2;x<=102;x+=6) for (int z:new int[]{1,11}) r.place(x,7,z,Blocks.GLOWSTONE.getDefaultState());
            r.place(12,2,9,Blocks.IRON_BLOCK.getDefaultState());
            r.place(22,3,9,Blocks.GOLD_BLOCK.getDefaultState());
            for (int gx:new int[]{14,24}) for (int y=1;y<=3;y++) for (int z=4;z<=7;z++) r.place(gx,y,z,GATE);
            for (int x=4;x<8;x++) for (int z=2;z<=9;z++) r.place(x,0,z,DECK);
            for (int x=r.pos(MIN_X,0,0).getX()>>4;x<=r.pos(MAX_X,0,0).getX()>>4;x++)
                for (int z=r.pos(0,0,MIN_Z).getZ()>>4;z<=r.pos(0,0,MAX_Z).getZ()>>4;z++) {
                    ChunkPos chunk=new ChunkPos(x,z); r.tickets.add(chunk);
                    r.world.getChunkManager().addTicket(TICKET,chunk,2,r.origin.asLong());
                    r.simulation().synchro$add(TICKET,chunk,31,r.origin.asLong());
                }
            return r;
        } catch (RuntimeException failure) {
            try { r.close(); } catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }
    /** Validate all restoration positions before altering the raft or barriers. */
    public void reset() {
        for (int x=4;x<8;x++) for (int z=2;z<=9;z++) {
            BlockPos p=pos(x,0,z);
            if (!world.getBlockState(p).isAir() && !owned(p,DECK)) throw new IllegalStateException("Старт плота занят: "+p);
        }
        for (int gx:new int[]{14,24}) for (int y=1;y<=3;y++) for (int z=4;z<=7;z++) {
            BlockPos p=pos(gx,y,z);
            if (!world.getBlockState(p).isAir() && !owned(p,GATE)) throw new IllegalStateException("Препятствие изменено: "+p);
            if (world.getBlockState(p).isAir() && !world.getOtherEntities(null,new Box(p).contract(1e-7)).isEmpty())
                throw new IllegalStateException("Препятствие занято существом: "+p);
        }
        for (int x=raftX;x<raftX+4;x++) for (int z=2;z<=9;z++) {
            BlockPos p=pos(x,0,z);
            if (owned(p,DECK)) put(p,Blocks.AIR.getDefaultState());
        }
        for (int gx:new int[]{14,24}) for (int y=1;y<=3;y++) for (int z=4;z<=7;z++) {
            BlockPos p=pos(gx,y,z); if (world.getBlockState(p).isAir()) put(p,GATE);
        }
        for (int x=4;x<8;x++) for (int z=2;z<=9;z++) place(x,0,z,DECK);
        raftX=4; firstGate=false; secondGate=false; complete=false; active=true; lastMove=world.getTime();
        windMask=0; windLane=-1; windImpacts=0; windHits=0; windDeadline=0;
        run.initiator.sendMessage(Text.literal("Плот: держитесь вдвоём на палубе. У первой решётки наведите магнит на железо, у второй крюк на золото."),false);
    }
    public void stop() { active=false; }
    private boolean aboard(LivingEntity e) {
        if (e.hasVehicle()) {
            Entity carrier=e.getVehicle();
            return carrier instanceof ServerPlayerEntity p && CarryService.isCarrying(p,e) && aboard(p);
        }
        Vec3d p=e.getPos();
        return e.getWorld()==world && p.x>=origin.getX()+raftX && p.x<origin.getX()+raftX+4
                && p.z>=origin.getZ()+2 && p.z<origin.getZ()+10
                && p.y>=origin.getY()+.85 && p.y<=origin.getY()+3.5;
    }
    private void shift(LivingEntity e) {
        if (e.hasVehicle()) return;
        Vec3d p=e.getPos().add(1,0,0);
        if (e instanceof ServerPlayerEntity player) {
            player.teleport(world,p.x,p.y,p.z,player.getYaw(),player.getPitch());
            if (CarryService.find(player)!=null) {
                LivingEntity passenger=CarryService.find(player).passenger();
                player.updatePassengerPosition(passenger); ThrowTracking.request(passenger);
            }
        } else { e.requestTeleport(p.x,p.y,p.z); ThrowTracking.request(e); }
        e.fallDistance=0;
    }
    /** Wind is aimed at the active player's lane, never at a passive dummy. */
    private void tickWind() {
        long now=world.getTime();
        if (windLane<0) {
            int index=raftX>=78?2:raftX>=55?1:raftX>=32?0:-1;
            if (index>=0 && (windMask & (1<<index))==0 && aboard(run.initiator)) {
                windMask|=1<<index;
                windLane=Math.max(2,Math.min(9,net.minecraft.util.math.MathHelper.floor(run.initiator.getZ()-origin.getZ())));
                windDeadline=now+40;
                world.playSound(null,run.initiator.getBlockPos(),SoundEvents.ENTITY_IRON_GOLEM_DAMAGE,SoundCategory.BLOCKS,1f,.7f);
                run.initiator.sendMessage(Text.literal("Порыв через две секунды! Уйдите с отмеченной полосы."),true);
            }
        }
        if (windLane<0) return;
        double x=origin.getX()+raftX+2, y=origin.getY()+1.1, z=origin.getZ()+windLane+.5;
        if (now<windDeadline) {
            if (now%4==0) world.spawnParticles(ParticleTypes.FLAME,x,y,z,8,1.7,.05,.25,0);
            return;
        }
        world.playSound(null,BlockPos.ofFloored(x,y,z),SoundEvents.ENTITY_IRON_GOLEM_DAMAGE,SoundCategory.BLOCKS,1f,1.4f);
        world.spawnParticles(ParticleTypes.CLOUD,x,y+1,z,20,1.7,.6,.25,.02);
        for (LivingEntity participant:new LivingEntity[]{run.session.first(),run.session.second()}) {
            if (!(participant instanceof ServerPlayerEntity player) || !aboard(player)) continue;
            if (player.getBoundingBox().maxZ<=origin.getZ()+windLane || player.getBoundingBox().minZ>=origin.getZ()+windLane+1) continue;
            double direction=windLane<6?-1:1;
            player.setVelocity(player.getVelocity().add(0,.12,direction*.45));
            player.velocityModified=true;
            player.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(player));
            windHits++;
        }
        windImpacts++; windLane=-1;
    }
    public void tick() {
        if (!active || complete) return;
        tickWind();
        if (world.getTime()-lastMove<6) return;
        if (raftX==10 && !firstGate || raftX==20 && !secondGate) return;
        if (!aboard(run.session.first()) || !aboard(run.session.second())) {
            waiting="participants not aboard: "+run.session.first().getPos()+" / "+run.session.second().getPos(); return;
        }
        for (int x=raftX;x<raftX+4;x++) for (int z=2;z<=9;z++)
            if (!owned(pos(x,0,z),DECK)) throw new IllegalStateException("Палуба изменена: "+pos(x,0,z));
        for (int z=2;z<=9;z++) {
            BlockPos p=pos(raftX+4,0,z);
            if (!world.getBlockState(p).isAir() || !world.getOtherEntities(null,new Box(p).stretch(0,3,0),e -> e!=run.session.first() && e!=run.session.second()).isEmpty()) {
                waiting="leading edge blocked at "+p+": "+world.getBlockState(p); return;
            }
        }
        for (LivingEntity e:new LivingEntity[]{run.session.first(),run.session.second()})
            if (!world.isSpaceEmpty(e,e.getBoundingBox().offset(1,0,0))) { waiting="participant collision: "+e.getPos(); return; }
        for (int z=2;z<=9;z++) place(raftX+4,0,z,DECK);
        shift(run.session.first()); shift(run.session.second());
        for (int z=2;z<=9;z++) put(pos(raftX,0,z),Blocks.AIR.getDefaultState());
        int previousSection=section();
        raftX++; lastMove=world.getTime(); waiting="moving";
        if (section()!=previousSection)
            run.initiator.sendMessage(Text.literal("Маршрут плота: участок "+(section()+1)+" из "+SECTION_STARTS.length),true);
        if (raftX==10) run.initiator.sendMessage(Text.literal("Плот остановлен: наведите магнит на железный блок справа."),true);
        if (raftX==20) run.initiator.sendMessage(Text.literal("Плот остановлен: наведите крюк на золотой блок справа."),true);
        if (raftX==FINISH_X) {
            complete=true; active=false;
            run.initiator.sendMessage(Text.literal("Плот прибыл! Испытание пройдено; выходите из данжа или используйте warp."),false);
        }
    }
    public boolean activate(ServerPlayerEntity player,boolean magnet) {
        if (!active || player.getWorld()!=world || DungeonService.find(player)!=run || !player.isAlive() || player.isSpectator()
                || player.hasVehicle() || !aboard(player) || (magnet ? raftX!=10 || firstGate : raftX!=20 || secondGate)) return false;
        var ray=magnet?GadgetRaycast.castMagnet(player,MagnetService.RANGE,RaycastContext.ShapeType.COLLIDER)
                :GadgetRaycast.cast(player,GrappleService.RANGE,RaycastContext.ShapeType.COLLIDER);
        BlockPos target=pos(magnet?12:22,magnet?2:3,9);
        if (ray==null || ray.blockHit().getType()!=HitResult.Type.BLOCK || !ray.blockHit().getBlockPos().equals(target)
                || !world.getBlockState(target).isOf(magnet?Blocks.IRON_BLOCK:Blocks.GOLD_BLOCK)) return false;
        int gx=magnet?14:24;
        for (int y=1;y<=3;y++) for (int z=4;z<=7;z++) if (!owned(pos(gx,y,z),GATE)) {
            player.sendMessage(Text.literal("Решётка изменена; путь не открыт."),false); return true;
        }
        for (int y=1;y<=3;y++) for (int z=4;z<=7;z++) put(pos(gx,y,z),Blocks.AIR.getDefaultState());
        if (magnet) firstGate=true; else secondGate=true;
        world.playSound(null,target,SoundEvents.BLOCK_IRON_DOOR_OPEN,SoundCategory.BLOCKS,1,1);
        player.sendMessage(Text.literal("Препятствие убрано, плот продолжает путь."),true);
        return true;
    }
    public void close() {
        active=false;
        var entries=new ArrayList<>(placed.entrySet());
        entries.sort((a,b) -> Integer.compare(b.getKey().getY(),a.getKey().getY()));
        for (var e:entries) if (world.getBlockState(e.getKey()).equals(e.getValue())
                || e.getValue().isOf(Blocks.IRON_BARS) && world.getBlockState(e.getKey()).isOf(Blocks.IRON_BARS))
            world.setBlockState(e.getKey(),Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
        placed.clear();
        for (ChunkPos chunk:tickets) {
            simulation().synchro$remove(TICKET,chunk,31,origin.asLong());
            world.getChunkManager().removeTicket(TICKET,chunk,2,origin.asLong());
        }
        tickets.clear();
    }
}
