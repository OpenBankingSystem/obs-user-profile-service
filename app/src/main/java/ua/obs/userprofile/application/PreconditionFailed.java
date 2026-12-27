package ua.obs.userprofile.application;

import ua.obs.userprofile.domain.Rejection;

/** The request is valid but the state around it does not allow it. */
public final class PreconditionFailed extends Rejection {
    private PreconditionFailed(String code) {
        super(code);
    }

    /** The key was already used by this caller for a different request. */
    public static PreconditionFailed idempotencyConflict() {
        return new PreconditionFailed("IDEMPOTENCY_CONFLICT");
    }

    /** Auth has no identity with this ID. */
    public static PreconditionFailed identityRequired() {
        return new PreconditionFailed("IDENTITY_REQUIRED");
    }

    /** The Auth identity is neither active nor pending activation. */
    public static PreconditionFailed identityInactive() {
        return new PreconditionFailed("IDENTITY_INACTIVE");
    }
}
