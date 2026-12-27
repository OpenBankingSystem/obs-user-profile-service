package ua.obs.userprofile.domain;

/** An aggregate after a command and whether the command changed it. An unchanged revision is neither stored nor audited. */
public record Revision<T extends Versioned>(T value, boolean changed) {
    public static <T extends Versioned> Revision<T> changed(T value) {
        return new Revision<>(value, true);
    }

    public static <T extends Versioned> Revision<T> unchanged(T value) {
        return new Revision<>(value, false);
    }
}
