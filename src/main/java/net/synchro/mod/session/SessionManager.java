package net.synchro.mod.session;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.network.ServerPlayerEntity;
import net.synchro.mod.soul.SharedHealth;

/** Transient sessions. All methods must be called on the server thread. */
public final class SessionManager {
    private static final Map<UUID, Session> BY_PLAYER = new HashMap<>();

    private SessionManager() {}

    public static Session find(UUID player) { return BY_PLAYER.get(player); }

    public static Session link(ServerPlayerEntity first, ServerPlayerEntity second) {
        if (first == second || first.getUuid().equals(second.getUuid())) {
            throw new IllegalArgumentException("Choose two different players.");
        }
        if (find(first.getUuid()) != null || find(second.getUuid()) != null) {
            throw new IllegalArgumentException("One of these players is already linked.");
        }
        if (!first.isAlive() || !second.isAlive()) {
            throw new IllegalArgumentException("Both players must be alive.");
        }
        if (Float.compare(first.getMaxHealth(), second.getMaxHealth()) != 0) {
            throw new IllegalArgumentException("Players must have equal maximum health.");
        }
        Session session = new Session(first.getUuid(), second.getUuid(),
                new SharedHealth(first.getMaxHealth(), Math.min(first.getHealth(), second.getHealth())));
        BY_PLAYER.put(session.first(), session);
        BY_PLAYER.put(session.second(), session);
        return session;
    }

    public static Session unlink(UUID player) {
        Session session = BY_PLAYER.get(player);
        if (session != null) {
            BY_PLAYER.remove(session.first(), session);
            BY_PLAYER.remove(session.second(), session);
        }
        return session;
    }

    public static void clear() { BY_PLAYER.clear(); }

    public record Session(UUID first, UUID second, SharedHealth health) {
        public UUID partner(UUID player) {
            if (first.equals(player)) return second;
            if (second.equals(player)) return first;
            throw new IllegalArgumentException("Player is not in this session");
        }
    }
}
