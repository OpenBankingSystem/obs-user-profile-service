package ua.obs.userprofile.infrastructure.antifraud;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.stereotype.Component;
import ua.obs.antifraud.api.v1.RecordSecurityEventRequest;
import ua.obs.antifraud.api.v1.SecurityEventType;
import ua.obs.userprofile.application.RiskEvents;
import ua.obs.userprofile.domain.profile.ContactChanged;

/** Writes the anti-fraud request to risk_event_outbox in the profile transaction; {@link RiskEventDispatcher} delivers it. */
@Component
class OutboxRiskEvents implements RiskEvents {
    private final JdbcAggregateOperations rows;
    private final SecureRandom random = new SecureRandom();

    OutboxRiskEvents(JdbcAggregateOperations rows) {
        this.rows = rows;
    }

    @Override public void contactChanged(ContactChanged event) {
        Instant now = event.occurredAt().truncatedTo(ChronoUnit.MICROS);
        UUID id = uuid7(now);
        var request = RecordSecurityEventRequest.newBuilder().setEventId(id.toString()).setUserId(event.user().toString())
                .setType(SecurityEventType.SECURITY_EVENT_TYPE_CONTACT_CHANGED)
                .setOccurredAt(com.google.protobuf.Timestamp.newBuilder().setSeconds(now.getEpochSecond()).setNanos(now.getNano()));
        if (event.newPhone() != null) request.setNewPhone(event.newPhone());
        rows.insert(new Row(id, request.build().toByteArray(), now, now));
    }

    /** Anti-fraud requires producer event IDs to be UUIDv7. */
    private UUID uuid7(Instant now) {
        long most = (now.toEpochMilli() << 16) | 0x7000L | (random.nextLong() & 0xfffL);
        long least = (random.nextLong() & 0x3fffffffffffffffL) | 0x8000000000000000L;
        return new UUID(most, least);
    }

    /** Columns set on enqueue; delivery bookkeeping keeps its defaults until {@link RiskEventDispatcher} claims the row. */
    @Table(schema = "user_profile", value = "risk_event_outbox")
    record Row(@Id UUID id, byte[] payload, Instant createdAt, Instant nextAttemptAt) { }
}
