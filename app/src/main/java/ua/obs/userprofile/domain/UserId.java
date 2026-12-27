package ua.obs.userprofile.domain;

import java.util.UUID;

/** A person's UUID v7 issued by Auth. The profile never mints a second ID for the same person. */
public record UserId(UUID value) {
    public UserId {
        if (value == null || value.variant() != 2 || value.version() != 7) throw new InvalidValue();
    }

    public static UserId parse(String value) {
        return new UserId(CanonicalUuid.parse(value));
    }

    @Override public String toString() {
        return value.toString();
    }
}
