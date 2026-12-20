package net.synchro.mod.client;

import java.util.HashMap;
import java.util.Map;
import net.synchro.mod.network.CarryStatePayload;

/** Accessed only on the client thread. */
public final class ClientCarryState {
    private static final Map<Integer, CarryStatePayload> STATES = new HashMap<>();
    private ClientCarryState() {}
    public static void apply(CarryStatePayload state) {
        if (state.passengerId() < 0) STATES.remove(state.carrierId());
        else STATES.put(state.carrierId(), state);
    }
    public static CarryStatePayload get(int carrierId) { return STATES.get(carrierId); }
    public static void forget(int entityId) {
        STATES.remove(entityId);
        STATES.values().removeIf(state -> state.passengerId() == entityId);
    }
    public static void clear() { STATES.clear(); }
}
