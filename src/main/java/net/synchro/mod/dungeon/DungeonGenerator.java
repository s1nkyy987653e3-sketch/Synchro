package net.synchro.mod.dungeon;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.Comparator;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/** Builds only into a completely empty volume; never clears pre-existing blocks. */
public final class DungeonGenerator {
    public static final int LENGTH = 60, WIDTH = 17, HEIGHT = 12;
    private static final BlockState WALL = Blocks.POLISHED_DEEPSLATE.getDefaultState();
    private static final ChunkTicketType<Long> TICKET = ChunkTicketType.create("synchro_dungeon", Comparator.<Long>naturalOrder());
    private static final BlockState FLOOR = Blocks.STONE_BRICKS.getDefaultState();
    private DungeonGenerator() {}
    /** A safe candidate rejection, not a chunk-loading or construction failure. */
    public static final class CandidateRejected extends IllegalStateException {
        public CandidateRejected(String reason) { super(reason); }
    }
    public static final class ChunkLoadFailed extends IllegalStateException {
        public ChunkLoadFailed(ChunkPos chunk, RuntimeException cause) {
            super("Не удалось загрузить чанк "+chunk+": "+cause.getMessage(),cause);
        }
    }
    public static boolean isDungeonTicket(net.minecraft.server.world.ChunkTicket<?> ticket) {
        return ticket.getType()==TICKET;
    }

    public static final class Structure {
        public final ServerWorld world;
        public final BlockPos origin;
        private final Map<BlockPos, BlockState> placed = new LinkedHashMap<>();
        private final List<ChunkPos> tickets = new ArrayList<>();
        Structure(ServerWorld world, BlockPos origin) { this.world = world; this.origin = origin.toImmutable(); }
        public BlockPos pos(int x, int y, int z) { return origin.add(x, y, z); }
        public Vec3d point(double x, double y, double z) { return new Vec3d(origin.getX()+x, origin.getY()+y, origin.getZ()+z); }
        public BlockPos lever() { return pos(10, 5, 8); }
        public BlockPos plate() { return pos(26, -1, 4); }
        private void place(int x, int y, int z, BlockState state) { put(pos(x,y,z), state); }
        private void put(BlockPos pos, BlockState state) {
            world.setBlockState(pos, state, Block.NOTIFY_ALL);
            if (state.isAir()) placed.remove(pos); else placed.put(pos.toImmutable(), state);
        }
        /** Only replace a block still belonging to this structure, never unrelated player content. */
        private boolean removeOwned(BlockPos pos) {
            BlockState previous = placed.get(pos);
            if (previous == null) return world.getBlockState(pos).isAir();
            BlockState now = world.getBlockState(pos);
            if (!now.isOf(previous.getBlock())) return false;
            put(pos, Blocks.AIR.getDefaultState());
            return true;
        }
        public boolean openFirstDoor() {
            for (int y=1;y<=3;y++) for (int z=4;z<=6;z++) {
                BlockPos p=pos(14,y,z); BlockState old=placed.get(p);
                if (old != null && !world.getBlockState(p).isOf(old.getBlock())) return false;
                if (old == null && !world.getBlockState(p).isAir()) return false;
            }
            for (int y=1;y<=3;y++) for (int z=4;z<=6;z++) removeOwned(pos(14,y,z));
            return true;
        }
        public boolean openBridge() {
            // The bridge runs beside the plate, not above its occupant. Check every
            // block volume before changing either the door or the bridge: entities
            // standing or flying in that space must never be entombed.
            for (int x=26;x<=33;x++) for (int z=5;z<=7;z++) {
                BlockPos p=pos(x,0,z);
                if (!world.getBlockState(p).isAir() || !world.getOtherEntities(null,new Box(p).contract(1.0e-7)).isEmpty()) return false;
            }
            for (int y=1;y<=3;y++) for (int z=5;z<=7;z++) {
                BlockPos p=pos(25,y,z); BlockState old=placed.get(p);
                if (old == null || !world.getBlockState(p).isOf(old.getBlock())) return false;
            }
            for (int y=1;y<=3;y++) for (int z=5;z<=7;z++) removeOwned(pos(25,y,z));
            for (int x=26;x<=33;x++) for (int z=5;z<=7;z++) place(x,0,z,FLOOR);
            return true;
        }
        /** Open the arena entrance only if every door block is still ours. */
        public boolean openArenaDoor() {
            for (int y=1;y<=3;y++) for (int z=4;z<=6;z++) {
                BlockPos p=pos(42,y,z); BlockState old=placed.get(p);
                if (old == null ? !world.getBlockState(p).isAir() : !world.getBlockState(p).isOf(old.getBlock())) return false;
            }
            for (int y=1;y<=3;y++) for (int z=4;z<=6;z++) removeOwned(pos(42,y,z));
            return true;
        }
        /** Atomically closes an open entrance, never replacing blocks or enclosing entities. */
        public boolean closeArenaDoor() {
            for (int y=1;y<=3;y++) for (int z=4;z<=6;z++) {
                BlockPos p=pos(42,y,z);
                if (!world.getBlockState(p).isAir() || placed.containsKey(p)
                        || !world.getOtherEntities(null,new Box(p).contract(1.0e-7)).isEmpty()) return false;
            }
            for (int y=1;y<=3;y++) for (int z=4;z<=6;z++) place(42,y,z,Blocks.IRON_BARS.getDefaultState());
            return true;
        }
        public record WarpPlan(Map<BlockPos,BlockState> blocks, boolean leverPowered) { }
        /** Plan all puzzle changes before modifying any blocks. */
        public WarpPlan planWarp(WarpTarget target, java.util.Set<net.minecraft.entity.Entity> moving) {
            if (target==null) return null;
            if (!world.getBlockState(lever()).isOf(Blocks.LEVER)
                    || !world.getBlockState(plate()).isOf(Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE)) return null;
            Map<BlockPos,BlockState> desired=new LinkedHashMap<>();
            for (int y=1;y<=3;y++) for (int z=4;z<=6;z++)
                desired.put(pos(14,y,z),target==WarpTarget.ROOM_ONE?WALL:Blocks.AIR.getDefaultState());
            for (int y=1;y<=3;y++) for (int z=5;z<=7;z++)
                desired.put(pos(25,y,z),target==WarpTarget.BOSS?Blocks.AIR.getDefaultState():Blocks.GLASS.getDefaultState());
            for (int x=26;x<=33;x++) for (int z=5;z<=7;z++)
                desired.put(pos(x,0,z),target==WarpTarget.BOSS?FLOOR:Blocks.AIR.getDefaultState());
            for (int y=1;y<=3;y++) for (int z=4;z<=6;z++)
                desired.put(pos(42,y,z),target==WarpTarget.BOSS?Blocks.IRON_BARS.getDefaultState():WALL);
            for (var entry:desired.entrySet()) {
                BlockPos p=entry.getKey(); BlockState current=world.getBlockState(p), old=placed.get(p), next=entry.getValue();
                if (old==null ? !current.isAir() : !current.isOf(old.getBlock())) return null;
                if (current.isOf(next.getBlock())) continue;
                // Do not entomb others or remove the floor under them. Participants
                // and the previous boss are explicitly moved/removed before changes.
                Box volume=new Box(p).contract(1.0e-7);
                if (next.isAir()) volume=volume.stretch(0,1,0);
                if (!world.getOtherEntities(null,volume,e -> !moving.contains(e)).isEmpty()) return null;
            }
            return new WarpPlan(desired,target!=WarpTarget.ROOM_ONE);
        }
        public void applyWarp(WarpPlan plan) {
            for (var entry:plan.blocks().entrySet()) {
                BlockPos p=entry.getKey(); BlockState next=entry.getValue();
                if (next.isAir()) removeOwned(p);
                else if (!world.getBlockState(p).isOf(next.getBlock())) put(p,next);
            }
            BlockState leverState=world.getBlockState(lever());
            put(lever(),leverState.with(net.minecraft.block.LeverBlock.POWERED,plan.leverPowered()));
            resetPlate();
        }
        public void resetLever() {
            BlockPos p=lever(); BlockState state=world.getBlockState(p);
            if (state.isOf(Blocks.LEVER) && state.get(net.minecraft.block.LeverBlock.POWERED))
                put(p, state.with(net.minecraft.block.LeverBlock.POWERED,false));
        }
        private void loadChunks() {
            for (int x=origin.getX() >> 4; x <= (origin.getX()+LENGTH-1) >> 4; x++)
                for (int z=origin.getZ() >> 4; z <= (origin.getZ()+WIDTH-1) >> 4; z++) {
                    ChunkPos chunk=new ChunkPos(x,z);
                    tickets.add(chunk);
                    world.getChunkManager().addTicket(TICKET,chunk,2,origin.asLong());
                    simulation().synchro$add(TICKET,chunk,31,origin.asLong());
                }
        }
        private net.synchro.mod.mixin.SimulationDistanceAccessor simulation() {
            var chunkManager=(net.synchro.mod.mixin.ServerChunkManagerAccessor)world.getChunkManager();
            var tickets=(net.synchro.mod.mixin.ChunkTicketManagerAccessor)chunkManager.synchro$getTicketManager();
            return (net.synchro.mod.mixin.SimulationDistanceAccessor)tickets.synchro$getSimulationTracker();
        }
        public void resetPlate() {
            BlockPos p=plate(); BlockState state=world.getBlockState(p);
            if (state.isOf(Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE)
                    && state.get(net.minecraft.block.WeightedPressurePlateBlock.POWER)>0)
                put(p,state.with(net.minecraft.block.WeightedPressurePlateBlock.POWER,0));
        }
        public void cleanup() {
            // Remove attachments before their supports, including when chunk section
            // updates notify neighbors despite NOTIFY_LISTENERS.
            var entries=new ArrayList<>(placed.entrySet());
            entries.sort((a,b) -> Integer.compare(b.getKey().getY(),a.getKey().getY()));
            for (var entry : entries) {
                BlockState current=world.getBlockState(entry.getKey());
                if (current.equals(entry.getValue()) || current.isOf(Blocks.LEVER) && entry.getValue().isOf(Blocks.LEVER)
                        || current.isOf(Blocks.IRON_BARS) && entry.getValue().isOf(Blocks.IRON_BARS)
                        || current.isOf(Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE) && entry.getValue().isOf(Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE))
                    // The whole temple is removed together. Avoid neighbor updates which
                    // otherwise detach generated levers/carpets as dropped item entities.
                    world.setBlockState(entry.getKey(), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
            placed.clear();
            for (ChunkPos chunk:tickets) {
                simulation().synchro$remove(TICKET,chunk,31,origin.asLong());
                world.getChunkManager().removeTicket(TICKET,chunk,2,origin.asLong());
            }
            tickets.clear();
        }
    }

    public static Structure generate(ServerWorld world, BlockPos origin) {
        if (origin.getY() - 5 < world.getBottomY() || origin.getY() + HEIGHT + 1 >= world.getTopY())
            throw new CandidateRejected("Недопустимая высота храма: "+origin);
        if (!world.getWorldBorder().contains(origin.add(-2,0,-2)) || !world.getWorldBorder().contains(origin.add(LENGTH+2,0,WIDTH+2)))
            throw new CandidateRejected("Храм выходит за границу мира: "+origin);
        // Load every preflight chunk explicitly, so a loading failure is not misreported as occupied space.
        for (int x=(origin.getX()-2)>>4;x<=(origin.getX()+LENGTH+2)>>4;x++)
            for (int z=(origin.getZ()-2)>>4;z<=(origin.getZ()+WIDTH+2)>>4;z++) {
                try { world.getChunk(x,z); }
                catch (RuntimeException failure) { throw new ChunkLoadFailed(new ChunkPos(x,z),failure); }
            }
        Box box = new Box(Vec3d.of(origin.add(-2,-5,-2)), Vec3d.of(origin.add(LENGTH+3,HEIGHT+2,WIDTH+3)));
        if (!world.getOtherEntities(null, box).isEmpty()) throw new CandidateRejected("Область занята сущностями, начало "+origin);
        for (int x=-2;x<=LENGTH+2;x++) for (int z=-2;z<=WIDTH+2;z++) for (int y=-5;y<=HEIGHT+1;y++) {
            BlockPos p=origin.add(x,y,z);
            if (!world.getBlockState(p).isAir() || !world.getFluidState(p).isEmpty() || world.getBlockEntity(p)!=null)
                throw new CandidateRejected("Область занята блоком или жидкостью: "+p+", "+world.getBlockState(p));
        }
        // Chunk loading during preflight may have loaded entities; check again before any writes.
        if (!world.getOtherEntities(null, box).isEmpty()) throw new CandidateRejected("Область занята сущностями, начало "+origin);
        Structure s=new Structure(world,origin);
        try {
            for (int x=0;x<43;x++) for (int z=0;z<11;z++) {
                if (x<=25 || x>=34 || z==0 || z==10) s.place(x,0,z,FLOOR);
            }
            // A dark bottom hides the terrain without obstructing the recessed plate shelf.
            for (int x=26;x<=33;x++) for (int z=1;z<=9;z++) s.place(x,-5,z,Blocks.BLACK_CONCRETE.getDefaultState());
            // Close all four sides below floor level, preserving the open falling shaft.
            for (int y=-5;y<0;y++) {
                for (int x=26;x<=33;x++) for (int z : new int[]{0,10}) s.place(x,y,z,Blocks.BLACK_CONCRETE.getDefaultState());
                for (int z=1;z<=9;z++) for (int x : new int[]{25,34}) s.place(x,y,z,Blocks.BLACK_CONCRETE.getDefaultState());
            }
            // Side walls contain players without filling the pit.
            for (int x=0;x<43;x++) for (int y=1;y<=10;y++) { s.place(x,y,0,WALL); s.place(x,y,10,WALL); }
            for (int z=1;z<10;z++) for (int y=1;y<=10;y++) { s.place(0,y,z,WALL); s.place(42,y,z,WALL); }
            // A separate 17 by 17 enclosed arena follows room 2. The original end
            // wall remains the door, so the previous puzzles retain their geometry.
            for (int x=43;x<60;x++) for (int z=0;z<17;z++) {
                s.place(x,0,z,FLOOR);
                s.place(x,11,z,WALL);
                if (x==59 || z==0 || z==16)
                    for (int y=1;y<=10;y++) s.place(x,y,z,WALL);
            }
            for (int z=11;z<17;z++) for (int y=1;y<=10;y++) s.place(42,y,z,WALL);
            for (int x : new int[]{45,49,53,57}) for (int z : new int[]{2,6,10,14})
                s.place(x,11,z,Blocks.GLOWSTONE.getDefaultState());
            // Four-block wall, with an isolated lever behind a barred cage.
            for (int z=1;z<10;z++) for (int y=1;y<=4;y++) s.place(8,y,z,WALL);
            for (int y=1;y<=10;y++) for (int z=1;z<10;z++) s.place(14,y,z,WALL);
            s.place(10,4,8,WALL);
            s.place(10,5,8,Blocks.LEVER.getDefaultState().with(net.minecraft.block.WallMountedBlock.FACE, net.minecraft.block.enums.BlockFace.FLOOR));
            for (int x=9;x<=11;x++) for (int z=7;z<=9;z++) for (int y=5;y<=6;y++)
                if ((x==9 || x==11 || z==7 || z==9 || y==6) && !(x==10 && z==8 && y==5)) s.place(x,y,z,Blocks.IRON_BARS.getDefaultState());
            // A ceiling prevents grappling over the divider rather than through the window.
            for (int x=1;x<=41;x++) for (int z=1;z<10;z++) s.place(x,11,z,WALL);
            // Glass divider with a 2x2 window at its upper edge.
            for (int z=1;z<10;z++) for (int y=1;y<=10;y++)
                if (!(z>=4 && z<=5 && y>=8 && y<=9)) s.place(25,y,z,Blocks.GLASS.getDefaultState());
            // Launch podium and its stairs.
            for (int x=15;x<=21;x++) for (int z=4;z<=6;z++) for (int y=1;y<=Math.min(4,x-14);y++) s.place(x,y,z,FLOOR);
            // Recessed, evenly spaced warm lighting; no hanging block can obstruct a launch.
            for (int x : new int[]{3,7,11,17,21,27,33,39})
                for (int z : new int[]{2,5,8}) s.place(x,11,z,Blocks.GLOWSTONE.getDefaultState());
            // Marked launch lip: carpet gives the two-block aperture a viable ballistic alignment.
            for (int x=22;x<=23;x++) for (int z=4;z<=6;z++) for (int y=1;y<=5;y++) s.place(x,y,z,FLOOR);
            for (int z=4;z<=5;z++) s.place(23,6,z,Blocks.RED_CARPET.getDefaultState());
            // A rescue shelf just beyond the glass is within magnet reach, with the deeper void beyond it.
            for (int x=26;x<=28;x++) for (int z=4;z<=7;z++) s.place(x,-2,z,FLOOR);
            // One step joins the lower plate ledge to the bridge without filling the plate column.
            s.place(27,-1,4,FLOOR);
            s.place(26,-1,4,Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE.getDefaultState());
            // Floor-level insets complement the ceiling lights and illuminate players and the shelf.
            for (int x : new int[]{3,6,10,12,17,20,23,35,39})
                for (int z : new int[]{2,5,8}) s.place(x,0,z,Blocks.GLOWSTONE.getDefaultState());
            s.place(27,-2,5,Blocks.GLOWSTONE.getDefaultState());
            // Perimeter lights only replace generated floor, never the pit or puzzle blocks.
            for (int x=2;x<=40;x+=2) for (int z : new int[]{1,9})
                if (world.getBlockState(s.pos(x,0,z)).isOf(Blocks.STONE_BRICKS))
                    s.place(x,0,z,Blocks.SEA_LANTERN.getDefaultState());
            for (int x=44;x<=58;x+=2) for (int z : new int[]{1,15})
                s.place(x,0,z,Blocks.SEA_LANTERN.getDefaultState());
            for (int z=3;z<=13;z+=2) for (int x : new int[]{44,58})
                s.place(x,0,z,Blocks.SEA_LANTERN.getDefaultState());
            // Wall-side columns keep the central traversal and launch paths clear.
            for (int x : new int[]{3,6,17,21,35,39}) for (int z : new int[]{1,9}) {
                s.place(x,1,z,Blocks.CHISELED_DEEPSLATE.getDefaultState());
                s.place(x,2,z,Blocks.CHISELED_DEEPSLATE.getDefaultState());
                s.place(x,3,z,Blocks.SOUL_SOIL.getDefaultState());
                s.place(x,4,z,Blocks.SOUL_FIRE.getDefaultState());
            }
            for (int x : new int[]{45,49,54,57}) for (int z : new int[]{1,15}) {
                s.place(x,1,z,Blocks.CHISELED_DEEPSLATE.getDefaultState());
                s.place(x,2,z,Blocks.CHISELED_DEEPSLATE.getDefaultState());
                s.place(x,3,z,Blocks.SOUL_SOIL.getDefaultState());
                s.place(x,4,z,Blocks.SOUL_FIRE.getDefaultState());
            }
            s.loadChunks();
            return s;
        } catch (RuntimeException e) {
            try { s.cleanup(); } catch (RuntimeException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
    }
}
