package ua.obs.userprofile.interfaces.grpc;

import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;
import ua.obs.userprofile.api.v1.CreateUserRequest;
import ua.obs.userprofile.api.v1.GetUserRequest;
import ua.obs.userprofile.api.v1.ListUsersRequest;
import ua.obs.userprofile.api.v1.ListUsersResponse;
import ua.obs.userprofile.api.v1.UpdateSettingsRequest;
import ua.obs.userprofile.api.v1.UpdateUserRequest;
import ua.obs.userprofile.api.v1.UserProfile;
import ua.obs.userprofile.api.v1.UserProfileServiceGrpc;
import ua.obs.userprofile.api.v1.UserSettingsView;
import ua.obs.userprofile.application.ManageProfiles;
import ua.obs.userprofile.application.ProfileQueries;
import ua.obs.userprofile.domain.UserId;

/** Privileged internal API for trusted administration and onboarding workloads, which authorize the human first. */
@Service
public class UserProfileGrpcService extends UserProfileServiceGrpc.UserProfileServiceImplBase {
    private final ManageProfiles profiles;
    private final ProfileQueries queries;

    public UserProfileGrpcService(ManageProfiles profiles, ProfileQueries queries) {
        this.profiles = profiles;
        this.queries = queries;
    }

    @Override public void createUser(CreateUserRequest request, StreamObserver<UserProfile> observer) {
        Calls.respond(observer, caller -> ProfileMessages.toMessage(
                profiles.create(caller, ProfileMessages.key(request.getIdempotencyKey()), ProfileMessages.toCreate(request))));
    }

    @Override public void getUser(GetUserRequest request, StreamObserver<UserProfile> observer) {
        Calls.respond(observer, caller -> ProfileMessages.toMessage(queries.get(UserId.parse(request.getUserId()))));
    }

    @Override public void listUsers(ListUsersRequest request, StreamObserver<ListUsersResponse> observer) {
        Calls.respond(observer, caller -> {
            var query = ProfileMessages.toQuery(request);
            return ProfileMessages.toResponse(query, queries.list(query));
        });
    }

    @Override public void updateUser(UpdateUserRequest request, StreamObserver<UserProfile> observer) {
        Calls.respond(observer, caller -> ProfileMessages.toMessage(
                profiles.changePersonalData(caller, ProfileMessages.key(request.getIdempotencyKey()), ProfileMessages.toChange(request))));
    }

    @Override public void updateSettings(UpdateSettingsRequest request, StreamObserver<UserProfile> observer) {
        Calls.respond(observer, caller -> ProfileMessages.toMessage(profiles.changeSettings(caller,
                ProfileMessages.key(request.getIdempotencyKey()), ProfileMessages.toSettingsChange(request))));
    }

    @Override public void getSettings(GetUserRequest request, StreamObserver<UserSettingsView> observer) {
        Calls.respond(observer, caller -> ProfileMessages.settingsView(queries.get(UserId.parse(request.getUserId()))));
    }

    @Override public void patchSettings(UpdateSettingsRequest request, StreamObserver<UserSettingsView> observer) {
        Calls.respond(observer, caller -> ProfileMessages.settingsView(profiles.changeSettings(caller,
                ProfileMessages.key(request.getIdempotencyKey()), ProfileMessages.toSettingsChange(request))));
    }
}
