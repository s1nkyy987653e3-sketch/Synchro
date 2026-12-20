package net.synchro.mod.soul;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SharedHealthTest {
    @Test void damageAndHealingAreClampedAndRevisioned() {
        SharedHealth health = new SharedHealth(20, 20);
        assertEquals(13.5f, health.damage(6.5f).after());
        assertEquals(1, health.revision());
        assertEquals(20, health.heal(50).after());
        assertEquals(2, health.revision());
        assertEquals(0, health.damage(50).after());
        assertEquals(3, health.revision());
        health.damage(1);
        assertEquals(3, health.revision());
    }

    @Test void invalidValuesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new SharedHealth(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new SharedHealth(20, Float.NaN));
        SharedHealth health = new SharedHealth(20, 20);
        assertThrows(IllegalArgumentException.class, () -> health.damage(-1));
        assertThrows(IllegalArgumentException.class, () -> health.heal(Float.POSITIVE_INFINITY));
    }
}
