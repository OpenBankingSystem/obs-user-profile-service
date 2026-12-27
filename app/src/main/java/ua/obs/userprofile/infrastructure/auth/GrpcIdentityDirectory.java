package ua.obs.userprofile.infrastructure.auth;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import ua.obs.auth.api.v1.CustomerIdentityServiceGrpc;
import ua.obs.auth.api.v1.GetIdentityStatusRequest;
import ua.obs.auth.api.v1.GetIdentityStatusResponse;
import ua.obs.auth.api.v1.IdentityStatus;
import ua.obs.userprofile.application.DependencyUnavailable;
import ua.obs.userprofile.application.IdentityDirectory;
import ua.obs.userprofile.application.PreconditionFailed;
import ua.obs.userprofile.domain.UserId;

/** Fails closed: an unavailable Auth or an answer about another ID never lets a profile be added. */
@Component
public class GrpcIdentityDirectory implements IdentityDirectory {
    private final CustomerIdentityServiceGrpc.CustomerIdentityServiceBlockingStub auth;

    public GrpcIdentityDirectory(CustomerIdentityServiceGrpc.CustomerIdentityServiceBlockingStub auth) {
        this.auth = auth;
    }

    @Override public void requireProvisionable(UserId user) {
        GetIdentityStatusResponse response;
        try {
            response = auth.withDeadlineAfter(1500, TimeUnit.MILLISECONDS)
                    .getIdentityStatus(GetIdentityStatusRequest.newBuilder().setUserId(user.toString()).build());
        } catch (StatusRuntimeException ex) {
            if (ex.getStatus().getCode() == Status.Code.NOT_FOUND) throw PreconditionFailed.identityRequired();
            throw new DependencyUnavailable("AUTH_UNAVAILABLE");
        }
        if (!user.toString().equals(response.getUserId()) || response.getStatus() == IdentityStatus.IDENTITY_STATUS_UNSPECIFIED
                || response.getStatus() == IdentityStatus.UNRECOGNIZED) throw new DependencyUnavailable("INVALID_AUTH_RESPONSE");
        if (response.getStatus() != IdentityStatus.IDENTITY_STATUS_ACTIVE
                && response.getStatus() != IdentityStatus.IDENTITY_STATUS_PENDING_ACTIVATION) throw PreconditionFailed.identityInactive();
    }
}
