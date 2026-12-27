package ua.obs.userprofile.domain;

/** The caller changed a stale version. It must reload and send a new request with a new key. */
public final class VersionConflict extends Rejection {
    public VersionConflict() {
        super("VERSION_CONFLICT");
    }

    /** Versions start at 1; a lower expectation is malformed rather than stale. */
    public static void check(long current, long expected) {
        if (expected < 1) throw new InvalidValue();
        if (current != expected) throw new VersionConflict();
    }
}
