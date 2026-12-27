package ua.obs.userprofile.interfaces.grpc;

import com.google.protobuf.Any;
import com.google.rpc.ErrorInfo;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.protobuf.StatusProto;
import org.springframework.dao.DataAccessException;
import ua.obs.userprofile.application.DependencyUnavailable;
import ua.obs.userprofile.application.PreconditionFailed;
import ua.obs.userprofile.domain.AlreadyExists;
import ua.obs.userprofile.domain.InvalidValue;
import ua.obs.userprofile.domain.NotFound;
import ua.obs.userprofile.domain.VersionConflict;

/** Status plus an ErrorInfo reason under domain obs.userprofile.v1. Messages never repeat request content. */
public final class GrpcErrors {
    private GrpcErrors() { }

    public static StatusRuntimeException failure(Status status, String reason, String message) {
        var details = ErrorInfo.newBuilder().setDomain("obs.userprofile.v1").setReason(reason).build();
        return StatusProto.toStatusRuntimeException(com.google.rpc.Status.newBuilder()
                .setCode(status.getCode().value()).setMessage(message).addDetails(Any.pack(details)).build());
    }

    /** An unexpected failure reveals nothing beyond a generic reason. */
    public static StatusRuntimeException translate(RuntimeException error) {
        return switch (error) {
            case StatusRuntimeException grpc -> grpc;
            case InvalidValue invalid -> failure(Status.INVALID_ARGUMENT, invalid.code(), "Invalid field");
            case NotFound missing -> failure(Status.NOT_FOUND, missing.code(), "Not found");
            case AlreadyExists exists -> failure(Status.ALREADY_EXISTS, exists.code(), "Already exists");
            case VersionConflict conflict -> failure(Status.ABORTED, conflict.code(), "Changed concurrently; reload before retrying");
            case PreconditionFailed refused -> failure(Status.FAILED_PRECONDITION, refused.code(), "Precondition failed");
            case DependencyUnavailable unavailable -> failure(Status.UNAVAILABLE, unavailable.code(), "Dependency unavailable");
            case DataAccessException store -> failure(Status.UNAVAILABLE, "STORE_UNAVAILABLE", "Profile store unavailable");
            default -> failure(Status.INTERNAL, "PROFILE_OPERATION_FAILED", "Profile operation failed");
        };
    }
}
