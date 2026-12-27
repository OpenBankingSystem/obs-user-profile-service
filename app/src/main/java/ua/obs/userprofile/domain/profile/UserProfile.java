package ua.obs.userprofile.domain.profile;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import ua.obs.userprofile.domain.Revision;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.VersionConflict;
import ua.obs.userprofile.domain.Versioned;

/**
 * Aggregate root: one person's personal profile and interface settings, sharing one version. Latin names are derived
 * from the original names and never edited on their own. Having a personal profile grants no access to a company.
 */
public final class UserProfile implements Versioned {
    private final UserId id;
    private final PersonalData personal;
    private final UserSettings settings;
    private final String firstNameLatin;
    private final String lastNameLatin;
    private final String middleNameLatin;
    private final long version;
    private final Instant createdAt;
    private final Instant updatedAt;

    private UserProfile(UserId id, PersonalData personal, UserSettings settings, String firstNameLatin, String lastNameLatin,
            String middleNameLatin, long version, Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id);
        this.personal = Objects.requireNonNull(personal);
        this.settings = Objects.requireNonNull(settings);
        this.firstNameLatin = Objects.requireNonNull(firstNameLatin);
        this.lastNameLatin = Objects.requireNonNull(lastNameLatin);
        this.middleNameLatin = Objects.requireNonNull(middleNameLatin);
        this.version = version;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.updatedAt = Objects.requireNonNull(updatedAt);
    }

    /** The ID comes from Auth; registering a profile neither activates the identity nor grants any access. */
    public static UserProfile register(UserId id, PersonalData personal, UserSettings settings, LocalDate today, Instant now) {
        personal.requireNoFutureDates(today);
        return transliterated(id, personal, settings, 1, now, now);
    }

    /** Rebuilds a stored profile exactly as saved, including names transliterated by an earlier release. */
    public static UserProfile restore(UserId id, PersonalData personal, UserSettings settings, String firstNameLatin,
            String lastNameLatin, String middleNameLatin, long version, Instant createdAt, Instant updatedAt) {
        if (version < 1) throw new IllegalStateException("Stored profile version must be positive");
        return new UserProfile(id, personal, settings, firstNameLatin, lastNameLatin, middleNameLatin, version, createdAt, updatedAt);
    }

    public Revision<UserProfile> changePersonal(long expectedVersion, PersonalChange change, LocalDate today, Instant now) {
        VersionConflict.check(version, expectedVersion);
        var next = personal.apply(change);
        next.requireNoFutureDates(today);
        if (next.equals(personal)) return Revision.unchanged(this);
        return Revision.changed(transliterated(id, next, settings, version + 1, createdAt, now));
    }

    public Revision<UserProfile> changeSettings(long expectedVersion, SettingsChange change, Instant now) {
        VersionConflict.check(version, expectedVersion);
        var next = settings.apply(change);
        if (next.equals(settings)) return Revision.unchanged(this);
        return Revision.changed(new UserProfile(id, personal, next, firstNameLatin, lastNameLatin, middleNameLatin,
                version + 1, createdAt, now));
    }

    /** A changed phone or email is how an account takeover usually begins, so anti-fraud must hear about it. */
    public Optional<ContactChanged> contactChangeSince(UserProfile previous) {
        boolean phoneChanged = !previous.personal.phoneNum().equals(personal.phoneNum());
        if (!phoneChanged && previous.personal.email().equals(personal.email())) return Optional.empty();
        return Optional.of(new ContactChanged(id, phoneChanged && !personal.phoneNum().isEmpty() ? personal.phoneNum() : null, updatedAt));
    }

    private static UserProfile transliterated(UserId id, PersonalData personal, UserSettings settings, long version,
            Instant createdAt, Instant updatedAt) {
        return new UserProfile(id, personal, settings, UaTransliterator.name(personal.firstName()),
                UaTransliterator.name(personal.lastName()), UaTransliterator.name(personal.middleName()), version, createdAt, updatedAt);
    }

    public UserId id() {
        return id;
    }

    public PersonalData personal() {
        return personal;
    }

    public UserSettings settings() {
        return settings;
    }

    public String firstNameLatin() {
        return firstNameLatin;
    }

    public String lastNameLatin() {
        return lastNameLatin;
    }

    public String middleNameLatin() {
        return middleNameLatin;
    }

    @Override public long version() {
        return version;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    @Override public boolean equals(Object other) {
        return other instanceof UserProfile that && version == that.version && id.equals(that.id) && personal.equals(that.personal)
                && settings.equals(that.settings) && firstNameLatin.equals(that.firstNameLatin) && lastNameLatin.equals(that.lastNameLatin)
                && middleNameLatin.equals(that.middleNameLatin) && createdAt.equals(that.createdAt) && updatedAt.equals(that.updatedAt);
    }

    @Override public int hashCode() {
        return Objects.hash(id, version, updatedAt);
    }

    @Override public String toString() {
        return "UserProfile[id=" + id + ", version=" + version + "]";
    }
}
