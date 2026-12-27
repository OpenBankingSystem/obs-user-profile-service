package ua.obs.userprofile.application;

import java.util.Objects;
import java.util.UUID;
import ua.obs.userprofile.audit.AttributedCaller;
import ua.obs.userprofile.audit.AuditContext;
import ua.obs.userprofile.domain.UserId;

/** Who invokes a use case: a workload verified by mTLS, or a client whose token Auth resolved. Never read from a payload. */
public sealed interface Caller extends AttributedCaller {
    /** Namespace of idempotency keys and of the local mutation record. Stored with every receipt, so it must stay stable. */
    String id();

    static Workload workload(String spiffe) {
        return new Workload(spiffe);
    }

    /** A trusted workload; it authorized the human it acts for before calling. */
    record Workload(String spiffe) implements Caller {
        public Workload {
            if (spiffe == null || !spiffe.startsWith("spiffe://") || spiffe.length() > 512)
                throw new IllegalArgumentException("Verified workload required");
        }

        @Override public String id() {
            return spiffe;
        }

        @Override public AuditContext auditContext() {
            return AuditContext.workload(spiffe);
        }
    }

    /** The person behind a client token; they may only act on their own profile. */
    record Client(UserId user, UUID session, ClientChannel channel) implements Caller {
        public Client {
            Objects.requireNonNull(user);
            Objects.requireNonNull(session);
            Objects.requireNonNull(channel);
        }

        @Override public String id() {
            return "http:client:" + user;
        }

        @Override public AuditContext auditContext() {
            return AuditContext.customer(user.value(), null, null, session, channel.name());
        }
    }
}
