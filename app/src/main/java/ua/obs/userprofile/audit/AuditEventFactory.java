package ua.obs.userprofile.audit;

import com.google.protobuf.Timestamp;
import com.google.protobuf.util.JsonFormat;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ua.obs.audit.api.v1.*;

/** Builds only technical metadata; never serializes business arguments or exception text. */
@Component
public class AuditEventFactory {
    public record Serialized(UUID eventId, String key, String payload) {}
    private final String source;
    public AuditEventFactory(@Value("${spring.application.name:obs-user-profile-service}") String source) {
        require(source != null && source.matches("[a-z][a-z0-9-]{1,63}"), "INVALID_SOURCE");
        this.source = source;
    }
    public Serialized create(AuditContext context, String action, String operation, String resourceType,
            String resourceId, Long revision, String outcome, String reason) {
        require(context != null, "INVALID_ACTOR");
        require(action != null && action.matches("[A-Z][A-Z0-9_]{2,63}"), "INVALID_ACTION");
        AuditOperation op = AuditOperation.valueOf("AUDIT_OPERATION_" + operation);
        AuditOutcome result = AuditOutcome.valueOf("AUDIT_OUTCOME_" + outcome);
        require(op != AuditOperation.AUDIT_OPERATION_UNSPECIFIED && result != AuditOutcome.AUDIT_OUTCOME_UNSPECIFIED, "INVALID_OPERATION_OUTCOME");
        validateContext(context);
        boolean success = result == AuditOutcome.AUDIT_OUTCOME_SUCCESS;
        require(success ? reason == null : upper(reason), "INVALID_REASON_CODE");
        if (success && op == AuditOperation.AUDIT_OPERATION_LOGIN)
            require(context.authMethod() != null && context.actorType() != AuditActorType.AUDIT_ACTOR_TYPE_ANONYMOUS, "MISSING_AUTH_METHOD");
        UUID id = AuditContext.newId();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var actor = AuditActor.newBuilder().setType(context.actorType()).setId(context.actorId());
        if (context.profileId() != null) actor.setProfileId(context.profileId().toString());
        var access = AuditAccess.newBuilder().setChannel(context.channel());
        if (context.sessionId() != null) access.setSessionId(context.sessionId());
        if (context.authMethod() != null) access.setAuthMethod(context.authMethod());
        if (context.ipAddress() != null) access.setIpAddress(InetAddress.ofLiteral(context.ipAddress()).getHostAddress());
        if (context.deviceId() != null) access.setDeviceId(context.deviceId());
        var event = AuditEvent.newBuilder().setSchemaVersion(1).setEventId(id.toString())
                .setOccurredAt(Timestamp.newBuilder().setSeconds(now.getEpochSecond()).setNanos(now.getNano()))
                .setSource(source).setAction(action).setOperation(op).setOutcome(result).setActor(actor).setAccess(access);
        if (reason != null) event.setReasonCode(reason);
        if (context.clientId() != null) event.setClientId(context.clientId().toString());
        if (context.traceId() != null) event.setTraceId(context.traceId());
        if (resourceId != null) {
            require(upper(resourceType), "INVALID_RESOURCE_TYPE");
            require(!resourceId.isBlank() && resourceId.length() <= 128
                    && resourceId.codePoints().noneMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c)), "INVALID_RESOURCE_ID");
            require(revision == null || revision >= 0, "INVALID_RESOURCE_REVISION");
            var resource = AuditResource.newBuilder().setType(resourceType).setId(resourceId);
            if (revision != null) resource.setRevision(revision);
            event.setResource(resource);
        }
        try {
            String json = JsonFormat.printer().omittingInsignificantWhitespace().print(event.build());
            require(json.getBytes(StandardCharsets.UTF_8).length <= 65536, "RECORD_TOO_LARGE");
            return new Serialized(id, context.clientId() == null ? context.actorId() : context.clientId().toString(), json);
        } catch (com.google.protobuf.InvalidProtocolBufferException failure) {
            throw new IllegalStateException("AUDIT_SERIALIZATION_FAILED", failure);
        }
    }
    private static void validateContext(AuditContext c) {
        require(c.actorType() != null && c.channel() != null && c.channel() != AuditChannel.AUDIT_CHANNEL_UNSPECIFIED
                && c.channel() != AuditChannel.UNRECOGNIZED, "MISSING_CHANNEL");
        switch (c.actorType()) {
            case AUDIT_ACTOR_TYPE_CUSTOMER_USER, AUDIT_ACTOR_TYPE_EMPLOYEE -> require(uuid(c.actorId()), "INVALID_ACTOR");
            case AUDIT_ACTOR_TYPE_ANONYMOUS -> require(uuid(c.actorId()) && UUID.fromString(c.actorId()).version() == 7, "INVALID_ACTOR");
            case AUDIT_ACTOR_TYPE_SYSTEM -> require(c.actorId() != null && c.actorId().matches("[a-z][a-z0-9-]{1,63}"), "INVALID_ACTOR");
            case AUDIT_ACTOR_TYPE_WORKLOAD -> {
                require(c.actorId() != null && c.actorId().length() <= 200, "INVALID_ACTOR");
                URI uri = URI.create(c.actorId());
                require("spiffe".equals(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null
                        && uri.getPort() == -1 && uri.getQuery() == null && uri.getFragment() == null
                        && uri.getPath() != null && !uri.getPath().isBlank(), "INVALID_ACTOR");
            }
            default -> throw new IllegalArgumentException("AUDIT_INVALID_ACTOR");
        }
        require(c.profileId() == null || (c.actorType() == AuditActorType.AUDIT_ACTOR_TYPE_CUSTOMER_USER && c.profileId().variant() == 2), "INVALID_ACTOR_PROFILE");
        require(c.clientId() == null || c.clientId().variant() == 2, "INVALID_CLIENT_ID");
        require(c.sessionId() == null || opaque(c.sessionId(), 64), "INVALID_SESSION_ID");
        require(c.deviceId() == null || opaque(c.deviceId(), 128), "INVALID_DEVICE_ID");
        require(c.authMethod() == null || c.authMethod().matches("[A-Z][A-Z0-9_]{1,31}"), "INVALID_AUTH_METHOD");
        require(c.traceId() == null || (c.traceId().matches("[0-9a-f]{32}") && !c.traceId().equals("0".repeat(32))), "INVALID_TRACE_ID");
        if (c.ipAddress() != null) {
            require(c.ipAddress().length() <= 45 && !c.ipAddress().contains("%"), "INVALID_IP_ADDRESS");
            InetAddress.ofLiteral(c.ipAddress());
        }
    }
    private static boolean uuid(String s) {
        try { return s != null && s.length() == 36 && UUID.fromString(s).variant() == 2 && UUID.fromString(s).toString().equals(s); }
        catch (IllegalArgumentException failure) { return false; }
    }
    private static boolean upper(String s) { return s != null && s.matches("[A-Z][A-Z0-9_]{1,63}"); }
    private static boolean opaque(String s, int maximum) { return !s.isEmpty() && s.length() <= maximum && s.matches("[A-Za-z0-9._:-]+"); }
    private static void require(boolean condition, String code) { if (!condition) throw new IllegalArgumentException("AUDIT_" + code); }
}
