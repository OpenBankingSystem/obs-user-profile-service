package ua.obs.userprofile.domain.profile;

import java.util.Optional;
import ua.obs.userprofile.domain.UserId;

public interface ProfileRepository {
    Optional<UserProfile> find(UserId id);

    /** Loads the profile and locks it until the surrounding transaction ends. */
    Optional<UserProfile> lock(UserId id);

    /** False when a profile with this ID already exists; nothing is written then. */
    boolean add(UserProfile profile);

    void update(UserProfile profile);

    ProfilePage list(ProfileQuery query);
}
