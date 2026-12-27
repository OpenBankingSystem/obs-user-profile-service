package ua.obs.userprofile.application;

import ua.obs.userprofile.domain.FailureCode;

/** A dependency failed or answered outside its contract. The same request may be retried with the same key. */
public final class DependencyUnavailable extends RuntimeException implements FailureCode {
    private final String code;

    public DependencyUnavailable(String code) {
        super(code, null, false, false);
        this.code = code;
    }

    @Override public String code() {
        return code;
    }
}
