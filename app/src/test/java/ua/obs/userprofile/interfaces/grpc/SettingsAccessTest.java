package ua.obs.userprofile.interfaces.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static ua.obs.userprofile.domain.profile.PersonalField.*;

import com.google.protobuf.FieldMask;
import com.google.protobuf.Timestamp;
import io.grpc.Context;
import io.grpc.ForwardingServerCall;
import io.grpc.Grpc;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLSession;
import org.junit.jupiter.api.Test;
import ua.obs.userprofile.api.v1.GetUserRequest;
import ua.obs.userprofile.api.v1.UpdateSettingsRequest;
import ua.obs.userprofile.api.v1.UserProfileServiceGrpc;
import ua.obs.userprofile.api.v1.UserSettingsView;
import ua.obs.userprofile.application.Caller;
import ua.obs.userprofile.application.IdempotencyKey;
import ua.obs.userprofile.application.ManageProfiles;
import ua.obs.userprofile.application.ProfileQueries;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.profile.PersonalData;
import ua.obs.userprofile.domain.profile.SettingsChange;
import ua.obs.userprofile.domain.profile.SettingsField;
import ua.obs.userprofile.domain.profile.UserProfile;
import ua.obs.userprofile.domain.profile.UserSettings;

class SettingsAccessTest {
    private static final String CALLER = "spiffe://obs.test/preferences";
    private static final String ID = "01900000-0000-7000-8000-000000000001";
    private static final String SERVICE = UserProfileServiceGrpc.SERVICE_NAME + "/";

    @Test void settingsOnlyWorkloadCannotReadPersonalDataThroughLegacyMutation() {
        var guard = new WorkloadAuthorizationInterceptor(new WorkloadAccessProperties(
                Set.of(), Set.of(), Set.of(), Set.of(CALLER), Set.of(CALLER)));
        assertThat(guard.isAllowed(CALLER, SERVICE + "GetSettings")).isTrue();
        assertThat(guard.isAllowed(CALLER, SERVICE + "PatchSettings")).isTrue();
        assertThat(guard.isAllowed(CALLER, SERVICE + "GetUser")).isFalse();
        assertThat(guard.isAllowed(CALLER, SERVICE + "UpdateUser")).isFalse();
        assertThat(guard.isAllowed(CALLER, SERVICE + "UpdateSettings")).isFalse();
        assertThat(guard.isAllowed("spiffe://obs.test/other", SERVICE + "GetSettings")).isFalse();
    }

    @Test void legacySettingsMutationRequiresReaderAndSettingsEditor() {
        var allowed = new WorkloadAuthorizationInterceptor(new WorkloadAccessProperties(
                Set.of(), Set.of(CALLER), Set.of(), Set.of(CALLER)));
        assertThat(allowed.isAllowed(CALLER, SERVICE + "UpdateSettings")).isTrue();
        var readerOnly = new WorkloadAuthorizationInterceptor(new WorkloadAccessProperties(
                Set.of(), Set.of(CALLER), Set.of(), Set.of()));
        assertThat(readerOnly.isAllowed(CALLER, SERVICE + "UpdateSettings")).isFalse();
        assertThat(readerOnly.isAllowed(CALLER, SERVICE + "GetSettings")).isFalse();
        var denyByDefault = new WorkloadAuthorizationInterceptor(new WorkloadAccessProperties(null, null, null, null, null));
        assertThat(denyByDefault.isAllowed(CALLER, SERVICE + "GetSettings")).isFalse();
        assertThat(denyByDefault.isAllowed(CALLER, SERVICE + "PatchSettings")).isFalse();
    }

    @Test void settingsEndpointsReturnOnlySettingsAndConcurrencyMetadata() {
        var profiles = mock(ManageProfiles.class);
        var queries = mock(ProfileQueries.class);
        var endpoint = new UserProfileGrpcService(profiles, queries);
        var old = profile(3);
        when(queries.get(UserId.parse(ID))).thenReturn(old);
        var fetched = new CapturingObserver<UserSettingsView>();
        Context.current().withValue(WorkloadAuthorizationInterceptor.CALLER, CALLER).run(() ->
                endpoint.getSettings(GetUserRequest.newBuilder().setUserId(ID).build(), fetched));
        assertThat(fetched.error).isNull();
        assertThat(fetched.completed).isTrue();
        assertThat(fetched.value).isEqualTo(UserSettingsView.newBuilder().setUserId(ID)
                .setSettings(ProfileMessages.toMessage(UserSettings.DEFAULTS)).setVersion(3)
                .setUpdatedAt(Timestamp.newBuilder().setSeconds(123)).build());
        assertThat(fetched.value.toString()).doesNotContain("private@example.test", "private-tax-id", "private-passport");

        var patch = themePatch("theme-change", 3);
        var updated = old.changeSettings(3, new SettingsChange(Map.of(SettingsField.THEME, "DARK")), Instant.ofEpochSecond(124)).value();
        when(profiles.changeSettings(Caller.workload(CALLER), new IdempotencyKey("theme-change"), ProfileMessages.toSettingsChange(patch)))
                .thenReturn(updated);
        var changed = new CapturingObserver<UserSettingsView>();
        Context.current().withValue(WorkloadAuthorizationInterceptor.CALLER, CALLER).run(() -> endpoint.patchSettings(patch, changed));
        assertThat(changed.error).isNull();
        assertThat(changed.completed).isTrue();
        assertThat(changed.value.getVersion()).isEqualTo(4);
        assertThat(changed.value.getSettings().getTheme()).isEqualTo("DARK");
        assertThat(changed.value.toString()).doesNotContain("private@example.test", "private-tax-id", "private-passport");
    }

    @Test void settingsEndpointsRequireVerifiedWorkloadContext() {
        var profiles = mock(ManageProfiles.class);
        var queries = mock(ProfileQueries.class);
        var endpoint = new UserProfileGrpcService(profiles, queries);
        var fetched = new CapturingObserver<UserSettingsView>();
        endpoint.getSettings(GetUserRequest.newBuilder().setUserId(ID).build(), fetched);
        assertThat(Status.fromThrowable(fetched.error).getCode()).isEqualTo(Status.Code.UNAUTHENTICATED);
        var changed = new CapturingObserver<UserSettingsView>();
        endpoint.patchSettings(UpdateSettingsRequest.getDefaultInstance(), changed);
        assertThat(Status.fromThrowable(changed.error).getCode()).isEqualTo(Status.Code.UNAUTHENTICATED);
        verifyNoInteractions(profiles, queries);
    }

    @Test void wireSettingsResponsesPreserveIsolationFromPrivilegedProfileRpc() throws Exception {
        var profiles = mock(ManageProfiles.class);
        var queries = mock(ProfileQueries.class);
        var profile = profile(7);
        var patch = themePatch("wire-theme", 7);
        var changed = profile.changeSettings(7, new SettingsChange(Map.of(SettingsField.THEME, "DARK")), Instant.ofEpochSecond(124)).value();
        when(queries.get(UserId.parse(ID))).thenReturn(profile);
        when(profiles.changeSettings(Caller.workload(CALLER), new IdempotencyKey("wire-theme"), ProfileMessages.toSettingsChange(patch)))
                .thenReturn(changed);

        var certificate = mock(X509Certificate.class);
        when(certificate.getSubjectAlternativeNames()).thenReturn(List.of(List.of(6, CALLER)));
        var session = mock(SSLSession.class);
        when(session.getPeerCertificates()).thenReturn(new Certificate[]{certificate});
        var guard = new WorkloadAuthorizationInterceptor(new WorkloadAccessProperties(
                Set.of(), Set.of(), Set.of(), Set.of(CALLER), Set.of(CALLER)));
        // In-process transport has no TLS. Supply only the peer-certificate attribute
        // so the real authorization interceptor still verifies and authorizes the call.
        ServerInterceptor peer = new ServerInterceptor() {
            @Override public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
                    ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
                var tlsCall = new ForwardingServerCall.SimpleForwardingServerCall<ReqT, RespT>(call) {
                    @Override public io.grpc.Attributes getAttributes() {
                        return super.getAttributes().toBuilder().set(Grpc.TRANSPORT_ATTR_SSL_SESSION, session).build();
                    }
                };
                return guard.interceptCall(tlsCall, headers, next);
            }
        };
        String name = InProcessServerBuilder.generateName();
        var server = InProcessServerBuilder.forName(name).directExecutor().intercept(peer)
                .addService(new UserProfileGrpcService(profiles, queries)).build().start();
        var channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        try {
            var client = UserProfileServiceGrpc.newBlockingStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS);
            var get = GetUserRequest.newBuilder().setUserId(ID).build();
            assertThat(client.getSettings(get)).isEqualTo(ProfileMessages.settingsView(profile));
            var updated = client.patchSettings(patch);
            assertThat(updated).isEqualTo(ProfileMessages.settingsView(changed));
            assertThat(updated.toString()).doesNotContain("private-tax-id", "private-passport");
            assertThatThrownBy(() -> client.getUser(get)).isInstanceOfSatisfying(StatusRuntimeException.class,
                    ex -> assertThat(ex.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED));
            assertThatThrownBy(() -> client.updateSettings(patch)).isInstanceOfSatisfying(StatusRuntimeException.class,
                    ex -> assertThat(ex.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED));
            verify(queries, times(1)).get(UserId.parse(ID));
            verify(profiles, times(1)).changeSettings(Caller.workload(CALLER), new IdempotencyKey("wire-theme"),
                    ProfileMessages.toSettingsChange(patch));
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
            server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private static UserProfile profile(long version) {
        var personal = PersonalData.of(Map.of(FIRST_NAME, "Іван", LAST_NAME, "Іванов", EMAIL, "private@example.test",
                TIN, "private-tax-id", PASSPORT_NUM, "private-passport"), false);
        return UserProfile.restore(UserId.parse(ID), personal, UserSettings.DEFAULTS, "Ivan", "Ivanov", "", version,
                Instant.ofEpochSecond(100), Instant.ofEpochSecond(123));
    }

    private static UpdateSettingsRequest themePatch(String key, long version) {
        return UpdateSettingsRequest.newBuilder().setUserId(ID).setIdempotencyKey(key).setExpectedVersion(version)
                .setSettings(ua.obs.userprofile.api.v1.UserSettings.newBuilder().setTheme("DARK"))
                .setUpdateMask(FieldMask.newBuilder().addPaths("theme")).build();
    }

    private static final class CapturingObserver<T> implements StreamObserver<T> {
        T value;
        Throwable error;
        boolean completed;

        @Override public void onNext(T value) {
            this.value = value;
        }

        @Override public void onError(Throwable error) {
            this.error = error;
        }

        @Override public void onCompleted() {
            completed = true;
        }
    }
}
