package ua.obs.userprofile.domain.profile;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import ua.obs.userprofile.domain.InvalidValue;

/**
 * Personal fields to replace; every other field stays. The empty string clears an optional field, names cannot be
 * cleared. {@code usPerson} is null when the declaration is not changed. Fields are kept in declaration order, so two
 * changes with the same content are equal however the caller ordered them.
 */
public record PersonalChange(Map<PersonalField, String> values, Boolean usPerson) {
    public PersonalChange {
        if (values == null) throw new InvalidValue();
        var ordered = new EnumMap<PersonalField, String>(PersonalField.class);
        for (var entry : values.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) throw new InvalidValue();
            ordered.put(entry.getKey(), entry.getValue());
        }
        if (ordered.isEmpty() && usPerson == null) throw new InvalidValue();
        values = Collections.unmodifiableMap(ordered);
    }

    @Override public String toString() {
        return "PersonalChange" + values.keySet() + (usPerson == null ? "" : "[IS_US_PERSON]");
    }
}
