package ua.obs.userprofile.domain.profile;

import java.time.Instant;
import ua.obs.userprofile.domain.UserId;

/** Administrative list projection: no identity documents, tax identifiers or settings. */
public record ProfileSummary(UserId id, String firstName, String lastName, String middleName, String email, String phoneNum,
        long version, Instant updatedAt) { }
