package ua.obs.userprofile.domain;

import java.util.UUID;

/** Only the lower-case hyphenated RFC 4122 spelling is accepted, so one ID has exactly one text form. */
public final class CanonicalUuid {
    private CanonicalUuid() { }

    public static UUID parse(String value) {
        if (value == null) throw new InvalidValue();
        try {
            UUID id = UUID.fromString(value);
            if (!id.toString().equals(value) || id.variant() != 2) throw new InvalidValue();
            return id;
        } catch (IllegalArgumentException ex) {
            throw new InvalidValue();
        }
    }
}
