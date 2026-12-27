package ua.obs.userprofile.application;

/** Resolves a client's base access token with Auth on every request; this service never parses tokens itself. */
public interface ClientAuthentication {
    /**
     * @throws AuthenticationRejected when Auth rejects the token
     * @throws DependencyUnavailable when Auth is unavailable or its answer breaks the contract
     */
    Caller.Client authenticate(String accessToken, ClientChannel channel);
}
