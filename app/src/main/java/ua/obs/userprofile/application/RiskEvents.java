package ua.obs.userprofile.application;

import ua.obs.userprofile.domain.profile.ContactChanged;

/** Security events for anti-fraud. Called inside the profile transaction; delivered at least once after commit. */
public interface RiskEvents {
    void contactChanged(ContactChanged event);
}
