package ua.obs.userprofile.audit;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;
import ua.obs.audit.api.v1.AuditActorType;
import ua.obs.audit.api.v1.AuditChannel;

/** Attribution from an authenticated principal, verified workload, or an explicit job. */
public record AuditContext(AuditActorType actorType, String actorId, AuditChannel channel,
        UUID clientId, UUID profileId, String sessionId, String authMethod, String ipAddress,
        String deviceId, String traceId) {
    private static final SecureRandom RANDOM = new SecureRandom();

    public static AuditContext customer(UUID user, UUID profile, UUID client, UUID session, String channel) {
        return new AuditContext(AuditActorType.AUDIT_ACTOR_TYPE_CUSTOMER_USER, user.toString(), channel(channel),
                client, profile, session == null ? null : session.toString(), null, null, null, null);
    }
    public static AuditContext employee(UUID employee, UUID session) {
        return new AuditContext(AuditActorType.AUDIT_ACTOR_TYPE_EMPLOYEE, employee.toString(),
                AuditChannel.AUDIT_CHANNEL_BACKOFFICE, null, null, session == null ? null : session.toString(), null, null, null, null);
    }
    public static AuditContext workload(String spiffe) {
        return new AuditContext(AuditActorType.AUDIT_ACTOR_TYPE_WORKLOAD, spiffe, AuditChannel.AUDIT_CHANNEL_API,
                null, null, null, null, null, null, null);
    }
    public static AuditContext system(String job) {
        return new AuditContext(AuditActorType.AUDIT_ACTOR_TYPE_SYSTEM, job, AuditChannel.AUDIT_CHANNEL_SYSTEM,
                null, null, null, null, null, null, null);
    }
    public static AuditContext anonymous(String channel) {
        return new AuditContext(AuditActorType.AUDIT_ACTOR_TYPE_ANONYMOUS, newId().toString(), channel(channel),
                null, null, null, null, null, null, null);
    }
    /** Only for legacy caller strings ALREADY authenticated by the calling adapter. */
    public static AuditContext trustedCaller(String caller) {
        if (caller == null) throw new IllegalArgumentException("AUDIT_CALLER_REQUIRED");
        if (caller.startsWith("spiffe://")) return workload(caller);
        if (caller.startsWith("http:bank:")) return employee(UUID.fromString(caller.substring(10)), null);
        if (caller.startsWith("http:client:")) return customer(UUID.fromString(caller.substring(12)), null, null, null, "WEB");
        if (caller.startsWith("user:")) {
            String[] parts = caller.substring(5).split(":", -1);
            if (parts.length < 1 || parts.length > 2) throw new IllegalArgumentException("AUDIT_INVALID_CALLER");
            return customer(UUID.fromString(parts[0]), parts.length == 2 ? UUID.fromString(parts[1]) : null, null, null, "WEB");
        }
        if (caller.length() == 36) return customer(UUID.fromString(caller), null, null, null, "API");
        throw new IllegalArgumentException("AUDIT_INVALID_CALLER");
    }
    public AuditContext withClient(UUID client) {
        return new AuditContext(actorType, actorId, channel, client, profileId, sessionId, authMethod, ipAddress, deviceId, traceId);
    }
    public AuditContext withSession(String session) {
        return new AuditContext(actorType, actorId, channel, clientId, profileId, session, authMethod, ipAddress, deviceId, traceId);
    }
    public AuditContext withAuthMethod(String method) {
        return new AuditContext(actorType, actorId, channel, clientId, profileId, sessionId, method, ipAddress, deviceId, traceId);
    }
    public AuditContext withIpAddress(String address) {
        return new AuditContext(actorType, actorId, channel, clientId, profileId, sessionId, authMethod, address, deviceId, traceId);
    }
    public static UUID newId() {
        return new UUID((Instant.now().toEpochMilli() << 16) | 0x7000L | RANDOM.nextInt(4096),
                (RANDOM.nextLong() & 0x3fffffffffffffffL) | 0x8000000000000000L);
    }
    private static AuditChannel channel(String value) {
        return AuditChannel.valueOf(value.startsWith("AUDIT_CHANNEL_") ? value : "AUDIT_CHANNEL_" + value);
    }
}
