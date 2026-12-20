package net.synchro.mod.client;

import net.synchro.mod.network.CarryStatePayload;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CarryInputTest {
    @Test void unlinkedAttackIsNotIntercepted() {
        var decision = CarryInput.decide(null, 1);
        assertFalse(decision.cancelVanillaAttack());
        assertNull(decision.request());
    }

    @Test void serverConfirmedCarryInterceptsClickEvenWithoutPassengerList() {
        var decision = CarryInput.decide(new CarryStatePayload(4, 9, 42L), 1);
        assertTrue(decision.cancelVanillaAttack());
        assertNotNull(decision.request());
        assertEquals(9, decision.request().passengerId());
        assertEquals(42L, decision.request().token());
    }

    @Test void heldButtonSuppressesVanillaAttackWithoutSpammingRequests() {
        var decision = CarryInput.decide(new CarryStatePayload(4, 9, 42L), 0);
        assertTrue(decision.cancelVanillaAttack());
        assertNull(decision.request());
    }

    @Test void clearedStateDoesNotIntercept() {
        var decision = CarryInput.decide(new CarryStatePayload(4, -1, 0), 1);
        assertFalse(decision.cancelVanillaAttack());
        assertNull(decision.request());
    }
}
