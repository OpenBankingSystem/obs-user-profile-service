package ua.obs.userprofile.application;

import java.time.Instant;
import java.util.Optional;
import ua.obs.userprofile.domain.Versioned;

/** Idempotency receipts and the local mutation record, both written in the business transaction. */
public interface MutationLog {
    /** Serialises requests with the same caller and key until the transaction ends, then returns the earlier receipt. */
    Optional<Receipt> find(Caller caller, IdempotencyKey key);

    void record(Caller caller, IdempotencyKey key, MutationCommand command, Versioned result, Instant at);

    interface Receipt {
        boolean matches(RequestFingerprint fingerprint);

        /** The result of the earlier request exactly as it was returned then, even if the aggregate changed since. */
        <T> T result(Class<T> type);
    }
}
