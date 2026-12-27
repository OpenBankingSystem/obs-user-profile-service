package ua.obs.userprofile.infrastructure.auth;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import ua.obs.auth.api.v1.AccessContextServiceGrpc;
import ua.obs.auth.api.v1.ResolveAccessContextRequest;
import ua.obs.auth.api.v1.ResolveAccessContextResponse;
import ua.obs.userprofile.application.AuthenticationRejected;
import ua.obs.userprofile.application.Caller;
import ua.obs.userprofile.application.ClientAuthentication;
import ua.obs.userprofile.application.ClientChannel;
import ua.obs.userprofile.application.DependencyUnavailable;
import ua.obs.userprofile.domain.CanonicalUuid;
import ua.obs.userprofile.domain.UserId;

/**
 * Auth checks the JWT and that its session is still live, for the fixed audience of this API. A corporate-context
 * token or a stale or malformed answer is refused, so this service never acts on an unverified person.
 */
@Component
class GrpcClientAuthentication implements ClientAuthentication {
    private static final String AUDIENCE = "obs-client-profiles";
    private final AccessContextServiceGrpc.AccessContextServiceBlockingStub auth;
    private final Clock clock;

    GrpcClientAuthentication(AccessContextServiceGrpc.AccessContextServiceBlockingStub auth, Clock clock) {
        this.auth = auth;
        this.clock = clock;
    }

    @Override public Caller.Client authenticate(String accessToken, ClientChannel channel) {
        ResolveAccessContextResponse result;
        try {
            result = auth.withDeadlineAfter(1500, TimeUnit.MILLISECONDS).resolveAccessContext(
                    ResolveAccessContextRequest.newBuilder().setAccessToken(accessToken).setExpectedAudience(AUDIENCE).build());
        } catch (StatusRuntimeException ex) {
            if (ex.getStatus().getCode() == Status.Code.UNAUTHENTICATED) throw new AuthenticationRejected();
            // PERMISSION_DENIED means this workload is missing from Auth's allowlist: a deployment fault, not the client's.
            throw new DependencyUnavailable("AUTH_UNAVAILABLE");
        }
        try {
            var user = UserId.parse(result.getUserId());
            UUID session = CanonicalUuid.parse(result.getSessionId());
            if (session.version() != 7 || !result.getProfileId().isEmpty() || !result.getLegalEntityId().isEmpty()
                    || result.getAssurancePolicy().isBlank() || !result.hasEvaluatedAt()) throw new IllegalArgumentException();
            var evaluated = result.getEvaluatedAt();
            if (evaluated.getSeconds() < -62135596800L || evaluated.getSeconds() > 253402300799L
                    || evaluated.getNanos() < 0 || evaluated.getNanos() > 999999999) throw new IllegalArgumentException();
            Instant time = Instant.ofEpochSecond(evaluated.getSeconds(), evaluated.getNanos());
            Instant now = clock.instant();
            if (time.isAfter(now.plusSeconds(5)) || time.isBefore(now.minusSeconds(30))) throw new IllegalArgumentException();
            return new Caller.Client(user, session, channel);
        } catch (RuntimeException ex) {
            throw new DependencyUnavailable("INVALID_AUTH_RESPONSE");
        }
    }
}
