package ua.obs.userprofile.interfaces.messaging;

import com.google.protobuf.InvalidProtocolBufferException;
import io.grpc.Status;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Component;
import ua.obs.messaging.MessageHandler;
import ua.obs.messaging.MessageResult;
import ua.obs.messaging.MessagingConfiguration;
import ua.obs.messaging.ReliableMessage;
import ua.obs.userprofile.api.v1.CreateUserRequest;
import ua.obs.userprofile.application.Caller;
import ua.obs.userprofile.application.ManageProfiles;
import ua.obs.userprofile.interfaces.grpc.GrpcErrors;
import ua.obs.userprofile.interfaces.grpc.ProfileMessages;
import ua.obs.userprofile.interfaces.grpc.WorkloadAccessProperties;

/**
 * Onboarding participant: PROFILE_CREATE commands from Kafka run the same use case as CreateUser. The trusted producer
 * maps to a locally configured workload, never to anything in the payload. Known refusals are durable REJECTED replies;
 * everything else is retried.
 */
@Component
@Import(MessagingConfiguration.class)
@ConditionalOnProperty(name = "obs.messaging.enabled", havingValue = "true")
public class OnboardingCommandHandler implements MessageHandler {
    private final ManageProfiles profiles;
    private final WorkloadAccessProperties permissions;
    private final Caller.Workload caller;

    public OnboardingCommandHandler(ManageProfiles profiles, WorkloadAccessProperties permissions,
            @Value("${profile-onboarding.caller:}") String caller) {
        if (!spiffe(caller)) throw new IllegalArgumentException("PROFILE_ONBOARDING_CALLER_REQUIRED");
        this.profiles = profiles;
        this.permissions = permissions;
        this.caller = Caller.workload(caller);
    }

    @Override public MessageResult handle(ReliableMessage message, byte[] body) {
        if (!"onboarding".equals(message.source()) || !"profile".equals(message.target()) || !"COMMAND".equals(message.outcome()))
            return MessageResult.rejected("COMMAND_ROUTE_DENIED");
        if (!"PROFILE_CREATE".equals(message.operation())) return MessageResult.rejected("COMMAND_OPERATION_UNSUPPORTED");
        if (!permissions.creators().contains(caller.spiffe())) return MessageResult.rejected("WORKLOAD_ACCESS_DENIED");
        try {
            var request = CreateUserRequest.parseFrom(body);
            if (!message.commandId().equals(request.getIdempotencyKey())) return MessageResult.rejected("IDEMPOTENCY_KEY_MISMATCH");
            var profile = profiles.create(caller, ProfileMessages.key(request.getIdempotencyKey()), ProfileMessages.toCreate(request));
            return MessageResult.success(ProfileMessages.toMessage(profile).toByteArray());
        } catch (InvalidProtocolBufferException ex) {
            return MessageResult.rejected("COMMAND_PAYLOAD_INVALID");
        } catch (RuntimeException ex) {
            var code = GrpcErrors.translate(ex).getStatus().getCode();
            if (permanent(code)) return MessageResult.rejected("PROFILE_" + code.name());
            throw new IllegalStateException("PROFILE_COMMAND_RETRY");
        }
    }

    private static boolean spiffe(String caller) {
        try {
            var uri = java.net.URI.create(caller);
            return caller.length() <= 512 && "spiffe".equals(uri.getScheme()) && uri.getHost() != null
                    && uri.getUserInfo() == null && uri.getPort() == -1 && uri.getQuery() == null && uri.getFragment() == null;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static boolean permanent(Status.Code code) {
        return switch (code) {
            case INVALID_ARGUMENT, FAILED_PRECONDITION, NOT_FOUND, ALREADY_EXISTS, PERMISSION_DENIED, UNAUTHENTICATED, OUT_OF_RANGE,
                    UNIMPLEMENTED -> true;
            default -> false;
        };
    }
}
