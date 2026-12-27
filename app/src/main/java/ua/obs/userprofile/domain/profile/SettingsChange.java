package ua.obs.userprofile.domain.profile;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import ua.obs.userprofile.domain.InvalidValue;

/** Settings to replace; every other setting stays. The empty string clears an optional setting. */
public record SettingsChange(Map<SettingsField, String> values) {
    public SettingsChange {
        if (values == null || values.isEmpty()) throw new InvalidValue();
        var ordered = new EnumMap<SettingsField, String>(SettingsField.class);
        for (var entry : values.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) throw new InvalidValue();
            ordered.put(entry.getKey(), entry.getValue());
        }
        values = Collections.unmodifiableMap(ordered);
    }
}
