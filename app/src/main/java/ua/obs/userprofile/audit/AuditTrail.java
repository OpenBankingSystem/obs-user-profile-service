package ua.obs.userprofile.audit;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ua.obs.messaging.AuditOutboxStore;

/** Success is always appended inside the owner transaction, never after commit. */
@Component
public class AuditTrail {
    private final AuditEventFactory events;
    private final AuditOutboxStore outbox;
    public AuditTrail(AuditEventFactory events, AuditOutboxStore outbox) { this.events = events; this.outbox = outbox; }
    public void success(AuditContext context, String action, String operation, String resourceType, String resourceId, Long revision) {
        outcome(context, action, operation, resourceType, resourceId, revision, "SUCCESS", null);
    }
    public void outcome(AuditContext context, String action, String operation, String resourceType, String resourceId,
            Long revision, String outcome, String reason) {
        AuditEventFactory.Serialized serialized = events.create(context, action, operation, resourceType, resourceId, revision, outcome, reason);
        outbox.append(serialized.eventId(), serialized.key(), serialized.payload());
        AuditAttemptMarker.afterCommit();
    }
    public void failure(AuditContext context, String action, String operation, String resourceType, String resourceId,
            String reason, boolean denied) {
        Runnable record = () -> outbox.independently(() -> outcome(context, action, operation, resourceType,
                resourceId, null, denied ? "DENIED" : "FAILED", reason));
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            if (!TransactionSynchronizationManager.isSynchronizationActive())
                throw new IllegalStateException("AUDIT_FAILURE_REQUIRES_TRANSACTION_COMPLETION");
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    // UNKNOWN may have committed the success event: never invent a contradictory FAILED.
                    if (status == STATUS_ROLLED_BACK) record.run();
                }
            });
        } else record.run();
    }
}
