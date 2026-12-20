package net.synchro.mod.boss;

import java.util.UUID;
import net.minecraft.util.math.Vec3d;

/** Server-side encounter rules; all timestamps are world ticks, not wall-clock time. */
public final class BossCombatCycle {
    public static final int REQUIRED_HITS = 3;
    public static final int SHIELD_HOLD_TICKS = 10;
    public static final int CORE_GRACE_TICKS = 100;
    public static final int TELEGRAPH_TICKS = 30;
    public static final int ATTACK_INTERVAL_TICKS = 80;

    private UUID holder;
    private long lastHoldTick = Long.MIN_VALUE;
    private int heldTicks;
    private long lastBeamTick = Long.MIN_VALUE;
    private long exposedUntil = Long.MIN_VALUE;
    private UUID opener;
    private int hits;
    private boolean releaseRequired;
    private Vec3d attackTarget;
    private long attackTick;
    private long nextAttackTick;

    /** Call once per tick for a player whose beam was validated by the server. */
    public void holdShield(UUID player, long now) {
        if (player == null || defeated() || now <= lastBeamTick) return;
        lastBeamTick = now;
        // A completed cycle cannot be restarted by continuously holding the button.
        if (releaseRequired) return;
        if (!player.equals(holder) || lastHoldTick != now - 1) {
            holder = player;
            heldTicks = 0;
        }
        lastHoldTick = now;
        if (++heldTicks >= SHIELD_HOLD_TICKS) {
            opener = player;
            exposedUntil = now + CORE_GRACE_TICKS;
        }
    }

    /** Run after beam processing, once each server tick. */
    public void tick(long now) {
        if (lastBeamTick != now) {
            holder = null;
            heldTicks = 0;
            releaseRequired = false;
        }
        if (now > exposedUntil) opener = null;
    }

    public boolean coreExposed(long now) {
        return !defeated() && !releaseRequired && opener != null && now <= exposedUntil;
    }

    /** Solo attacks require a caller-validated solo session and actual weapon or gadget hit. */
    public boolean strikeCore(UUID attacker, long now, boolean validatedSoloTool) {
        if (attacker == null || !coreExposed(now) || (!validatedSoloTool && attacker.equals(opener))) return false;
        hits++;
        releaseRequired = true;
        opener = null;
        exposedUntil = Long.MIN_VALUE;
        return true;
    }

    public int hits() { return hits; }
    public boolean defeated() { return hits >= REQUIRED_HITS; }
    public UUID holder() { return holder; }

    /** Fix the target when the warning begins; it must not follow the victim afterwards. */
    public boolean beginTelegraph(Vec3d target, long now) {
        if (target == null || !Double.isFinite(target.x) || !Double.isFinite(target.y) || !Double.isFinite(target.z)
                || defeated() || attackTarget != null || now < nextAttackTick) return false;
        attackTarget = target;
        attackTick = now + TELEGRAPH_TICKS;
        return true;
    }

    public Vec3d telegraphTarget() { return attackTarget; }

    /** Returns a pending impact exactly once, never before the full warning interval. */
    public Vec3d takeImpact(long now) {
        if (attackTarget == null || now < attackTick || defeated()) return null;
        Vec3d target = attackTarget;
        attackTarget = null;
        nextAttackTick = now + ATTACK_INTERVAL_TICKS;
        return target;
    }
}
