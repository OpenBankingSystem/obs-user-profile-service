package ua.obs.userprofile.interfaces.http.mapper;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import ua.obs.userprofile.application.Caller;
import ua.obs.userprofile.application.IdempotencyKey;
import ua.obs.userprofile.application.command.ChangePersonalData;
import ua.obs.userprofile.application.command.ChangeSettings;
import ua.obs.userprofile.domain.InvalidValue;
import ua.obs.userprofile.domain.profile.PersonalChange;
import ua.obs.userprofile.domain.profile.PersonalField;
import ua.obs.userprofile.domain.profile.SettingsChange;
import ua.obs.userprofile.domain.profile.SettingsField;
import ua.obs.userprofile.interfaces.http.request.ContactsPatchRequest;
import ua.obs.userprofile.interfaces.http.request.SettingsPatchRequest;

/**
 * Translates client requests into commands for the person behind the token. A client never names a user ID; any field
 * outside the editable set, including names, documents and lastCompanyId, is refused as INVALID_FIELD.
 */
@Component
public class ClientRequestMapper {
    private static final int MAX_CHANGES = 6;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public IdempotencyKey key(String header) {
        return new IdempotencyKey(header);
    }

    public ChangePersonalData contacts(Caller.Client client, ContactsPatchRequest body) {
        requireChanges(body.expectedVersion(), body.changes());
        var values = new EnumMap<PersonalField, String>(PersonalField.class);
        body.changes().forEach((name, value) -> {
            if (value == null) throw new InvalidValue();
            values.put(switch (name) {
                case "email" -> PersonalField.EMAIL;
                case "phoneNum" -> PersonalField.PHONE_NUM;
                default -> throw new InvalidValue();
            }, value);
        });
        return new ChangePersonalData(client.user(), body.expectedVersion(), new PersonalChange(values, null));
    }

    public ChangeSettings settings(Caller.Client client, SettingsPatchRequest body) {
        requireChanges(body.expectedVersion(), body.changes());
        var values = new EnumMap<SettingsField, String>(SettingsField.class);
        body.changes().forEach((name, value) -> {
            if (name.equals("tableSettings")) {
                values.put(SettingsField.TABLE_SETTINGS_JSON, tableSettings(value));
                return;
            }
            if (!(value instanceof String text)) throw new InvalidValue();
            values.put(switch (name) {
                case "language" -> SettingsField.LANGUAGE;
                case "theme" -> SettingsField.THEME;
                case "timeZone" -> SettingsField.TIME_ZONE;
                case "preferredCurrency" -> SettingsField.PREFERRED_CURRENCY;
                default -> throw new InvalidValue();
            }, text);
        });
        return new ChangeSettings(client.user(), body.expectedVersion(), new SettingsChange(values));
    }

    private static void requireChanges(long expectedVersion, Map<?, ?> changes) {
        if (expectedVersion < 1 || changes == null || changes.isEmpty() || changes.size() > MAX_CHANGES) throw new InvalidValue();
    }

    /** Keys sorted at every level, so a retry with reordered keys is the same request. */
    private static String tableSettings(Object value) {
        if (!(value instanceof Map<?, ?> map)) throw new InvalidValue();
        try {
            return JSON.writeValueAsString(canonical(map));
        } catch (RuntimeException ex) {
            throw new InvalidValue();
        }
    }

    private static Object canonical(Object value) {
        return switch (value) {
            case null -> null;
            case String text -> text;
            case Boolean flag -> flag;
            case Number number -> number;
            case Map<?, ?> map -> {
                var sorted = new TreeMap<String, Object>();
                map.forEach((key, item) -> sorted.put((String) key, canonical(item)));
                yield sorted;
            }
            case List<?> list -> list.stream().map(ClientRequestMapper::canonical).toList();
            default -> throw new InvalidValue();
        };
    }
}
