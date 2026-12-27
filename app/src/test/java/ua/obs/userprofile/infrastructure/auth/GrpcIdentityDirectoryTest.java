package ua.obs.userprofile.infrastructure.auth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import ua.obs.auth.api.v1.CustomerIdentityServiceGrpc;
import ua.obs.auth.api.v1.GetIdentityStatusRequest;
import ua.obs.auth.api.v1.GetIdentityStatusResponse;
import ua.obs.auth.api.v1.IdentityStatus;
import ua.obs.userprofile.application.DependencyUnavailable;
import ua.obs.userprofile.application.PreconditionFailed;
import ua.obs.userprofile.domain.FailureCode;
import ua.obs.userprofile.domain.UserId;

class GrpcIdentityDirectoryTest {
    @Test void validatesAuthBindingAndFailsClosed() throws Exception {
        var id = UserId.parse("01900000-0000-7000-8000-000000000001");
        var response = new AtomicReference<>(GetIdentityStatusResponse.newBuilder().setUserId(id.toString())
                .setStatus(IdentityStatus.IDENTITY_STATUS_PENDING_ACTIVATION).build());
        var error = new AtomicReference<Status>();
        String name = InProcessServerBuilder.generateName();
        var server = InProcessServerBuilder.forName(name).directExecutor().addService(new CustomerIdentityServiceGrpc.CustomerIdentityServiceImplBase() {
            @Override public void getIdentityStatus(GetIdentityStatusRequest req, StreamObserver<GetIdentityStatusResponse> observer) {
                if (error.get() != null) {
                    observer.onError(error.get().asRuntimeException());
                    return;
                }
                observer.onNext(response.get());
                observer.onCompleted();
            }
        }).build().start();
        var channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        try {
            var directory = new GrpcIdentityDirectory(CustomerIdentityServiceGrpc.newBlockingStub(channel));
            directory.requireProvisionable(id);
            response.set(response.get().toBuilder().setUserId("01900000-0000-7000-8000-000000000002").build());
            failure(() -> directory.requireProvisionable(id), DependencyUnavailable.class, "INVALID_AUTH_RESPONSE");
            response.set(response.get().toBuilder().setUserId(id.toString()).setStatus(IdentityStatus.IDENTITY_STATUS_CLOSED).build());
            failure(() -> directory.requireProvisionable(id), PreconditionFailed.class, "IDENTITY_INACTIVE");
            response.set(response.get().toBuilder().setStatusValue(999).build());
            failure(() -> directory.requireProvisionable(id), DependencyUnavailable.class, "INVALID_AUTH_RESPONSE");
            error.set(Status.NOT_FOUND);
            failure(() -> directory.requireProvisionable(id), PreconditionFailed.class, "IDENTITY_REQUIRED");
            error.set(Status.UNAVAILABLE);
            failure(() -> directory.requireProvisionable(id), DependencyUnavailable.class, "AUTH_UNAVAILABLE");
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }
    }

    private static void failure(Runnable action, Class<? extends RuntimeException> type, String code) {
        assertThatThrownBy(action::run).isInstanceOf(type).extracting(error -> ((FailureCode) error).code()).isEqualTo(code);
    }
}
