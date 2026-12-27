package ua.obs.userprofile.domain.profile;

import java.time.Instant;
import ua.obs.userprofile.domain.UserId;

/**
 * Domain event: the personal phone or email changed. {@code newPhone} is present only when the phone itself changed
 * to a non-empty number; anti-fraud only fingerprints it.
 */
public record ContactChanged(UserId user, String newPhone, Instant occurredAt) {
    @Override public String toString() {
        return "ContactChanged[user=" + user + ", phoneChanged=" + (newPhone != null) + ", occurredAt=" + occurredAt + "]";
    }
}
