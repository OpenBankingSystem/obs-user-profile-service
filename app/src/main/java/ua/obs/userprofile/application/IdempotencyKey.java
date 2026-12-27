package ua.obs.userprofile.application;

import ua.obs.userprofile.domain.InvalidValue;

/** Caller-scoped retry key, shared by every mutation of that caller. It must not carry credentials or personal data. */
public record IdempotencyKey(String value) {
    public IdempotencyKey {
        if (value == null || value.isBlank() || value.length() > 128 || value.indexOf('\0') >= 0) throw new InvalidValue();
    }
}
