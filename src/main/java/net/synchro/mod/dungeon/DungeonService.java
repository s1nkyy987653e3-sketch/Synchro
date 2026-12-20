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
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.util.math.ChunkPos;
import java.util.Comparator;
import java.util.Set;
import net.minecraft.text.Text;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.synchro.mod.soul.SoulLinkService;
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
    private static final org.slf4j.Logger LOGGER=org.slf4j.LoggerFactory.getLogger("synchro.dungeon");
    private static final Map<UUID, Run> RUNS = new HashMap<>();
    private static final ChunkTicketType<Long> SOURCE_TICKET = ChunkTicketType.create("synchro_dummy_transfer", Comparator.<Long>naturalOrder());
    private static final String TAG = "synchro_return|";
    private DungeonService() {}
    private record ReturnPoint(ServerWorld world, Vec3d pos, float yaw, float pitch) {}
    public static final class Run {
        public final DungeonGenerator.Structure structure;
        public SessionManager.Session session;
        public final ServerPlayerEntity initiator;
        private final LivingEntity originalPartner;
        private final Map<UUID, ReturnPoint> returns = new HashMap<>();
        private boolean pendingDummy;
        private boolean deferredEntry;
        private boolean entryCommitted;
        private int pendingTicks;
        private WarpTarget pendingWarp;
        private boolean pendingActiveWarp;
        public net.synchro.mod.dungeon.trial.TrapArena trapArena;
        public net.synchro.mod.dungeon.trial.RaftTrial raftTrial;
        private ChunkPos sourceTicket;
        private Vec3d oldDummyPosition;
        public DungeonStage checkpoint=DungeonStage.ROOM_ONE;
        public net.synchro.mod.boss.BossEncounter boss;
        Run(DungeonGenerator.Structure structure, ServerPlayerEntity initiator, SessionManager.Session session, LivingEntity partner) {
            this.structure=structure; this.initiator=initiator; this.session=session; this.originalPartner=partner;
        }
    }
    public static Run find(LivingEntity entity) { return RUNS.get(entity.getUuid()); }

    public static void start(ServerPlayerEntity player) { start(player,false); }
    private static void start(ServerPlayerEntity player, boolean deferredEntry) {
        if (find(player)!=null) throw new IllegalStateException("Испытание уже начато.");
        SessionManager.Session session=SessionManager.find(player.getUuid());
        LivingEntity other=session==null ? null : session.partner(player.getUuid());
        DungeonGenerator.Structure structure=null;
        Run run=null;
        try {
            if (!player.isAlive() || player.hasVehicle() || player.hasPassengers()
                    || other!=null && (!other.isAlive() || player.getWorld()!=other.getWorld() || other.hasVehicle() || other.hasPassengers() || find(other)!=null))
                throw new IllegalStateException("Оба участника должны быть живы, свободны и находиться в одном мире.");
            ServerWorld world=player.getServerWorld();
            if (world.getRegistryKey()!=World.OVERWORLD) throw new IllegalStateException("Начинайте испытание в обычном мире.");
            BlockPos spawn=world.getSpawnPos();
            int legacyY=Math.min(120,world.getTopY()-DungeonGenerator.HEIGHT-4);
            int upperY=world.getTopY()-DungeonGenerator.HEIGHT-4;
            // Try the historical altitude first, then a high, bounded fallback at
            // each of the same eight sites. Every volume receives the same preflight.
            for (int n=0;n<8 && structure==null;n++) {
                for (int y : legacyY==upperY ? new int[]{legacyY} : new int[]{legacyY,upperY}) {
                    BlockPos origin=new BlockPos(spawn.getX()+2048+n*128,y,spawn.getZ()+2048);
                    try {
                        structure=DungeonGenerator.generate(world,origin);
                        LOGGER.info("Dungeon candidate {} dimension {} reserved and built",origin,world.getRegistryKey().getValue());
                        break;
                    } catch (DungeonGenerator.CandidateRejected rejected) {
                        LOGGER.warn("Dungeon candidate {} dimension {} rejected: {}",origin,world.getRegistryKey().getValue(),rejected.getMessage());
                    } catch (RuntimeException failure) {
                        LOGGER.error("Dungeon candidate {} dimension {} failed during loading or construction",origin,world.getRegistryKey().getValue(),failure);
                        throw new IllegalStateException("Ошибка подготовки храма у "+origin+": "+failure.getMessage()+". Подробности в журнале сервера.",failure);
                    }
                }
            }
            if (structure==null) throw new IllegalStateException("Не найдено свободное место для храма среди проверенных площадок; существующие блоки не изменены.");
            run=new Run(structure,player,session,other);
            run.deferredEntry=deferredEntry;
            saveReturn(run,player);
            if (other instanceof ServerPlayerEntity second) saveReturn(run,second);
            if (other instanceof SynchroDummyEntity dummy) {
                run.sourceTicket=new ChunkPos(dummy.getBlockPos());
                world.getChunkManager().addTicket(SOURCE_TICKET,run.sourceTicket,2,structure.origin.asLong());
            }
            RUNS.put(player.getUuid(),run);
            if (other!=null) RUNS.put(other.getUuid(),run);
            if (deferredEntry) {
                run.pendingDummy=true;
                player.sendMessage(Text.literal("Подготовка храма; участники остаются на месте до готовности."),false);
                return;
            }
            teleport(player,structure.point(2.5,1,4.5));
            world.getChunkManager().updatePosition(player);
            if (other instanceof ServerPlayerEntity second) {
                teleport(second,structure.point(2.5,1,6.5));
                giveItems(run,second);
            } else {
                run.pendingDummy=true;
                player.sendMessage(Text.literal("Подготовка стартового чанка и манекена…"),false);
            }
        } catch (RuntimeException ex) {
            if (run!=null) abortStart(run); else if (structure!=null) structure.cleanup();
            throw ex;
        }
    }
    private static void giveItems(Run run, LivingEntity other) {
        run.initiator.getInventory().offerOrDrop(new ItemStack(SynchroItems.MAGNET));
        if (other instanceof ServerPlayerEntity p) p.getInventory().offerOrDrop(new ItemStack(SynchroItems.GRAPPLE));
        else run.initiator.getInventory().offerOrDrop(new ItemStack(SynchroItems.GRAPPLE));
        run.initiator.sendMessage(Text.literal("Храм Двуликого: испытание началось."),false);
    }
    private static void releaseSource(Run run) {
        if (run.sourceTicket!=null) {
            run.structure.world.getChunkManager().removeTicket(SOURCE_TICKET,run.sourceTicket,2,run.structure.origin.asLong());
            run.sourceTicket=null;
        }
    }
    private static void finishDummyStart(Run run) {
        if (run.deferredEntry) { finishDeferredStart(run); return; }
        ServerWorld world=run.structure.world;
        ServerPlayerEntity player=run.initiator;
        Vec3d dest=run.structure.point(2.5,1.5,6.5);
        if (!player.isAlive() || player.isRemoved() || player.getWorld()!=world) { abortStart(run); return; }
        if (++run.pendingTicks>200) { player.sendMessage(Text.literal("Не удалось подготовить чанк храма."),false); abortStart(run); return; }
        if (!world.shouldTickEntity(BlockPos.ofFloored(dest))) return;
        try {
            SynchroDummyEntity dummy;
            if (run.originalPartner instanceof SynchroDummyEntity existing) {
                if (SessionManager.find(player.getUuid())!=run.session || existing.isRemoved() || !existing.isAlive()
                        || world.getEntity(existing.getUuid())!=existing) throw new IllegalStateException("Связанный манекен недоступен.");
                run.oldDummyPosition=existing.getPos();
                if (!existing.teleport(world,dest.x,dest.y,dest.z,Set.of(),existing.getYaw(),existing.getPitch()))
                    throw new IllegalStateException("Мир отклонил перенос манекена.");
                existing.setVelocity(Vec3d.ZERO); existing.velocityModified=true; existing.fallDistance=0;
                // Spawn packets read the tracker's baseline, not just the entity position.
                // Reset it before watchers are added, otherwise clients spawn at the old location.
                if (!net.synchro.mod.tracking.TrackerSync.synchronizeNow(world,existing))
                    throw new IllegalStateException("Трекер манекена ещё не готов.");
                // Refresh watcher membership after a long same-world jump, not just coordinates.
                world.getChunkManager().updatePosition(player);
                dummy=existing;
            } else {
                dummy=DummyService.createAt(player,dest);
                run.session=SessionManager.find(player.getUuid());
                RUNS.put(dummy.getUuid(),run);
            }
            if (world.getEntity(dummy.getUuid())!=dummy || dummy.isRemoved() || !dummy.isAlive()
                    || dummy.squaredDistanceTo(dest)>0.01 || SessionManager.find(player.getUuid())!=run.session)
                throw new IllegalStateException("Манекен не появился в храме.");
            run.pendingDummy=false;
            releaseSource(run);
            giveItems(run,dummy);
            if (run.pendingWarp!=null) {
                WarpTarget destination=run.pendingWarp;
                run.pendingWarp=null;
                try {
                    warpReady(run,destination);
                    player.sendMessage(Text.literal("Участники перемещены к испытанию."),false);
                } catch (IllegalStateException | IllegalArgumentException warpFailure) {
                    // The dungeon is ready; a blocked warp must not destroy a valid session.
                    player.sendMessage(Text.literal("Переход не выполнен: "+warpFailure.getMessage()),false);
                }
            }
        } catch (RuntimeException ex) {
            player.sendMessage(Text.literal("Не удалось перенести манекен: "+ex.getMessage()),false);
            abortStart(run);
        }
    }
    /** A warp-created run stays at the source until the complete selected room is ticking. */
    private static void finishDeferredStart(Run run) {
        ServerWorld world=run.structure.world;
        ServerPlayerEntity player=run.initiator;
        WarpTarget target=run.pendingWarp!=null?run.pendingWarp:WarpTarget.ROOM_ONE;
        if (!player.isAlive() || player.isRemoved() || player.getWorld()!=world) {
            player.sendMessage(Text.literal("Подготовка отменена: игрок недоступен или сменил измерение."),false);
            abortStart(run); return;
        }
        if (++run.pendingTicks>400) {
            LOGGER.error("Deferred warp target {} at {} timed out after {} ticks; first unready chunk {}",target,run.structure.origin,run.pendingTicks,firstUnreadyChunk(run.structure,target));
            player.sendMessage(Text.literal("Не удалось подготовить выбранную комнату за 20 секунд; переход отменён, участники остались на месте."),false);
            abortStart(run); return;
        }
        try {
            if (target==WarpTarget.ROOM_THREE) ensureTrapArena(run);
            if (target==WarpTarget.ROOM_FOUR) ensureRaftTrial(run);
        } catch (RuntimeException failure) {
            LOGGER.error("Cannot prepare destination {} at {}",target,run.structure.origin,failure);
            player.sendMessage(Text.literal("Переход отменён: "+failure.getMessage()),false);
            abortStart(run); return;
        }
        if (!roomReady(run.structure,target)) return;
        try {
            LivingEntity partner=run.originalPartner;
            Vec3d second=target.second(run.structure);
            if (partner==null) {
                partner=DummyService.createAt(player,second);
                run.session=SessionManager.find(player.getUuid());
                RUNS.put(partner.getUuid(),run);
            } else if (run.session==null || SessionManager.find(player.getUuid())!=run.session
                    || !partner.isAlive() || partner.isRemoved() || partner.getWorld()!=world
                    || world.getEntity(partner.getUuid())!=partner) {
                throw new IllegalStateException("Связанный участник недоступен.");
            }
            if (target==WarpTarget.ROOM_FOUR) run.raftTrial.reset();
            WarpSetup setup=prepareWarp(run,target);
            // Finish block and boss preparation before sending either player a teleport.
            run.structure.applyWarp(setup.plan());
            if (target==WarpTarget.ROOM_THREE) run.trapArena.start();
            run.checkpoint=target.checkpoint();
            if (target==WarpTarget.BOSS) {
                run.boss=net.synchro.mod.boss.BossEncounter.start(run);
                if (run.boss==null) throw new IllegalStateException("Не удалось создать босса.");
            }
            run.entryCommitted=true;
            teleport(player,setup.first());
            if (partner instanceof SynchroDummyEntity existing && existing==run.originalPartner) {
                run.oldDummyPosition=existing.getPos();
                Vec3d p=setup.second();
                if (!existing.teleport(world,p.x,p.y,p.z,Set.of(),existing.getYaw(),existing.getPitch()))
                    throw new IllegalStateException("Мир отклонил перенос манекена.");
                existing.setVelocity(Vec3d.ZERO); existing.velocityModified=true; existing.fallDistance=0;
                if (!net.synchro.mod.tracking.TrackerSync.synchronizeNow(world,existing))
                    throw new IllegalStateException("Трекер манекена ещё не готов.");
            } else teleport(partner,setup.second());
            world.getChunkManager().updatePosition(player);
            if (partner instanceof ServerPlayerEntity secondPlayer) world.getChunkManager().updatePosition(secondPlayer);
            run.pendingDummy=false; run.pendingWarp=null;
            releaseSource(run);
            giveItems(run,partner);
            player.sendMessage(Text.literal("Участники перемещены к испытанию."),false);
        } catch (RuntimeException failure) {
            LOGGER.error("Deferred warp target {} at {} failed; rolling back run",target,run.structure.origin,failure);
            player.sendMessage(Text.literal("Переход отменён: "+failure.getMessage()),false);
            abortStart(run);
        }
    }
    private static boolean roomReady(DungeonGenerator.Structure s,WarpTarget target) { return firstUnreadyChunk(s,target)==null; }
    private static ChunkPos firstUnreadyChunk(DungeonGenerator.Structure s,WarpTarget target) {
        int minX=target.minX(), maxX=target.maxX(), minZ=target.minZ(), maxZ=target.maxZ();
        for (int x=(s.origin.getX()+minX)>>4; x<=(s.origin.getX()+maxX)>>4; x++)
            for (int z=(s.origin.getZ()+minZ)>>4; z<=(s.origin.getZ()+maxZ)>>4; z++) {
                ChunkPos chunk=new ChunkPos(x,z);
                if (!s.world.getChunkManager().isTickingFutureReady(chunk.toLong())
                        || !s.world.shouldTickEntity(new BlockPos(chunk.getStartX(),s.origin.getY(),chunk.getStartZ()))) {
                    return chunk;
                }
            }
        return null;
    }
    private static void abortStart(Run run) {
        RUNS.values().removeIf(value -> value==run);
        if (run.boss!=null) { run.boss.close(); run.boss=null; }
        if (run.trapArena!=null) { run.trapArena.close(); run.trapArena=null; }
        if (run.raftTrial!=null) { run.raftTrial.close(); run.raftTrial=null; }
        if (run.oldDummyPosition!=null && run.originalPartner instanceof SynchroDummyEntity dummy
                && !dummy.isRemoved() && dummy.isAlive() && dummy.getWorld()==run.structure.world) {
            Vec3d p=run.oldDummyPosition;
            if (dummy.teleport(run.structure.world,p.x,p.y,p.z,Set.of(),dummy.getYaw(),dummy.getPitch())) {
                dummy.setVelocity(Vec3d.ZERO); dummy.velocityModified=true; dummy.fallDistance=0;
                if (!net.synchro.mod.tracking.TrackerSync.synchronizeNow(run.structure.world,dummy))
                    ThrowTracking.request(dummy);
            }
        }
        releaseSource(run);
        for (var entry:run.returns.entrySet()) {
            ServerPlayerEntity p=run.structure.world.getServer().getPlayerManager().getPlayer(entry.getKey());
            // Mock players used by GameTest may not be in the player manager.
            if (p==null && run.initiator.getUuid().equals(entry.getKey())) p=run.initiator;
            if (p==null && run.originalPartner instanceof ServerPlayerEntity second && second.getUuid().equals(entry.getKey())) p=second;
            if (p!=null && p.isAlive() && !p.isRemoved()) {
                ReturnPoint r=entry.getValue();
                if (!run.deferredEntry || run.entryCommitted) {
                    p.teleport(r.world(),r.pos().x,r.pos().y,r.pos().z,r.yaw(),r.pitch());
                    r.world().getChunkManager().updatePosition(p);
                    p.setVelocity(Vec3d.ZERO); p.fallDistance=0;
                }
                for (String tag:new ArrayList<>(p.getCommandTags())) if (tag.startsWith(TAG)) p.removeCommandTag(tag);
            }
        }
        // Existing links are preserved on failed starts. A newly created dummy is removed.
        if (run.originalPartner==null && run.session!=null) SessionManager.unlink(run.initiator.getUuid());
        run.structure.cleanup();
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
        if (run.checkpoint==DungeonStage.ROOM_FOUR && run.raftTrial!=null) {
            try { run.raftTrial.reset(); }
            catch (RuntimeException failure) {
                LOGGER.error("Cannot reset raft safely",failure);
                run.initiator.sendMessage(Text.literal("Не удалось безопасно сбросить плот; участники возвращены."),false);
                leave(run); return;
            }
        }
        teleport(run.session.first(),run.checkpoint.recoveryFirst(s));
        teleport(run.session.second(),run.checkpoint.recoverySecond(s));
        if (run.checkpoint==DungeonStage.BOSS && run.boss!=null) run.boss.reset();
        if (run.checkpoint==DungeonStage.ROOM_THREE && run.trapArena!=null) run.trapArena.start();
        if (run.checkpoint==DungeonStage.ROOM_ONE) s.resetLever();
        if (run.checkpoint==DungeonStage.ROOM_TWO) s.resetPlate();
    }
    /** Fabric invokes this before vanilla death/totem handling. */
    public static boolean allowDeath(LivingEntity entity, DamageSource source, float amount) {
        Run run=find(entity);
        if (run==null || run.pendingDummy || run.session==null
                || entity.isRemoved() || entity.getWorld()!=run.structure.world
                || SessionManager.find(entity.getUuid())!=run.session) return true;
        LivingEntity partner=run.session.partner(entity.getUuid());
        if (!partner.isAlive() || partner.isRemoved() || partner.getWorld()!=run.structure.world) return true;
        SoulLinkService.restoreFull(run.session);
        recover(run);
        run.structure.world.playSound(null, run.session.first().getBlockPos(),
                SoundEvents.ENTITY_VILLAGER_NO, SoundCategory.PLAYERS, 1.0f, 0.7f);
        return false;
    }
    public static boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
        Run run=find(entity);
        if (run!=null && !run.pendingDummy && (source.isOf(DamageTypes.LAVA) || source.isOf(DamageTypes.IN_FIRE))) {
            recover(run); return false;
        }
        return true;
    }
    public static void tick(MinecraftServer server) {
        for (Run run : new java.util.HashSet<>(RUNS.values())) {
            if (run.structure.world.getServer()!=server) continue;
            if (run.pendingDummy) { finishDummyStart(run); continue; }
            if (run.pendingActiveWarp) { finishActiveWarp(run); continue; }
            LivingEntity first=run.session.first(), second=run.session.second();
            if (!first.isAlive() || !second.isAlive() || first.isRemoved() || second.isRemoved()
                    || first.getWorld()!=run.structure.world || second.getWorld()!=run.structure.world
                    || SessionManager.find(first.getUuid())!=run.session) { leave(run); continue; }
            if (first.getY()<run.structure.origin.getY()-3 || second.getY()<run.structure.origin.getY()-3
                    || first.isInLava() || second.isInLava()) { recover(run); continue; }
            var s=run.structure;
            var lever=s.world.getBlockState(s.lever());
            if (run.checkpoint==DungeonStage.ROOM_ONE && lever.isOf(Blocks.LEVER) && lever.get(LeverBlock.POWERED) && s.openFirstDoor()) {
                run.checkpoint=DungeonStage.ROOM_TWO; run.session.first().sendMessage(Text.literal("Чекпоинт 1 активирован."),true);
            }
            if (run.checkpoint==DungeonStage.ROOM_TWO_COMPLETE) {
                s.openArenaDoor();
                if (insideArena(first,s) && insideArena(second,s) && s.closeArenaDoor()) {
                    run.boss=net.synchro.mod.boss.BossEncounter.start(run);
                    if (run.boss==null) s.openArenaDoor();
                    else { run.checkpoint=DungeonStage.BOSS; run.session.first().sendMessage(Text.literal("Чекпоинт 3: Двуликий!"),true); }
                }
            }
            if (run.boss!=null) run.boss.tick();
            if (run.checkpoint==DungeonStage.ROOM_FOUR && run.raftTrial!=null) {
                try { run.raftTrial.tick(); }
                catch (RuntimeException failure) {
                    LOGGER.error("Raft trial failed",failure);
                    run.initiator.sendMessage(Text.literal("Плот остановлен: "+failure.getMessage()+". Участники возвращены."),false);
                    leave(run); continue;
                }
            }
            if (run.checkpoint==DungeonStage.ROOM_THREE && run.trapArena!=null) {
                try {
                    run.trapArena.tick();
                    if (run.trapArena.atExit(run.initiator)) {
                        run.trapArena.stop(); run.checkpoint=DungeonStage.ROOM_TWO_COMPLETE;
                        CarryService.releaseSession(run.session);
                        teleport(first,run.checkpoint.recoveryFirst(s)); teleport(second,run.checkpoint.recoverySecond(s));
                        run.initiator.sendMessage(Text.literal("Арена ловушек пройдена. Возвращение к переходу перед боссом."),false);
                    }
                } catch (RuntimeException failure) {
                    LOGGER.error("Trap arena failed",failure); abortEncounter(run); continue;
                }
            }
            var plate=s.world.getBlockState(s.plate());
            // Require a participant physically on the plate; remote magnet activation cannot skip the puzzle.
            if (run.checkpoint==DungeonStage.ROOM_TWO && plate.isOf(Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE)
                    && plate.get(WeightedPressurePlateBlock.POWER)>0
                    && (first.getBoundingBox().intersects(new net.minecraft.util.math.Box(s.plate()).expand(.05))
                        || second.getBoundingBox().intersects(new net.minecraft.util.math.Box(s.plate()).expand(.05)))
                    && s.openBridge()) {
                run.checkpoint=DungeonStage.ROOM_TWO_COMPLETE; run.session.first().sendMessage(Text.literal("Чекпоинт 2 активирован."),true);
            }
        }
    }
    private static boolean insideArena(LivingEntity entity,DungeonGenerator.Structure s) {
        var box=entity.getBoundingBox();
        return box.minX>s.origin.getX()+43 && box.maxX<s.origin.getX()+59
                && box.minZ>s.origin.getZ()+1 && box.maxZ<s.origin.getZ()+16
                && box.minY>=s.origin.getY()+.8 && box.maxY<s.origin.getY()+11;
    }
    public static boolean hitBoss(net.synchro.mod.entity.TwoFacedBossEntity boss, net.minecraft.entity.Entity attacker) {
        var fight=net.synchro.mod.boss.BossEncounter.forBoss(boss);
        return fight!=null && fight.strike(attacker);
    }
    public static void finish(Run run) { if (run.boss!=null && run.boss.won()) leave(run,true); }
    public static void abortEncounter(Run run) {
        run.initiator.sendMessage(Text.literal("Бой прерван: босс недоступен. Участники возвращены."),false);
        leave(run);
    }
    /** Operator-only command entrypoint; both participants move as one session. */
    public static boolean warp(ServerPlayerEntity player, WarpTarget target) {
        if (target==null) throw new IllegalArgumentException("Неизвестная комната.");
        Run run=find(player);
        if (run==null) { start(player,true); run=find(player); }
        if (run==null) throw new IllegalStateException("Не удалось создать испытание.");
        if (run.pendingDummy || run.pendingActiveWarp) {
            // One run, one pending destination. Repeated requests replace the destination.
            run.pendingWarp=target;
            if (run.pendingActiveWarp) run.pendingTicks=0;
            return false;
        }
        if (run.session==null) throw new IllegalStateException("Связь участников не готова.");
        if (target==WarpTarget.ROOM_THREE || target==WarpTarget.ROOM_FOUR) {
            if (target==WarpTarget.ROOM_THREE) ensureTrapArena(run); else ensureRaftTrial(run);
            run.pendingActiveWarp=true; run.pendingWarp=target; run.pendingTicks=0;
            return false;
        }
        warpReady(run,target);
        return true;
    }
    private static void ensureTrapArena(Run run) {
        if (run.trapArena==null) run.trapArena=net.synchro.mod.dungeon.trial.TrapArena.create(run);
    }
    private static void ensureRaftTrial(Run run) {
        if (run.raftTrial==null) run.raftTrial=net.synchro.mod.dungeon.trial.RaftTrial.create(run);
    }
    private static void finishActiveWarp(Run run) {
        WarpTarget target=run.pendingWarp;
        if (target==null) { run.pendingActiveWarp=false; return; }
        if (!run.initiator.isAlive() || run.initiator.isRemoved() || run.initiator.getWorld()!=run.structure.world
                || run.session==null || SessionManager.find(run.initiator.getUuid())!=run.session) {
            run.pendingActiveWarp=false; run.pendingWarp=null; leave(run); return;
        }
        try {
            if (target==WarpTarget.ROOM_THREE) ensureTrapArena(run);
            if (target==WarpTarget.ROOM_FOUR) ensureRaftTrial(run);
            if (!roomReady(run.structure,target)) {
                if (++run.pendingTicks<=400) return;
                throw new IllegalStateException("Чанк комнаты не подготовлен: "+firstUnreadyChunk(run.structure,target));
            }
            warpReady(run,target);
            run.initiator.sendMessage(Text.literal("Участники перемещены к испытанию."),false);
        } catch (RuntimeException failure) {
            LOGGER.error("Active warp {} failed",target,failure);
            run.initiator.sendMessage(Text.literal("Переход отменён: "+failure.getMessage()),false);
        }
        run.pendingActiveWarp=false; run.pendingWarp=null;
    }
    public static boolean activateTrap(ServerPlayerEntity player,boolean magnet) {
        Run run=find(player);
        return run!=null && !run.pendingDummy && !run.pendingActiveWarp
                && run.checkpoint==DungeonStage.ROOM_THREE && run.trapArena!=null && run.trapArena.activate(player,magnet);
    }
    public static boolean activateRaftSwitch(ServerPlayerEntity player,boolean magnet) {
        Run run=find(player);
        return run!=null && !run.pendingDummy && !run.pendingActiveWarp
                && run.checkpoint==DungeonStage.ROOM_FOUR && run.raftTrial!=null && run.raftTrial.activate(player,magnet);
    }
    private record WarpSetup(Vec3d first, Vec3d second, DungeonGenerator.Structure.WarpPlan plan) { }
    private static WarpSetup prepareWarp(Run run, WarpTarget target) {
        LivingEntity a=run.session.first(), b=run.session.second(); var s=run.structure;
        if (!a.isAlive() || !b.isAlive() || a.isRemoved() || b.isRemoved() || a.getWorld()!=s.world || b.getWorld()!=s.world
                || SessionManager.find(a.getUuid())!=run.session) throw new IllegalStateException("Участники недоступны.");
        for (LivingEntity e:new LivingEntity[]{a,b}) {
            LivingEntity partner=e==a?b:a;
            if (e.hasVehicle() && e.getVehicle()!=partner || e.getPassengerList().stream().anyMatch(passenger -> passenger!=partner))
                throw new IllegalStateException("Сначала освободите участников от стороннего транспорта и пассажиров.");
        }
        java.util.Set<net.minecraft.entity.Entity> ignored=new java.util.HashSet<>();
        ignored.add(a); ignored.add(b);
        if (run.boss!=null) {
            ignored.add(run.boss.boss); ignored.add(run.boss.visuals().shield()); ignored.add(run.boss.visuals().core());
        }
        Vec3d first=target.first(s), second=target.second(s);
        BlockPos floorA=BlockPos.ofFloored(first).down(), floorB=BlockPos.ofFloored(second).down();
        if (!s.world.getBlockState(floorA).isSolidBlock(s.world,floorA) || !s.world.getBlockState(floorB).isSolidBlock(s.world,floorB)
                || !safeWarpBox(s,a,a.getBoundingBox().offset(first.subtract(a.getPos())),ignored)
                || !safeWarpBox(s,b,b.getBoundingBox().offset(second.subtract(b.getPos())),ignored))
            throw new IllegalStateException("Точка назначения занята; мир не изменён.");
        if (target==WarpTarget.BOSS) {
            var center=s.point(51.5,1,8.5);
            var box=new net.minecraft.util.math.Box(center.x-.7,center.y,center.z-.7,center.x+.7,center.y+2.7,center.z+.7);
            if (!safeWarpBox(s,a,box,ignored)) throw new IllegalStateException("Место босса занято; мир не изменён.");
        }
        var plan=s.planWarp(target,ignored);
        if (plan==null) throw new IllegalStateException("Механизм изменён или занят; мир не изменён.");
        return new WarpSetup(first,second,plan);
    }
    private static void warpReady(Run run, WarpTarget target) {
        if (target==WarpTarget.ROOM_FOUR) { ensureRaftTrial(run); run.raftTrial.reset(); }
        WarpSetup setup=prepareWarp(run,target);
        LivingEntity a=run.session.first(), b=run.session.second(); var s=run.structure;
        if (target==WarpTarget.ROOM_THREE) { ensureTrapArena(run); run.trapArena.start(); }
        else if (run.trapArena!=null) run.trapArena.stop();
        if (target!=WarpTarget.ROOM_FOUR && run.raftTrial!=null) run.raftTrial.stop();
        CarryService.releaseSession(run.session);
        teleport(a,setup.first()); teleport(b,setup.second());
        if (run.boss!=null) { run.boss.close(); run.boss=null; }
        s.applyWarp(setup.plan());
        run.checkpoint=target.checkpoint();
        if (target==WarpTarget.BOSS) {
            run.boss=net.synchro.mod.boss.BossEncounter.start(run);
            if (run.boss==null) {
                run.checkpoint=DungeonStage.ROOM_TWO_COMPLETE; s.openArenaDoor();
                throw new IllegalStateException("Босс не появился; участники на арене, проход открыт.");
            }
        }
    }
    private static boolean safeWarpBox(DungeonGenerator.Structure s,LivingEntity entity,net.minecraft.util.math.Box box,
                                       java.util.Set<net.minecraft.entity.Entity> ignored) {
        return !s.world.getBlockCollisions(entity,box.contract(1.0e-7)).iterator().hasNext()
                && s.world.getOtherEntities(null,box.contract(1.0e-7),e -> !ignored.contains(e)).isEmpty();
    }
    public static void leave(ServerPlayerEntity player) {
        Run run=find(player);
        if (run==null) throw new IllegalStateException("Нет активного испытания.");
        leave(run);
    }
    private static void leave(Run run) { leave(run,false); }
    private static void leave(Run run, boolean reward) {
        if (run.pendingDummy) {
            SessionManager.Session original=run.session;
            abortStart(run);
            if (!run.deferredEntry && original!=null && SessionManager.find(run.initiator.getUuid())==original)
                SessionManager.unlink(run.initiator.getUuid());
            return;
        }
        RUNS.remove(run.session.first().getUuid()); RUNS.remove(run.session.second().getUuid());
        if (run.boss!=null) run.boss.close();
        if (run.trapArena!=null) { run.trapArena.close(); run.trapArena=null; }
        if (run.raftTrial!=null) { run.raftTrial.close(); run.raftTrial=null; }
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
                    if (reward) {
                        p.getInventory().offerOrDrop(new ItemStack(net.minecraft.item.Items.DIAMOND,3));
                        p.getInventory().offerOrDrop(new ItemStack(net.minecraft.item.Items.NETHERITE_INGOT));
                        p.getInventory().offerOrDrop(new ItemStack(net.minecraft.item.Items.TOTEM_OF_UNDYING));
                    }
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
