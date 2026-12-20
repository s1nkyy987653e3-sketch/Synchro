package net.synchro.mod.dungeon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.WeightedPressurePlateBlock;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.synchro.mod.carry.CarryService;
import net.synchro.mod.carry.ThrowTracking;
import net.synchro.mod.entity.DummyService;
import net.synchro.mod.entity.SynchroDummyEntity;
import net.synchro.mod.gadget.GrappleService;
import net.synchro.mod.gadget.MagnetService;
import net.synchro.mod.item.SynchroItems;
import net.synchro.mod.session.SessionManager;

/** Temporary, server-thread-confined runs. World edits never replace pre-existing blocks. */
public final class DungeonService {
    private static final Map<UUID, Run> RUNS = new HashMap<>();
    private static final String TAG = "synchro_return|";
    private DungeonService() {}
    private record ReturnPoint(ServerWorld world, Vec3d pos, float yaw, float pitch) {}
    public static final class Run {
        public final DungeonGenerator.Structure structure;
        public final SessionManager.Session session;
        private final Map<UUID, ReturnPoint> returns = new HashMap<>();
        public int checkpoint;
        Run(DungeonGenerator.Structure structure, SessionManager.Session session) { this.structure=structure; this.session=session; }
    }
    public static Run find(LivingEntity entity) { return RUNS.get(entity.getUuid()); }

    public static void start(ServerPlayerEntity player) {
        if (find(player)!=null) throw new IllegalStateException("Испытание уже начато.");
        boolean madeDummy=false;
        if (SessionManager.find(player.getUuid())==null) { DummyService.create(player); madeDummy=true; }
        SessionManager.Session session=SessionManager.find(player.getUuid());
        LivingEntity other=session.partner(player.getUuid());
        DungeonGenerator.Structure structure=null;
        Run run=null;
        try {
            if (!player.isAlive() || !other.isAlive() || player.getWorld()!=other.getWorld() || player.hasVehicle() || player.hasPassengers()
                    || other.hasVehicle() || other.hasPassengers() || find(other)!=null)
                throw new IllegalStateException("Оба участника должны быть живы, свободны и находиться в одном мире.");
            ServerWorld world=player.getServerWorld();
            if (world.getRegistryKey()!=World.OVERWORLD) throw new IllegalStateException("Начинайте испытание в обычном мире.");
            BlockPos spawn=world.getSpawnPos();
            int y=Math.min(120,world.getTopY()-DungeonGenerator.HEIGHT-4);
            // Each candidate is preflighted in its entirety, including a protective margin.
            for (int n=0;n<8 && structure==null;n++) {
                BlockPos origin=new BlockPos(spawn.getX()+2048+n*128,y,spawn.getZ()+2048);
                try { structure=DungeonGenerator.generate(world,origin); } catch (IllegalStateException blocked) { /* try another untouched volume */ }
            }
            if (structure==null) throw new IllegalStateException("Не найдено свободное место для храма; мир не изменён.");
            run=new Run(structure,session);
            saveReturn(run,player);
            if (other instanceof ServerPlayerEntity second) saveReturn(run,second);
            RUNS.put(player.getUuid(),run); RUNS.put(other.getUuid(),run);
            teleport(player,structure.point(2.5,1,4.5));
            teleport(other,structure.point(2.5,1,6.5));
            player.getInventory().offerOrDrop(new ItemStack(SynchroItems.MAGNET));
            if (other instanceof ServerPlayerEntity second) second.getInventory().offerOrDrop(new ItemStack(SynchroItems.GRAPPLE));
            else player.getInventory().offerOrDrop(new ItemStack(SynchroItems.GRAPPLE));
            player.sendMessage(Text.literal("Храм Двуликого: испытание началось."), false);
        } catch (RuntimeException ex) {
            RUNS.remove(player.getUuid()); RUNS.remove(other.getUuid());
            if (run!=null) {
                for (LivingEntity e : new LivingEntity[]{player,other}) if (e instanceof ServerPlayerEntity p) {
                    ReturnPoint r=run.returns.get(p.getUuid());
                    if (r!=null) {
                        p.teleport(r.world(),r.pos().x,r.pos().y,r.pos().z,r.yaw(),r.pitch());
                        p.setVelocity(Vec3d.ZERO); p.fallDistance=0;
                        for (String tag:new ArrayList<>(p.getCommandTags())) if (tag.startsWith(TAG)) p.removeCommandTag(tag);
                    }
                }
            }
            if (structure!=null) structure.cleanup();
            if (madeDummy) SessionManager.unlink(player.getUuid());
            throw ex;
        }
    }
    private static void saveReturn(Run run, ServerPlayerEntity p) {
        ReturnPoint r=new ReturnPoint(p.getServerWorld(),p.getPos(),p.getYaw(),p.getPitch());
        if (p.getCommandTags().stream().anyMatch(tag -> tag.startsWith(TAG)))
            throw new IllegalStateException("Не восстановлено прежнее положение игрока.");
        // Persistent player tag makes interrupted/restarted runs recoverable on the next login.
        if (!p.addCommandTag(TAG+r.world().getRegistryKey().getValue()+"|"+r.pos().x+"|"+r.pos().y+"|"+r.pos().z+"|"+r.yaw()+"|"+r.pitch()))
            throw new IllegalStateException("Не удалось сохранить исходные координаты игрока.");
        run.returns.put(p.getUuid(),r);
    }
    public static void recoverAfterRestart(ServerPlayerEntity p) {
        for (String tag : new ArrayList<>(p.getCommandTags())) {
            if (!tag.startsWith(TAG)) continue;
            try {
                String[] bits=tag.substring(TAG.length()).split("\\|");
                if (bits.length!=6) continue;
                ServerWorld w=p.getServer().getWorld(RegistryKey.of(RegistryKeys.WORLD, Identifier.of(bits[0])));
                if (w==null) continue;
                double x=Double.parseDouble(bits[1]), y=Double.parseDouble(bits[2]), z=Double.parseDouble(bits[3]);
                float yaw=Float.parseFloat(bits[4]), pitch=Float.parseFloat(bits[5]);
                if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || !Float.isFinite(yaw) || !Float.isFinite(pitch)) continue;
                p.teleport(w,x,y,z,yaw,pitch); p.setVelocity(Vec3d.ZERO); p.fallDistance=0;
                p.removeCommandTag(tag);
            } catch (IllegalArgumentException ignored) { /* Retain malformed data, never guess a location. */ }
        }
    }
    private static void teleport(LivingEntity entity, Vec3d pos) {
        if (entity instanceof ServerPlayerEntity p) {
            GrappleService.clear(p); MagnetService.clear(p.getUuid());
            p.teleport(p.getServerWorld(),pos.x,pos.y,pos.z,p.getYaw(),p.getPitch());
            p.setVelocity(Vec3d.ZERO); p.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(p));
        } else {
            entity.requestTeleport(pos.x,pos.y,pos.z); entity.setVelocity(Vec3d.ZERO);
            entity.velocityModified=true; ThrowTracking.request(entity);
        }
        entity.fallDistance=0; entity.extinguish();
    }
    public static void recover(Run run) {
        CarryService.releaseSession(run.session);
        var s=run.structure;
        double x=run.checkpoint==0?2.5:run.checkpoint==1?16.5:38.5;
        teleport(run.session.first(),s.point(x,1,run.checkpoint==1?2.5:4.5));
        teleport(run.session.second(),s.point(x,1,run.checkpoint==1?8.5:6.5));
        if (run.checkpoint==0) s.resetLever();
        if (run.checkpoint==1) s.resetPlate();
    }
    public static boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
        Run run=find(entity);
        if (run!=null && (source.isOf(DamageTypes.LAVA) || source.isOf(DamageTypes.IN_FIRE))) {
            recover(run); return false;
        }
        return true;
    }
    public static void tick(MinecraftServer server) {
        for (Run run : new java.util.HashSet<>(RUNS.values())) {
            if (run.structure.world.getServer()!=server) continue;
            LivingEntity first=run.session.first(), second=run.session.second();
            if (!first.isAlive() || !second.isAlive() || first.isRemoved() || second.isRemoved()
                    || first.getWorld()!=run.structure.world || second.getWorld()!=run.structure.world
                    || SessionManager.find(first.getUuid())!=run.session) { leave(run); continue; }
            if (first.getY()<run.structure.origin.getY()-3 || second.getY()<run.structure.origin.getY()-3
                    || first.isInLava() || second.isInLava()) { recover(run); continue; }
            var s=run.structure;
            var lever=s.world.getBlockState(s.lever());
            if (run.checkpoint==0 && lever.isOf(Blocks.LEVER) && lever.get(LeverBlock.POWERED) && s.openFirstDoor()) {
                run.checkpoint=1; run.session.first().sendMessage(Text.literal("Чекпоинт 1 активирован."),true);
            }
            var plate=s.world.getBlockState(s.plate());
            // Require a participant physically on the plate; remote magnet activation cannot skip the puzzle.
            if (run.checkpoint==1 && plate.isOf(Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE)
                    && plate.get(WeightedPressurePlateBlock.POWER)>0
                    && (first.getBoundingBox().intersects(new net.minecraft.util.math.Box(s.plate()).expand(.05))
                        || second.getBoundingBox().intersects(new net.minecraft.util.math.Box(s.plate()).expand(.05)))
                    && s.openBridge()) {
                run.checkpoint=2; run.session.first().sendMessage(Text.literal("Чекпоинт 2 активирован."),true);
            }
        }
    }
    public static void leave(ServerPlayerEntity player) {
        Run run=find(player);
        if (run==null) throw new IllegalStateException("Нет активного испытания.");
        leave(run);
    }
    private static void leave(Run run) {
        RUNS.remove(run.session.first().getUuid()); RUNS.remove(run.session.second().getUuid());
        CarryService.releaseSession(run.session);
        for (LivingEntity e : new LivingEntity[]{run.session.first(),run.session.second()}) {
            if (e instanceof ServerPlayerEntity p && p.isAlive() && !p.isRemoved()) {
                ReturnPoint r=run.returns.get(p.getUuid());
                if (r!=null) {
                    GrappleService.clear(p); MagnetService.clear(p.getUuid());
                    p.teleport(r.world(),r.pos().x,r.pos().y,r.pos().z,r.yaw(),r.pitch());
                    p.setVelocity(Vec3d.ZERO); p.fallDistance=0;
                    p.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(p));
                    for (String tag : new ArrayList<>(p.getCommandTags())) if (tag.startsWith(TAG)) p.removeCommandTag(tag);
                }
            }
        }
        SessionManager.unlink(run.session.first().getUuid());
        run.structure.cleanup();
    }
    public static boolean isProtectedLever(ServerPlayerEntity player, BlockPos pos) {
        Run run=find(player);
        return run!=null && run.structure.world==player.getWorld() && run.structure.lever().equals(pos);
    }
    public static void onDisconnect(ServerPlayerEntity p) { Run run=find(p); if (run!=null) leave(run); }
    public static void shutdown(MinecraftServer server) { for (Run run:new java.util.HashSet<>(RUNS.values())) if (run.structure.world.getServer()==server) leave(run); }
}
