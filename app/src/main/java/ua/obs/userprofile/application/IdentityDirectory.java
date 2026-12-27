package ua.obs.userprofile.application;

import ua.obs.userprofile.domain.UserId;

/** Auth owns person identities. A profile is added only for an identity Auth knows and may activate. */
public interface IdentityDirectory {
    /**
     * @throws PreconditionFailed IDENTITY_REQUIRED or IDENTITY_INACTIVE
     * @throws DependencyUnavailable when Auth cannot answer reliably
     */
    void requireProvisionable(UserId user);
}
