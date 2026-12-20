package net.synchro.mod.session;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.synchro.mod.entity.SynchroDummyEntity;
import net.synchro.mod.carry.CarryService;
import net.synchro.mod.soul.SharedHealth;

/** Transient sessions. All methods must be called on the server thread. */
public final class SessionManager {
    private static final Map<UUID, Session> BY_PLAYER = new HashMap<>();

    private SessionManager() {}
    public static Session find(UUID player) { return BY_PLAYER.get(player); }

    public static Session link(ServerPlayerEntity first, LivingEntity second) {
        if (!(second instanceof ServerPlayerEntity) && !(second instanceof SynchroDummyEntity)) {
            throw new IllegalArgumentException("The second participant must be a player or test dummy.");
        }
        if (first.getUuid().equals(second.getUuid())) throw new IllegalArgumentException("Choose two different participants.");
        if (find(first.getUuid()) != null || find(second.getUuid()) != null) throw new IllegalArgumentException("A participant is already linked.");
        if (!first.isAlive() || !second.isAlive()) throw new IllegalArgumentException("Both participants must be alive.");
        if (Float.compare(first.getMaxHealth(), second.getMaxHealth()) != 0) throw new IllegalArgumentException("Participants must have equal maximum health.");
        Session session = new Session(first, second,
                new SharedHealth(first.getMaxHealth(), Math.min(first.getHealth(), second.getHealth())));
        BY_PLAYER.put(first.getUuid(), session);
        BY_PLAYER.put(second.getUuid(), session);
        return session;
    }

    public static Session unlink(UUID participant) { return unlink(participant, true); }

    /** Entity unload is already in progress; do not recursively discard it. */
    public static Session unlinkOnUnload(UUID participant) { return unlink(participant, false); }

    private static Session unlink(UUID participant, boolean removeDummy) {
        Session session = BY_PLAYER.get(participant);
        if (session != null) {
            CarryService.releaseSession(session);
            BY_PLAYER.remove(session.first().getUuid(), session);
            BY_PLAYER.remove(session.second().getUuid(), session);
            if (removeDummy && session.second() instanceof SynchroDummyEntity dummy && !dummy.isRemoved()) dummy.discard();
        }
        return session;
    }

    public static void clear() {
        for (Session session : new HashSet<>(BY_PLAYER.values())) unlink(session.first().getUuid());
    }

    public record Session(ServerPlayerEntity first, LivingEntity second, SharedHealth health) {
        public LivingEntity partner(UUID player) {
            if (first.getUuid().equals(player)) return second;
            if (second.getUuid().equals(player)) return first;
            throw new IllegalArgumentException("Entity is not in this session");
        }
    }
}
