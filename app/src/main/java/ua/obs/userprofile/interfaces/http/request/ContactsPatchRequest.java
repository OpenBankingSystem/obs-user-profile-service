package ua.obs.userprofile.interfaces.http.request;

import java.util.Map;

/** Only {@code email} and {@code phoneNum} may change. The empty string clears a contact; null is refused. */
public record ContactsPatchRequest(long expectedVersion, Map<String, String> changes) { }
