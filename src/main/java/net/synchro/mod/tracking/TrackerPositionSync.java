package net.synchro.mod.tracking;

/** Implemented on the vanilla tracker by mixin; invoked on the server thread. */
public interface TrackerPositionSync {
    void synchro$syncPositionNow();
}
