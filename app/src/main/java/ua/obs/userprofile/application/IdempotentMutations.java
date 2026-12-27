package ua.obs.userprofile.application;

import java.time.Clock;
import java.util.Objects;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;
import ua.obs.userprofile.audit.AuditTrail;
import ua.obs.userprofile.domain.Revision;
import ua.obs.userprofile.domain.Versioned;

/**
 * Runs a mutation once per caller and key, in one transaction with its receipt, its local record and its audit event.
 * Repeating the same request returns the first result even after later changes; a different request under the same
 * key is refused. An unchanged revision is recorded for replay but not audited as a change.
 */
@Component
public class IdempotentMutations {
    private final TransactionOperations transactions;
    private final MutationLog log;
    private final AuditTrail audit;
    private final Clock clock;

    public IdempotentMutations(TransactionOperations transactions, MutationLog log, AuditTrail audit, Clock clock) {
        this.transactions = transactions;
        this.log = log;
        this.audit = audit;
        this.clock = clock;
    }

    public <T extends Versioned> T execute(Caller caller, IdempotencyKey key, MutationCommand command, Class<T> type,
            Supplier<Revision<T>> change) {
        return Objects.requireNonNull(transactions.execute(status -> {
            var receipt = log.find(caller, key);
            if (receipt.isPresent()) {
                if (!receipt.get().matches(command.fingerprint())) throw PreconditionFailed.idempotencyConflict();
                return receipt.get().result(type);
            }
            var revision = change.get();
            T result = revision.value();
            log.record(caller, key, command, result, clock.instant());
            if (revision.changed()) {
                audit.success(caller.auditContext(), command.auditAction(), command.auditOperation(),
                        command.auditResourceType(), command.auditResourceId(), result.version());
            }
            return result;
        }));
    }
}
