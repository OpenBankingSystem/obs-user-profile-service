package ua.obs.userprofile.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;
import ua.obs.userprofile.application.command.ChangePersonalData;
import ua.obs.userprofile.application.command.ChangeSettings;
import ua.obs.userprofile.application.command.CreateProfile;
import ua.obs.userprofile.domain.AlreadyExists;
import ua.obs.userprofile.domain.NotFound;
import ua.obs.userprofile.domain.Revision;
import ua.obs.userprofile.domain.profile.ProfileRepository;
import ua.obs.userprofile.domain.profile.UserProfile;

/** Use cases that change a personal profile. The caller is already authorized for the target person. */
@Service
public class ManageProfiles {
    private final ProfileRepository profiles;
    private final IdentityDirectory identities;
    private final RiskEvents riskEvents;
    private final IdempotentMutations mutations;
    private final Clock clock;

    public ManageProfiles(ProfileRepository profiles, IdentityDirectory identities, RiskEvents riskEvents,
            IdempotentMutations mutations, Clock clock) {
        this.profiles = profiles;
        this.identities = identities;
        this.riskEvents = riskEvents;
        this.mutations = mutations;
        this.clock = clock;
    }

    public UserProfile create(Caller caller, IdempotencyKey key, CreateProfile command) {
        command.personal().requireNoFutureDates(today());
        // Auth owns the identity: it is asked before the transaction, and again on every retry.
        identities.requireProvisionable(command.user());
        return mutations.execute(caller, key, command, UserProfile.class, () -> {
            var profile = UserProfile.register(command.user(), command.personal(), command.settings(), today(), now());
            if (!profiles.add(profile)) throw AlreadyExists.user();
            return Revision.changed(profile);
        });
    }

    public UserProfile changePersonalData(Caller caller, IdempotencyKey key, ChangePersonalData command) {
        return mutations.execute(caller, key, command, UserProfile.class, () -> {
            var current = profiles.lock(command.user()).orElseThrow(NotFound::user);
            var revision = current.changePersonal(command.expectedVersion(), command.change(), today(), now());
            if (revision.changed()) {
                profiles.update(revision.value());
                revision.value().contactChangeSince(current).ifPresent(riskEvents::contactChanged);
            }
            return revision;
        });
    }

    public UserProfile changeSettings(Caller caller, IdempotencyKey key, ChangeSettings command) {
        return mutations.execute(caller, key, command, UserProfile.class, () -> {
            var current = profiles.lock(command.user()).orElseThrow(NotFound::user);
            var revision = current.changeSettings(command.expectedVersion(), command.change(), now());
            if (revision.changed()) profiles.update(revision.value());
            return revision;
        });
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC));
    }
}
