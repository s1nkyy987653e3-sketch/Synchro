package net.synchro.mod.dungeon;

import net.minecraft.util.math.Vec3d;

/** Operator destinations are distinct from runtime progress and have explicit geometry. */
public enum WarpTarget {
    ROOM_ONE(DungeonStage.ROOM_ONE),
    ROOM_TWO(DungeonStage.ROOM_TWO),
    ROOM_THREE(DungeonStage.ROOM_THREE),
    ROOM_FOUR(DungeonStage.ROOM_FOUR),
    BOSS(DungeonStage.BOSS);

    private final DungeonStage checkpoint;
    WarpTarget(DungeonStage checkpoint) { this.checkpoint=checkpoint; }
    public DungeonStage checkpoint() { return checkpoint; }
    public Vec3d first(DungeonGenerator.Structure s) {
        return switch (this) {
            case ROOM_ONE -> s.point(2.5,1,4.5);
            case ROOM_TWO -> s.point(16.5,1,2.5);
            case ROOM_THREE -> s.point(3.5,1,27.5);
            case ROOM_FOUR -> s.point(5.5,1,53.5);
            case BOSS -> s.point(46.5,1,6.5);
        };
    }
    public Vec3d second(DungeonGenerator.Structure s) {
        return switch (this) {
            case ROOM_ONE -> s.point(2.5,1,6.5);
            case ROOM_TWO -> s.point(16.5,1,8.5);
            case ROOM_THREE -> s.point(3.5,1,29.5);
            case ROOM_FOUR -> s.point(5.5,1,55.5);
            case BOSS -> s.point(46.5,1,10.5);
        };
    }
    public int minX() { return switch (this) { case ROOM_ONE, ROOM_THREE -> 0; case ROOM_FOUR -> net.synchro.mod.dungeon.trial.RaftTrial.MIN_X; case ROOM_TWO -> 15; case BOSS -> 43; }; }
    public int maxX() { return switch (this) { case ROOM_ONE -> 14; case ROOM_TWO -> 42; case ROOM_THREE -> 16; case ROOM_FOUR -> net.synchro.mod.dungeon.trial.RaftTrial.MAX_X; case BOSS -> 59; }; }
    public int minZ() { return switch (this) { case ROOM_ONE, ROOM_TWO, BOSS -> 0; case ROOM_THREE -> 24; case ROOM_FOUR -> 48+net.synchro.mod.dungeon.trial.RaftTrial.MIN_Z; }; }
    public int maxZ() { return switch (this) { case ROOM_ONE, ROOM_TWO -> 10; case ROOM_THREE -> 40; case ROOM_FOUR -> 48+net.synchro.mod.dungeon.trial.RaftTrial.MAX_Z; case BOSS -> 16; }; }
}
