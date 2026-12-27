package ua.obs.userprofile.domain;

/** A value breaks a domain invariant. Every field shares one code, so a response never names personal input. */
public final class InvalidValue extends Rejection {
    public InvalidValue() {
        super("INVALID_FIELD");
    }
}
