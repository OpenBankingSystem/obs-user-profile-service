package ua.obs.userprofile.application.command;

import ua.obs.userprofile.application.MutationCommand;
import ua.obs.userprofile.application.RequestFingerprint;
import ua.obs.userprofile.domain.InvalidValue;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.profile.PersonalChange;

public record ChangePersonalData(UserId user, long expectedVersion, PersonalChange change) implements MutationCommand {
    public ChangePersonalData {
        if (user == null || change == null) throw new InvalidValue();
    }

    @Override public String operation() {
        return "UPDATE_USER";
    }

    @Override public UserId subject() {
        return user;
    }

    @Override public RequestFingerprint fingerprint() {
        var fingerprint = RequestFingerprint.of(operation()).add(user.toString()).add(expectedVersion);
        change.values().forEach((field, value) -> fingerprint.add(field.name()).add(value));
        return fingerprint.add(change.usPerson() == null ? null : change.usPerson().toString()).build();
    }

    @Override public String auditAction() {
        return "USER_PROFILE_UPDATED";
    }

    @Override public String auditOperation() {
        return "UPDATE";
    }

    @Override public String auditResourceType() {
        return "USER_PROFILE";
    }
}
