package net.synchro.mod.soul;

/** Server-thread confined domain state. Integration with Minecraft damage is not implemented. */
public final class SharedHealth {
    private final float maximum;
    private float current;
    private long revision;

    public SharedHealth(float maximum, float initial) {
        if (!Float.isFinite(maximum) || maximum <= 0.0f || !Float.isFinite(initial)) {
            throw new IllegalArgumentException("Invalid health values");
        }
        this.maximum = maximum;
        this.current = Math.clamp(initial, 0.0f, maximum);
    }

    public Change damage(float amount) {
        checkAmount(amount);
        return set(Math.max(0.0f, current - amount));
    }

    public Change heal(float amount) {
        checkAmount(amount);
        return set(Math.min(maximum, current + amount));
    }

    public float current() { return current; }
    public float maximum() { return maximum; }
    public long revision() { return revision; }

    private Change set(float value) {
        float before = current;
        current = value;
        if (before != current) revision++;
        return new Change(before, current, revision);
    }

    private static void checkAmount(float amount) {
        if (!Float.isFinite(amount) || amount < 0.0f) {
            throw new IllegalArgumentException("Invalid health change");
        }
    }

    public record Change(float before, float after, long revision) {}
}
