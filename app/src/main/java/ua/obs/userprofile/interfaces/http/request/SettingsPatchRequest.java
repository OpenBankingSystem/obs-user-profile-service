package ua.obs.userprofile.interfaces.http.request;

import java.util.Map;

/** language, theme, timeZone and preferredCurrency are strings; tableSettings is a JSON object. */
public record SettingsPatchRequest(long expectedVersion, Map<String, Object> changes) { }
