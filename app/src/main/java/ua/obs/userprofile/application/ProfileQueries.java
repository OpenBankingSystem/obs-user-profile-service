package ua.obs.userprofile.application;

import org.springframework.stereotype.Service;
import ua.obs.userprofile.domain.NotFound;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.profile.ProfilePage;
import ua.obs.userprofile.domain.profile.ProfileQuery;
import ua.obs.userprofile.domain.profile.ProfileRepository;
import ua.obs.userprofile.domain.profile.UserProfile;

/** Reads are not audited. Each adapter decides which projection of the profile its caller may see. */
@Service
public class ProfileQueries {
    private final ProfileRepository profiles;

    public ProfileQueries(ProfileRepository profiles) {
        this.profiles = profiles;
    }

    public UserProfile get(UserId id) {
        return profiles.find(id).orElseThrow(NotFound::user);
    }

    public ProfilePage list(ProfileQuery query) {
        return profiles.list(query);
    }
}
