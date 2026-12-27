package ua.obs.userprofile.audit;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.HeuristicCompletionException;
import org.springframework.transaction.TransactionSystemException;
import ua.obs.userprofile.domain.FailureCode;
import ua.obs.userprofile.domain.Rejection;

/**
 * Failure boundary outside the transaction of every use case taking (caller, key, command); successes are appended
 * by the use case inside its transaction. A refusal is DENIED, anything else FAILED, and an uncertain commit is never
 * reported as FAILED.
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 40)
public class MutationAuditAspect {
    private final AuditTrail trail;

    public MutationAuditAspect(AuditTrail trail) {
        this.trail = trail;
    }

    @Around("execution(public * ua.obs.userprofile.application..*(..)) && args(caller, *, command)")
    public Object attempt(ProceedingJoinPoint join, AttributedCaller caller, AuditedCommand command) throws Throwable {
        try {
            return join.proceed();
        } catch (RuntimeException error) {
            if (error instanceof TransactionSystemException || error instanceof HeuristicCompletionException) {
                AuditAttemptMarker.uncertainCompletion();
            } else {
                record(caller, command, error);
            }
            throw error;
        }
    }

    private void record(AttributedCaller caller, AuditedCommand command, RuntimeException error) {
        AuditAttemptMarker.mark();
        try {
            trail.failure(caller.auditContext(), command.auditAction(), command.auditOperation(), command.auditResourceType(),
                    command.auditResourceId(), reason(error), error instanceof Rejection);
        } catch (RuntimeException auditError) {
            error.addSuppressed(auditError);
        }
    }

    private static String reason(RuntimeException error) {
        if (error instanceof FailureCode coded) return coded.code();
        if (error instanceof DataAccessException) return "STORE_UNAVAILABLE";
        return "BUSINESS_OPERATION_FAILED";
    }
}
