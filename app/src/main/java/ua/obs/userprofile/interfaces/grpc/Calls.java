package ua.obs.userprofile.interfaces.grpc;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.util.function.Function;
import ua.obs.userprofile.application.Caller;

/** Unary call plumbing: the verified workload in, one response or one translated error out. */
final class Calls {
    private Calls() { }

    static <T> void respond(StreamObserver<T> observer, Function<Caller.Workload, T> operation) {
        T result;
        try {
            String workload = WorkloadAuthorizationInterceptor.CALLER.get();
            if (workload == null) throw GrpcErrors.failure(Status.UNAUTHENTICATED, "WORKLOAD_REQUIRED", "Verified workload required");
            result = operation.apply(Caller.workload(workload));
        } catch (RuntimeException ex) {
            observer.onError(GrpcErrors.translate(ex));
            return;
        }
        observer.onNext(result);
        observer.onCompleted();
    }
}
