package ua.obs.userprofile.interfaces.http.response;

import java.util.Map;

/** {@code hasLastCompany} only flags a saved selection; the company ID itself is not returned. */
public record SettingsResponse(String language, String theme, String timeZone, Map<String, Object> tableSettings,
        String preferredCurrency, boolean hasLastCompany, long version) { }
