package ua.obs.userprofile.infrastructure.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import ua.obs.userprofile.application.Caller;
import ua.obs.userprofile.application.IdempotencyKey;
import ua.obs.userprofile.application.MutationCommand;
import ua.obs.userprofile.application.MutationLog;
import ua.obs.userprofile.application.RequestFingerprint;
import ua.obs.userprofile.domain.Versioned;

/** Receipts in mutation_requests, keyed by caller and key; the local record of who changed what in audit_records. */
@Repository
class JdbcMutationLog implements MutationLog {
    private final JdbcTemplate jdbc;

    private record StoredReceipt(byte[] digest, byte[] snapshot) implements Receipt {
        @Override public boolean matches(RequestFingerprint fingerprint) {
            return RequestFingerprint.restore(digest).equals(fingerprint);
        }

        @Override public <T> T result(Class<T> type) {
            return ProfileJson.restore(snapshot, type);
        }
    }

    JdbcMutationLog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override public Optional<Receipt> find(Caller caller, IdempotencyKey key) {
        // Serialise identical caller/key requests, including a concurrent first insertion.
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", Object.class, caller.id() + "\n" + key.value());
        return jdbc.query("SELECT request_digest, response FROM user_profile.mutation_requests WHERE caller = ? AND idempotency_key = ?",
                (rs, row) -> (Receipt) new StoredReceipt(rs.getBytes(1), rs.getBytes(2)), caller.id(), key.value()).stream().findFirst();
    }

    @Override public void record(Caller caller, IdempotencyKey key, MutationCommand command, Versioned result, Instant at) {
        jdbc.update("INSERT INTO user_profile.mutation_requests (caller, idempotency_key, request_digest, response, created_at) VALUES (?, ?, ?, ?, ?)",
                caller.id(), key.value(), command.fingerprint().bytes(), ProfileJson.snapshot(result), Timestamp.from(at));
        jdbc.update("INSERT INTO user_profile.audit_records (caller, user_id, operation, version, occurred_at) VALUES (?, ?, ?, ?, ?)",
                caller.id(), command.subject().value(), command.operation(), result.version(), Timestamp.from(at));
    }
}
