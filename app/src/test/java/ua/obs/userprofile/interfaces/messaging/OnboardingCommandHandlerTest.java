package ua.obs.userprofile.interfaces.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import ua.obs.messaging.ReliableMessage;
import ua.obs.messaging.ReliableMessages;
import ua.obs.userprofile.api.v1.CreateUserRequest;
import ua.obs.userprofile.api.v1.PersonalData;
import ua.obs.userprofile.application.Caller;
import ua.obs.userprofile.application.IdempotencyKey;
import ua.obs.userprofile.application.ManageProfiles;
import ua.obs.userprofile.application.PreconditionFailed;
import ua.obs.userprofile.domain.profile.UserProfile;
import ua.obs.userprofile.interfaces.grpc.ProfileMessages;
import ua.obs.userprofile.interfaces.grpc.WorkloadAccessProperties;

class OnboardingCommandHandlerTest {
    private static final String CALLER = "spiffe://obs.test/onboarding";
    private final ManageProfiles profiles = mock(ManageProfiles.class);
    private final OnboardingCommandHandler handler = new OnboardingCommandHandler(profiles,
            new WorkloadAccessProperties(Set.of(CALLER), Set.of(), Set.of(), Set.of()), CALLER);

    @Test void runsTheCreateUseCaseUnderTheCommandKeyAndTheConfiguredWorkload() throws Exception {
        var command = command();
        var request = request(command);
        var create = ProfileMessages.toCreate(request);
        var profile = UserProfile.register(create.user(), create.personal(), create.settings(), LocalDate.parse("2026-10-12"),
                Instant.parse("2026-10-12T08:00:00Z"));
        when(profiles.create(Caller.workload(CALLER), new IdempotencyKey(command.commandId()), create)).thenReturn(profile);
        var result = handler.handle(command, request.toByteArray());
        assertThat(result.outcome()).isEqualTo("SUCCESS");
        assertThat(ua.obs.userprofile.api.v1.UserProfile.parseFrom(result.body())).isEqualTo(ProfileMessages.toMessage(profile));
    }

    @Test void mismatchedKeyOrAllowlistDoesNotInvokeTheUseCase() {
        assertThat(handler.handle(command(), new byte[0]).outcome()).isEqualTo("REJECTED");
        var denied = new OnboardingCommandHandler(profiles, new WorkloadAccessProperties(Set.of(), Set.of(), Set.of(), Set.of()), CALLER);
        assertThat(denied.handle(command(), new byte[0]).outcome()).isEqualTo("REJECTED");
        verifyNoInteractions(profiles);
    }

    @Test void retriesStoreFailuresAndRejectsKnownRefusals() {
        var command = command();
        var request = request(command);
        when(profiles.create(any(), any(), any())).thenThrow(new DataAccessResourceFailureException("private sql"));
        assertThatThrownBy(() -> handler.handle(command, request.toByteArray())).hasMessage("PROFILE_COMMAND_RETRY").hasNoCause();
        doThrow(PreconditionFailed.identityInactive()).when(profiles).create(eq(Caller.workload(CALLER)), any(), any());
        var rejected = handler.handle(command, request.toByteArray());
        assertThat(rejected.outcome()).isEqualTo("REJECTED");
        assertThat(new String(rejected.body(), StandardCharsets.UTF_8)).isEqualTo("PROFILE_FAILED_PRECONDITION");
    }

    @Test void invalidPersonalDataIsRejectedWithoutRetry() {
        var command = command();
        var request = request(command).toBuilder().setPersonal(PersonalData.newBuilder().setFirstName("Іван")).build();
        var rejected = handler.handle(command, request.toByteArray());
        assertThat(new String(rejected.body(), StandardCharsets.UTF_8)).isEqualTo("PROFILE_INVALID_ARGUMENT");
        verifyNoInteractions(profiles);
    }

    private static CreateUserRequest request(ReliableMessage command) {
        return CreateUserRequest.newBuilder().setIdempotencyKey(command.commandId()).setUserId(ReliableMessages.newId().toString())
                .setPersonal(PersonalData.newBuilder().setFirstName("Іван").setLastName("Коваль")).build();
    }

    private static ReliableMessage command() {
        var id = ReliableMessages.newId().toString();
        return new ReliableMessage(id, ReliableMessages.newId().toString(), id, "onboarding", "profile", "PROFILE_CREATE", "COMMAND", "");
    }
}
