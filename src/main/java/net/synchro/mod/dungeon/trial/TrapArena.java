package net.synchro.mod.dungeon.trial;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.mob.ZombieEntity;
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
import net.synchro.mod.dungeon.DungeonService;
import net.synchro.mod.gadget.GadgetRaycast;
import net.synchro.mod.gadget.GrappleService;
import net.synchro.mod.gadget.MagnetService;
import net.synchro.mod.mixin.ChunkTicketManagerAccessor;
import net.synchro.mod.mixin.ServerChunkManagerAccessor;
import net.synchro.mod.mixin.SimulationDistanceAccessor;

/** Separately owned operator-test arena; all world and entity changes belong to one run. */
public final class TrapArena {
    private static final ChunkTicketType<Long> TICKET=ChunkTicketType.create("synchro_trap_arena",Comparator.<Long>naturalOrder());
    private final DungeonService.Run run;
    private final ServerWorld world;
    private final BlockPos origin;
    private final Map<BlockPos,BlockState> placed=new LinkedHashMap<>();
    private final List<ChunkPos> tickets=new ArrayList<>();
    private final List<ZombieEntity> enemies=new ArrayList<>();
    private int wave;
    private boolean active, complete;
    private long lastTrap=Long.MIN_VALUE;

    private TrapArena(DungeonService.Run run) {
        this.run=run; world=run.structure.world; origin=run.structure.origin.add(0,0,24);
    }
    public BlockPos pos(int x,int y,int z) { return origin.add(x,y,z); }
    public Vec3d point(double x,double y,double z) { return Vec3d.of(origin).add(x,y,z); }
    public int wave() { return wave; }
    public boolean complete() { return complete; }
    public List<ZombieEntity> enemies() { return List.copyOf(enemies); }
    private SimulationDistanceAccessor simulation() {
        var manager=(ServerChunkManagerAccessor)world.getChunkManager();
        return (SimulationDistanceAccessor)((ChunkTicketManagerAccessor)manager.synchro$getTicketManager()).synchro$getSimulationTracker();
    }
    private void put(int x,int y,int z,BlockState state) {
        BlockPos p=pos(x,y,z); world.setBlockState(p,state,Block.NOTIFY_LISTENERS); placed.put(p,state);
    }
    public static TrapArena create(DungeonService.Run run) {
        TrapArena arena=new TrapArena(run);
        if (arena.origin.getY()-2<arena.world.getBottomY() || arena.origin.getY()+10>=arena.world.getTopY()
                || !arena.world.getWorldBorder().contains(arena.pos(-1,0,-1))
                || !arena.world.getWorldBorder().contains(arena.pos(17,0,17)))
            throw new IllegalStateException("Арена ловушек выходит за границы мира.");
        for (int x=arena.pos(-1,0,0).getX()>>4;x<=arena.pos(17,0,0).getX()>>4;x++)
            for (int z=arena.pos(0,0,-1).getZ()>>4;z<=arena.pos(0,0,17).getZ()>>4;z++) arena.world.getChunk(x,z);
        Box volume=new Box(Vec3d.of(arena.pos(-1,-2,-1)),Vec3d.of(arena.pos(18,10,18)));
        if (!arena.world.getOtherEntities(null,volume).isEmpty()) throw new IllegalStateException("Арена ловушек занята существами.");
        for (int x=-1;x<=17;x++) for (int z=-1;z<=17;z++) for (int y=-2;y<=9;y++) {
            BlockPos p=arena.pos(x,y,z);
            if (!arena.world.getBlockState(p).isAir() || !arena.world.getFluidState(p).isEmpty() || arena.world.getBlockEntity(p)!=null)
                throw new IllegalStateException("Арена ловушек занята: "+p);
        }
        if (!arena.world.getOtherEntities(null,volume).isEmpty()) throw new IllegalStateException("Арена ловушек занята существами.");
        try {
            for (int x=0;x<=16;x++) for (int z=0;z<=16;z++) {
                arena.put(x,0,z,Blocks.STONE_BRICKS.getDefaultState());
                arena.put(x,9,z,Blocks.POLISHED_DEEPSLATE.getDefaultState());
                if (x==0 || x==16 || z==0 || z==16)
                    for (int y=1;y<9;y++) arena.put(x,y,z,Blocks.POLISHED_DEEPSLATE.getDefaultState());
            }
            for (int x:new int[]{2,14}) for (int z:new int[]{2,14}) arena.put(x,9,z,Blocks.GLOWSTONE.getDefaultState());
            // Two fixed, visibly different trap targets; neither can damage world blocks.
            arena.put(8,0,14,Blocks.GLOWSTONE.getDefaultState());
            arena.put(8,1,8,Blocks.IRON_BLOCK.getDefaultState());
            arena.put(8,8,8,Blocks.GOLD_BLOCK.getDefaultState());
            for (int x=arena.origin.getX()>>4;x<=arena.pos(16,0,0).getX()>>4;x++)
                for (int z=arena.origin.getZ()>>4;z<=arena.pos(0,0,16).getZ()>>4;z++) {
                    ChunkPos chunk=new ChunkPos(x,z); arena.tickets.add(chunk);
                    arena.world.getChunkManager().addTicket(TICKET,chunk,2,arena.origin.asLong());
                    arena.simulation().synchro$add(TICKET,chunk,31,arena.origin.asLong());
                }
            return arena;
        } catch (RuntimeException failure) {
            try { arena.close(); } catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }
    public void start() {
        clearEnemies(); wave=0; complete=false; active=true; lastTrap=Long.MIN_VALUE;
        nextWave();
    }
    private void nextWave() {
        wave++;
        if (wave>2) {
            active=false; complete=true;
            run.initiator.sendMessage(Text.literal("Арена очищена! Встаньте на светлую площадку у дальней стены."),false);
            return;
        }
        try {
            for (int i=0;i<wave+1;i++) {
                ZombieEntity enemy=EntityType.ZOMBIE.create(world);
                if (enemy==null) throw new IllegalStateException("Не удалось создать врага арены.");
                Vec3d p=point(3.5+i*4,1,12.5);
                enemy.refreshPositionAndAngles(p.x,p.y,p.z,180,0);
                enemy.setPersistent(); enemy.setCustomName(Text.literal("Страж ловушек"));
                enemy.setHealth(8); enemy.setTarget(run.initiator);
                if (!world.spawnEntity(enemy)) throw new IllegalStateException("Мир отклонил врага арены.");
                enemies.add(enemy);
            }
        } catch (RuntimeException failure) { clearEnemies(); active=false; throw failure; }
        run.initiator.sendMessage(Text.literal("Арена ловушек: волна "+wave+" из 2. Магнит — железная цель, крюк — золотая."),false);
    }
    public void tick() {
        if (!active) return;
        if (enemies.stream().noneMatch(e -> !e.isRemoved() && e.isAlive())) nextWave();
    }
    public boolean activate(ServerPlayerEntity player,boolean magnet) {
        if (!active || DungeonService.find(player)!=run || player.getWorld()!=world || !player.isAlive()
                || player.isSpectator() || player.hasVehicle()) return false;
        var ray=magnet?GadgetRaycast.castMagnet(player,MagnetService.RANGE,RaycastContext.ShapeType.COLLIDER)
                :GadgetRaycast.cast(player,GrappleService.RANGE,RaycastContext.ShapeType.COLLIDER);
        BlockPos target=pos(8,magnet?1:8,8);
        if (ray==null || ray.blockHit().getType()!=HitResult.Type.BLOCK || !ray.blockHit().getBlockPos().equals(target)
                || !world.getBlockState(target).isOf(magnet?Blocks.IRON_BLOCK:Blocks.GOLD_BLOCK)) return false;
        long now=world.getTime();
        if (lastTrap!=Long.MIN_VALUE && now-lastTrap<20) return true;
        lastTrap=now;
        Vec3d center=point(8.5,1,8.5);
        world.spawnParticles(magnet?ParticleTypes.ELECTRIC_SPARK:ParticleTypes.CRIT,center.x,center.y+1,center.z,70,4,1,4,.08);
        world.playSound(null,target,magnet?SoundEvents.BLOCK_BEACON_ACTIVATE:SoundEvents.BLOCK_ANVIL_LAND,SoundCategory.BLOCKS,1,magnet?1.4f:.8f);
        double radiusSquared=magnet?64:16;
        for (ZombieEntity enemy:List.copyOf(enemies)) if (enemy.isAlive() && enemy.squaredDistanceTo(center)<radiusSquared) {
            enemy.damage(world.getDamageSources().playerAttack(player),magnet?4:8);
            if (magnet && enemy.isAlive()) {
                Vec3d push=enemy.getPos().subtract(center).multiply(1,0,1).normalize().multiply(.55);
                enemy.setVelocity(push.x,.25,push.z); enemy.velocityModified=true;
            }
        }
        return true;
    }
    public boolean atExit(ServerPlayerEntity player) {
        return complete && player.getWorld()==world && player.getPos().squaredDistanceTo(point(8.5,1,14.5))<2.25;
    }
    private void clearEnemies() { for (var enemy:enemies) if (!enemy.isRemoved()) enemy.discard(); enemies.clear(); }
    public void stop() { active=false; complete=false; clearEnemies(); }
    public void close() {
        stop();
        var entries=new ArrayList<>(placed.entrySet());
        entries.sort((a,b) -> Integer.compare(b.getKey().getY(),a.getKey().getY()));
        for (var entry:entries) if (world.getBlockState(entry.getKey()).equals(entry.getValue()))
            world.setBlockState(entry.getKey(),Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
        placed.clear();
        for (ChunkPos chunk:tickets) {
            simulation().synchro$remove(TICKET,chunk,31,origin.asLong());
            world.getChunkManager().removeTicket(TICKET,chunk,2,origin.asLong());
        }
        tickets.clear();
    }
}
