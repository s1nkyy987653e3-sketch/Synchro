package net.synchro.mod.dungeon;

import net.minecraft.util.math.Vec3d;

/** Runtime progress, independent of operator-facing warp names. */
public enum DungeonStage {
    ROOM_ONE,
    ROOM_TWO,
    ROOM_TWO_COMPLETE,
    ROOM_THREE,
    ROOM_FOUR,
    BOSS;

    public Vec3d recoveryFirst(DungeonGenerator.Structure s) {
        return switch (this) {
            case ROOM_ONE -> s.point(2.5,1,4.5);
            case ROOM_TWO -> s.point(16.5,1,2.5);
            case ROOM_TWO_COMPLETE -> s.point(38.5,1,4.5);
            case ROOM_THREE -> s.point(3.5,1,27.5);
            case ROOM_FOUR -> s.point(5.5,1,53.5);
            case BOSS -> s.point(47.5,1,5.5);
        };
    }
    public Vec3d recoverySecond(DungeonGenerator.Structure s) {
        return switch (this) {
            case ROOM_ONE -> s.point(2.5,1,6.5);
            case ROOM_TWO -> s.point(16.5,1,8.5);
            case ROOM_TWO_COMPLETE -> s.point(38.5,1,6.5);
            case ROOM_THREE -> s.point(3.5,1,29.5);
            case ROOM_FOUR -> s.point(5.5,1,55.5);
            case BOSS -> s.point(47.5,1,11.5);
        };
    }
}
