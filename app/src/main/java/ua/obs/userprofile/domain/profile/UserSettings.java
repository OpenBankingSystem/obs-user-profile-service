package ua.obs.userprofile.domain.profile;

import static ua.obs.userprofile.domain.profile.SettingsField.*;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.Currency;
import java.util.EnumMap;
import java.util.Set;
import ua.obs.userprofile.domain.CanonicalUuid;
import ua.obs.userprofile.domain.InvalidValue;

/**
 * Interface preferences of a person. They never grant access: {@code lastCompanyId} only restores the last selection,
 * and Auth checks access again before a company is opened. An absent optional value is the empty string.
 *
 * <p>{@code tableSettingsJson} is an opaque JSON object owned by the interface. Inbound adapters check its syntax;
 * the domain only keeps it an object and bounds its size.
 */
public record UserSettings(String language, String theme, String timeZone, String tableSettingsJson,
        String lastCompanyId, String preferredCurrency) {
    public static final int TABLE_SETTINGS_MAX_BYTES = 16384;
    private static final Set<String> LANGUAGES = Set.of("uk", "en");
    private static final Set<String> THEMES = Set.of("LIGHT", "DARK", "SYSTEM");
    /** Applied when a profile is created without settings. Declared after the sets the constructor reads. */
    public static final UserSettings DEFAULTS = new UserSettings("uk", "SYSTEM", "Europe/Kyiv", "{}", "", "");

    public UserSettings {
        if (language == null || theme == null || timeZone == null || tableSettingsJson == null || lastCompanyId == null
                || preferredCurrency == null) throw new InvalidValue();
        if (!LANGUAGES.contains(language) || !THEMES.contains(theme) || !ZoneId.getAvailableZoneIds().contains(timeZone))
            throw new InvalidValue();
        if (!lastCompanyId.isEmpty()) CanonicalUuid.parse(lastCompanyId);
        if (!preferredCurrency.isEmpty()) currency(preferredCurrency);
        String table = tableSettingsJson.strip();
        if (!table.startsWith("{") || !table.endsWith("}")
                || tableSettingsJson.getBytes(StandardCharsets.UTF_8).length > TABLE_SETTINGS_MAX_BYTES) throw new InvalidValue();
    }

    public UserSettings apply(SettingsChange change) {
        var next = new EnumMap<SettingsField, String>(SettingsField.class);
        next.put(LANGUAGE, language);
        next.put(THEME, theme);
        next.put(TIME_ZONE, timeZone);
        next.put(TABLE_SETTINGS_JSON, tableSettingsJson);
        next.put(LAST_COMPANY_ID, lastCompanyId);
        next.put(PREFERRED_CURRENCY, preferredCurrency);
        next.putAll(change.values());
        return new UserSettings(next.get(LANGUAGE), next.get(THEME), next.get(TIME_ZONE), next.get(TABLE_SETTINGS_JSON),
                next.get(LAST_COMPANY_ID), next.get(PREFERRED_CURRENCY));
    }

    public boolean hasLastCompany() {
        return !lastCompanyId.isEmpty();
    }

    private static void currency(String code) {
        if (!code.matches("[A-Z]{3}")) throw new InvalidValue();
        try {
            Currency.getInstance(code);
        } catch (IllegalArgumentException ex) {
            throw new InvalidValue();
        }
    }
}
