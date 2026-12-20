package net.synchro.mod.carry;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.entity.Entity;

/** Server-thread-only requests consumed by the vanilla tracker at its next tick. */
public final class ThrowTracking {
    private static final Set<Entity> PENDING = Collections.newSetFromMap(new WeakHashMap<>());
    private ThrowTracking() {}
    public static void request(Entity entity) { PENDING.add(entity); }
    public static boolean consume(Entity entity) { return PENDING.remove(entity); }
}
