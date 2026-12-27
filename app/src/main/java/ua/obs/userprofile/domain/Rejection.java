package ua.obs.userprofile.domain;

/** A well-formed request the service refuses. Retrying the same request cannot succeed. */
public abstract class Rejection extends RuntimeException implements FailureCode {
    private final String code;

    protected Rejection(String code) {
        super(code, null, false, false);
        this.code = code;
    }

    @Override public String code() {
        return code;
    }
}
