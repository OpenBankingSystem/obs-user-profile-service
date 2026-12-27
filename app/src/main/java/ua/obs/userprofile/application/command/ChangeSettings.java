package ua.obs.userprofile.application.command;

import ua.obs.userprofile.application.MutationCommand;
import ua.obs.userprofile.application.RequestFingerprint;
import ua.obs.userprofile.domain.InvalidValue;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.profile.SettingsChange;

/** Settings share the profile version, so a concurrent personal edit is a conflict too. */
public record ChangeSettings(UserId user, long expectedVersion, SettingsChange change) implements MutationCommand {
    public ChangeSettings {
        if (user == null || change == null) throw new InvalidValue();
    }

    @Override public String operation() {
        return "UPDATE_SETTINGS";
    }

    @Override public UserId subject() {
        return user;
    }

    @Override public RequestFingerprint fingerprint() {
        var fingerprint = RequestFingerprint.of(operation()).add(user.toString()).add(expectedVersion);
        change.values().forEach((field, value) -> fingerprint.add(field.name()).add(value));
        return fingerprint.build();
    }

    @Override public String auditAction() {
        return "USER_SETTINGS_UPDATED";
    }

    @Override public String auditOperation() {
        return "UPDATE";
    }

    @Override public String auditResourceType() {
        return "USER_PROFILE";
    }
}
