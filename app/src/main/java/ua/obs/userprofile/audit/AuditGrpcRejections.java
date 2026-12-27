package ua.obs.userprofile.audit;

import io.grpc.*;
import java.security.cert.X509Certificate;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.core.annotation.Order;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

/** Records mapped mutations rejected before application code, including workload authorization. */
@Component
@GlobalServerInterceptor
@Order(-120)
public class AuditGrpcRejections implements ServerInterceptor {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AuditGrpcRejections.class);
    private final AuditTrail trail;
    public AuditGrpcRejections(AuditTrail trail) { this.trail = trail; }
    @Override public <Q, A> ServerCall.Listener<Q> interceptCall(ServerCall<Q, A> call, Metadata headers, ServerCallHandler<Q, A> next) {
        String fullMethod = call.getMethodDescriptor().getFullMethodName();
        String method = fullMethod.substring(fullMethod.lastIndexOf('/') + 1);
        String[] action = switch (method) {
            case "CreateUser" -> new String[] {"USER_PROFILE_CREATED", "CREATE"};
            case "UpdateUser" -> new String[] {"USER_PROFILE_UPDATED", "UPDATE"};
            case "UpdateSettings" -> new String[] {"USER_SETTINGS_UPDATED", "UPDATE"};
            case "PatchSettings" -> new String[] {"USER_SETTINGS_UPDATED", "UPDATE"};
            default -> null;
        };
        if (action == null) return next.startCall(call, headers);
        var recorded = new AtomicBoolean();
        var context = attribution(call);
        ServerCall<Q, A> wrapped = new ForwardingServerCall.SimpleForwardingServerCall<>(call) {
            @Override public void close(Status status, Metadata trailers) {
                boolean denied = switch (status.getCode()) {
                    case UNAUTHENTICATED, PERMISSION_DENIED, INVALID_ARGUMENT, FAILED_PRECONDITION, ALREADY_EXISTS, NOT_FOUND, ABORTED, RESOURCE_EXHAUSTED -> true;
                    default -> false;
                };
                boolean failed = status.getCode() == Status.Code.UNAVAILABLE || status.getCode() == Status.Code.INTERNAL
                        || status.getCode() == Status.Code.UNKNOWN;
                if ((denied || failed) && recorded.compareAndSet(false, true)) {
                    try { trail.failure(context, action[0], action[1], null, null, status.getCode().name(), denied); }
                    catch (RuntimeException error) { LOG.error("Audit rejection could not be persisted for {}", method); }
                }
                super.close(status, trailers);
            }
        };
        return Contexts.interceptCall(Context.current().withValue(AuditAttemptMarker.GRPC, recorded), wrapped, headers, next);
    }
    private static AuditContext attribution(ServerCall<?, ?> call) {
        try {
            var tls = call.getAttributes().get(Grpc.TRANSPORT_ATTR_SSL_SESSION);
            if (tls == null) return AuditContext.anonymous("API");
            var chain = tls.getPeerCertificates();
            if (chain.length == 0 || !(chain[0] instanceof X509Certificate certificate)) return AuditContext.anonymous("API");
            certificate.checkValidity();
            var names = certificate.getSubjectAlternativeNames();
            var identities = new TreeSet<String>();
            if (names != null) for (var san : names) if (san.size() == 2 && Integer.valueOf(6).equals(san.getFirst())
                    && san.get(1) instanceof String value && value.length() <= 200) {
                var uri = java.net.URI.create(value);
                if ("spiffe".equals(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null
                        && uri.getPort() == -1 && uri.getQuery() == null && uri.getFragment() == null
                        && uri.getPath() != null && !uri.getPath().isBlank()) identities.add(value);
            }
            return identities.size() == 1 ? AuditContext.workload(identities.first()) : AuditContext.anonymous("API");
        } catch (Exception invalid) { return AuditContext.anonymous("API"); }
    }
}
