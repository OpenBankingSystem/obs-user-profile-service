package ua.obs.userprofile.infrastructure.antifraud;

import com.google.protobuf.InvalidProtocolBufferException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import ua.obs.antifraud.api.v1.RecordSecurityEventRequest;
import ua.obs.antifraud.api.v1.SecurityEventServiceGrpc;

/**
 * Delivers outbox events to anti-fraud at least once: claimed with SKIP LOCKED under a lease, retried with
 * exponential backoff while unavailable, parked as failed when anti-fraud rejects the request itself.
 */
@Component
public class RiskEventDispatcher {
    private static final Logger log = LoggerFactory.getLogger(RiskEventDispatcher.class);
    private static final int BATCH = 50;
    private static final Duration LEASE = Duration.ofMinutes(1);
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(10);
    private static final Duration DELIVERED_RETENTION = Duration.ofDays(7);
    private static final Set<Status.Code> PERMANENT = Set.of(Status.Code.INVALID_ARGUMENT, Status.Code.NOT_FOUND, Status.Code.ALREADY_EXISTS);
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final SecurityEventServiceGrpc.SecurityEventServiceBlockingStub events;
    private final Clock clock;

    private record Claimed(UUID id, byte[] payload, int attempts) { }

    public RiskEventDispatcher(JdbcTemplate jdbc, TransactionTemplate transactions, SecurityEventServiceGrpc.SecurityEventServiceBlockingStub events,
            Clock clock) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.events = events;
        this.clock = clock;
    }

    public int dispatchDue() {
        int delivered = 0;
        for (var event : claim()) {
            Instant now = clock.instant();
            try {
                events.withDeadlineAfter(2, TimeUnit.SECONDS).recordSecurityEvent(RecordSecurityEventRequest.parseFrom(event.payload()));
                jdbc.update("UPDATE user_profile.risk_event_outbox SET delivered_at = ?, last_error = NULL WHERE id = ?", Timestamp.from(now), event.id());
                delivered++;
            } catch (StatusRuntimeException ex) {
                var code = ex.getStatus().getCode();
                if (PERMANENT.contains(code)) {
                    log.warn("Anti-fraud rejected risk event {} ({}): parked as failed", event.id(), code);
                    jdbc.update("UPDATE user_profile.risk_event_outbox SET failed_at = ?, last_error = ? WHERE id = ?", Timestamp.from(now),
                            code.name(), event.id());
                } else {
                    long seconds = Math.min(MAX_BACKOFF.toSeconds(), 1L << Math.min(event.attempts(), 20));
                    jdbc.update("UPDATE user_profile.risk_event_outbox SET next_attempt_at = ?, last_error = ? WHERE id = ?",
                            Timestamp.from(now.plusSeconds(seconds)), code.name(), event.id());
                }
            } catch (InvalidProtocolBufferException ex) {
                jdbc.update("UPDATE user_profile.risk_event_outbox SET failed_at = ?, last_error = 'UNREADABLE_PAYLOAD' WHERE id = ?",
                        Timestamp.from(now), event.id());
            }
        }
        jdbc.update("DELETE FROM user_profile.risk_event_outbox WHERE id IN (SELECT id FROM user_profile.risk_event_outbox WHERE delivered_at < ? LIMIT 500)",
                Timestamp.from(clock.instant().minus(DELIVERED_RETENTION)));
        return delivered;
    }

    private List<Claimed> claim() {
        return transactions.execute(status -> {
            Instant now = clock.instant();
            var due = jdbc.query("""
                    SELECT id, payload, attempts FROM user_profile.risk_event_outbox
                     WHERE delivered_at IS NULL AND failed_at IS NULL AND next_attempt_at <= ?
                     ORDER BY next_attempt_at LIMIT ? FOR UPDATE SKIP LOCKED
                    """, (rs, row) -> new Claimed(rs.getObject("id", UUID.class), rs.getBytes("payload"), rs.getInt("attempts") + 1),
                    Timestamp.from(now), BATCH);
            for (var event : due) {
                jdbc.update("UPDATE user_profile.risk_event_outbox SET attempts = ?, next_attempt_at = ? WHERE id = ?", event.attempts(),
                        Timestamp.from(now.plus(LEASE)), event.id());
            }
            return due;
        });
    }
}
