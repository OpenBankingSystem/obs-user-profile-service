package ua.obs.userprofile.application.command;

import ua.obs.userprofile.application.MutationCommand;
import ua.obs.userprofile.application.RequestFingerprint;
import ua.obs.userprofile.domain.InvalidValue;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.profile.PersonalData;
import ua.obs.userprofile.domain.profile.UserSettings;

/** Adds the personal profile of a person Auth already provisioned, under Auth's ID. */
public record CreateProfile(UserId user, PersonalData personal, UserSettings settings) implements MutationCommand {
    public CreateProfile {
        if (user == null || personal == null || settings == null) throw new InvalidValue();
    }

    @Override public String operation() {
        return "CREATE_USER";
    }

    @Override public UserId subject() {
        return user;
    }

    @Override public RequestFingerprint fingerprint() {
        var fingerprint = RequestFingerprint.of(operation()).add(user.toString());
        personal.values().values().forEach(fingerprint::add);
        return fingerprint.add(Boolean.toString(personal.usPerson())).add(settings.language()).add(settings.theme())
                .add(settings.timeZone()).add(settings.tableSettingsJson()).add(settings.lastCompanyId())
                .add(settings.preferredCurrency()).build();
    }

    @Override public String auditAction() {
        return "USER_PROFILE_CREATED";
    }

    @Override public String auditOperation() {
        return "CREATE";
    }

    @Override public String auditResourceType() {
        return "USER_PROFILE";
    }
}
