package ua.obs.userprofile.audit;

import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Scoped deduplication between business rejection advice and transport rejection fallbacks. */
public final class AuditAttemptMarker {
    static final String UNCERTAIN = "obs.audit.uncertain-completion";
    static final String RECORDED = "obs.audit.rejection-recorded";
    public static final String ATTRIBUTION = "obs.audit.verified-attribution";
    static final io.grpc.Context.Key<AtomicBoolean> GRPC = io.grpc.Context.key("audit-rejection-recorded");
    private AuditAttemptMarker() { }
    public static void mark() {
        var recorded = GRPC.get(); if (recorded != null) recorded.set(true);
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request)
            request.getRequest().setAttribute(RECORDED, Boolean.TRUE);
    }
    /** A rolled-back success insert must not suppress a later transport rejection. */
    public static void afterCommit() {
        var grpc = GRPC.get();
        var attributes = RequestContextHolder.getRequestAttributes();
        var request = attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) return;
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override public void afterCompletion(int status) {
                        if (status == STATUS_COMMITTED) {
                            if (grpc != null) grpc.set(true);
                            if (request != null) request.setAttribute(RECORDED, Boolean.TRUE);
                        }
                    }
                });
    }
    public static void uncertainCompletion() {
        var grpc = GRPC.get(); if (grpc != null) grpc.set(true);
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request)
            request.getRequest().setAttribute(UNCERTAIN, Boolean.TRUE);
    }
    public static void verified(AuditContext context) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request)
            request.getRequest().setAttribute(ATTRIBUTION, context);
    }
}
