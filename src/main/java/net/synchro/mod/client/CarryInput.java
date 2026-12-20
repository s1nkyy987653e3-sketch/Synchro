package net.synchro.mod.client;

import net.synchro.mod.network.CarryStatePayload;
import net.synchro.mod.network.ThrowRequestPayload;

/** The server-confirmed carry state, rather than a possibly delayed passenger list, gates input. */
public final class CarryInput {
    private CarryInput() {}

    public static Decision decide(CarryStatePayload state, int clickCount) {
        if (state == null || state.passengerId() < 0) return new Decision(false, null);
        ThrowRequestPayload request = clickCount > 0
                ? new ThrowRequestPayload(state.passengerId(), state.token()) : null;
        return new Decision(true, request);
    }

    public record Decision(boolean cancelVanillaAttack, ThrowRequestPayload request) {}
}
