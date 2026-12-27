package ua.obs.userprofile.interfaces.http.exception;

/** An HTTP-level refusal decided before or around a use case: status plus a stable error code. */
public final class ClientHttpFailure extends RuntimeException {
    private final int status;
    private final String code;

    public ClientHttpFailure(int status, String code) {
        super(code, null, false, false);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }
}
