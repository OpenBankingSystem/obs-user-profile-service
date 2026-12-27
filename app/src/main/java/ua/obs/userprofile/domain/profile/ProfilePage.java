package ua.obs.userprofile.domain.profile;

import java.util.List;

/** {@code hasMore} means a further page starts after the last profile of this one. No snapshot guarantee across pages. */
public record ProfilePage(List<ProfileSummary> profiles, boolean hasMore) {
    public ProfilePage {
        profiles = List.copyOf(profiles);
    }
}
