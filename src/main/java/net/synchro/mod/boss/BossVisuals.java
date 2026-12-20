package net.synchro.mod.boss;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.decoration.Brightness;
import net.minecraft.entity.decoration.DisplayEntity.BlockDisplayEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.AffineTransformation;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.synchro.mod.entity.TwoFacedBossEntity;
import net.synchro.mod.mixin.BlockDisplayEntityAccessor;
import net.synchro.mod.mixin.DisplayEntityAccessor;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Server-owned vanilla display entities; never place physical blocks in the world. */
public final class BossVisuals {
    private static final Set<Entity> TRANSIENT=Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private final TwoFacedBossEntity boss;
    private final BlockDisplayEntity shield, core;
    private boolean open;
    private double shiftFrom, shiftTo;
    private long shiftStart;

    private BossVisuals(TwoFacedBossEntity boss, BlockDisplayEntity shield, BlockDisplayEntity core) {
        this.boss=boss; this.shield=shield; this.core=core;
    }
    public static boolean isTransient(Entity e) { return TRANSIENT.contains(e); }
    public static BossVisuals spawn(ServerWorld world, TwoFacedBossEntity boss) {
        BlockDisplayEntity shield=EntityType.BLOCK_DISPLAY.create(world), core=EntityType.BLOCK_DISPLAY.create(world);
        if (shield==null || core==null) return null;
        BossVisuals result=new BossVisuals(boss,shield,core);
        TRANSIENT.add(shield); TRANSIENT.add(core);
        try {
            configure(shield,boss,Blocks.IRON_BLOCK.getDefaultState(),false);
            configure(core,boss,Blocks.AMETHYST_BLOCK.getDefaultState(),true);
            result.apply(false,false);
            if (!world.spawnEntity(shield) || !world.spawnEntity(core)) { result.close(); return null; }
            return result;
        } catch (RuntimeException e) { result.close(); throw e; }
    }
    private static void configure(BlockDisplayEntity display,TwoFacedBossEntity boss,net.minecraft.block.BlockState state,boolean bright) {
        display.setPosition(boss.getPos());
        display.setNoGravity(true); display.setInvulnerable(true);
        ((BlockDisplayEntityAccessor)display).synchro$setBlockState(state);
        var accessor=(DisplayEntityAccessor)display;
        accessor.synchro$setDisplayWidth(8); accessor.synchro$setDisplayHeight(5);
        if (bright) accessor.synchro$setBrightness(Brightness.FULL);
    }
    private static AffineTransformation transform(float x,float y,float z,float sx,float sy,float sz) {
        return new AffineTransformation(new Vector3f(x,y,z),new Quaternionf(),new Vector3f(sx,sy,sz),new Quaternionf());
    }
    private static AffineTransformation shieldTransform(float z) {
        // Local Z is thickness; rotate it onto world X because the boss faces -X.
        return new AffineTransformation(new Vector3f(-.86f,.75f,z),new Quaternionf().rotateY((float)(Math.PI/2)),
                new Vector3f(.8f,1.2f,.15f),new Quaternionf());
    }
    private double shiftAt(long tick) {
        double progress=Math.max(0,Math.min(1,(tick-shiftStart)/10.0));
        return shiftFrom+(shiftTo-shiftFrom)*progress;
    }
    private void apply(boolean value,boolean animate) {
        long now=boss.getWorld().getTime();
        double current=shiftAt(now);
        shiftTo=value?2.5:0;
        shiftFrom=animate?current:shiftTo;
        shiftStart=now;
        var sa=(DisplayEntityAccessor)shield;
        var ca=(DisplayEntityAccessor)core;
        sa.synchro$setInterpolationDuration(animate?10:0);
        ca.synchro$setInterpolationDuration(animate?10:0);
        // Golem faces -X; moving the panel +Z clears its front by 2.5 blocks.
        sa.synchro$setTransformation(shieldTransform(value?2.9f:.4f));
        ca.synchro$setTransformation(transform(.60f,1.45f,-.20f,.4f,.4f,.4f));
        if (animate) {
            // Force a tracker update even when the previous interpolation also began at zero.
            sa.synchro$setStartInterpolation(-1); ca.synchro$setStartInterpolation(-1);
            sa.synchro$setStartInterpolation(0); ca.synchro$setStartInterpolation(0);
        }
        open=value;
    }
    public boolean tick(boolean value) {
        if (shield.isRemoved() || core.isRemoved()) return false;
        shield.setPosition(boss.getPos()); core.setPosition(boss.getPos());
        if (open!=value) apply(value,true);
        return true;
    }
    public Box shieldBounds() {
        Vec3d p=boss.getPos();
        // Aim at the interpolated shield, not the final position while it is moving.
        double z=-.4+shiftAt(boss.getWorld().getTime());
        return new Box(p.x-.86,p.y+.75,p.z+z,p.x-.71,p.y+1.95,p.z+z+.8);
    }
    public BlockDisplayEntity shield() { return shield; }
    public BlockDisplayEntity core() { return core; }
    public void close() {
        shield.discard(); core.discard();
        TRANSIENT.remove(shield); TRANSIENT.remove(core);
    }
}
