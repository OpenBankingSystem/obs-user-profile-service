package ua.obs.userprofile.interfaces.grpc;

import io.grpc.*;
import java.security.cert.X509Certificate;
import java.util.HashSet;
import java.util.Set;
import javax.net.ssl.SSLSession;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import ua.obs.userprofile.api.v1.UserProfileServiceGrpc;

/** mTLS identity is the only principal; each RPC has its own allowlist, and an unknown RPC is denied. */
@Component
@GlobalServerInterceptor
@Order(-100)
public class WorkloadAuthorizationInterceptor implements ServerInterceptor {
    public static final Context.Key<String> CALLER = Context.key("verified-workload");
    private final WorkloadAccessProperties access;

    public WorkloadAuthorizationInterceptor(WorkloadAccessProperties access) {
        this.access = access;
    }

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(ServerCall<ReqT, RespT> call,
            Metadata headers, ServerCallHandler<ReqT, RespT> next) {
        var identity = peerIdentity(call.getAttributes().get(Grpc.TRANSPORT_ATTR_SSL_SESSION));
        if (identity == null) {
            var error = GrpcErrors.failure(Status.UNAUTHENTICATED, "WORKLOAD_REQUIRED", "Verified workload certificate required");
            call.close(error.getStatus(), error.getTrailers());
            return new ServerCall.Listener<>() { };
        }
        if (!isAllowed(identity, call.getMethodDescriptor().getFullMethodName())) {
            var error = GrpcErrors.failure(Status.PERMISSION_DENIED, "WORKLOAD_ACCESS_DENIED", "Workload cannot invoke this method");
            call.close(error.getStatus(), error.getTrailers());
            return new ServerCall.Listener<>() { };
        }
        return Contexts.interceptCall(Context.current().withValue(CALLER, identity), call, headers, next);
    }

    public boolean isAllowed(String caller, String method) {
        String service = UserProfileServiceGrpc.SERVICE_NAME + "/";
        Set<String> allowed = switch (method) {
            case String m when m.equals(service + "CreateUser") -> access.creators();
            case String m when m.equals(service + "GetUser") || m.equals(service + "ListUsers") -> access.readers();
            case String m when m.equals(service + "UpdateUser") -> access.editors();
            case String m when m.equals(service + "UpdateSettings") ->
                    access.readers().contains(caller) ? access.settingsEditors() : Set.of();
            case String m when m.equals(service + "GetSettings") -> access.settingsReaders();
            case String m when m.equals(service + "PatchSettings") -> access.settingsEditors();
            default -> Set.of();
        };
        return !caller.isBlank() && allowed.contains(caller);
    }

    static String peerIdentity(SSLSession session) {
        if (session == null) {
            return null;
        }
        try {
            var chain = session.getPeerCertificates();
            if (chain.length == 0 || !(chain[0] instanceof X509Certificate certificate)) {
                return null;
            }
            certificate.checkValidity();
            var sans = certificate.getSubjectAlternativeNames();
            if (sans == null) {
                return null;
            }
            Set<String> identities = new HashSet<>();
            for (var san : sans) {
                if (san.size() == 2 && Integer.valueOf(6).equals(san.getFirst())
                        && san.get(1) instanceof String uri && uri.startsWith("spiffe://") && uri.length() <= 512) {
                    identities.add(uri);
                }
            }
            // Reject ambiguous workload certificates rather than choose a principal.
            return identities.size() == 1 ? identities.iterator().next() : null;
        } catch (Exception ex) {
            return null;
        }
    }
}
