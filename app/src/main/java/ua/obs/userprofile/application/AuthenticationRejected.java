package ua.obs.userprofile.application;

import ua.obs.userprofile.domain.FailureCode;

/** Auth did not accept the client token: it is unknown, expired, or its session ended. */
public final class AuthenticationRejected extends RuntimeException implements FailureCode {
    public AuthenticationRejected() {
        super("INVALID_ACCESS_TOKEN", null, false, false);
    }

    @Override public String code() {
        return "INVALID_ACCESS_TOKEN";
    }
}
