package ua.obs.userprofile.infrastructure.persistence;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Locale;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.profile.PersonalData;
import ua.obs.userprofile.domain.profile.PersonalField;
import ua.obs.userprofile.domain.profile.UserProfile;
import ua.obs.userprofile.domain.profile.UserSettings;

/**
 * JSON kept in jsonb columns and in idempotency receipts. Field names and the omission of empty values match the
 * protobuf JSON stored by earlier releases, so existing rows and the search on {@code personal->>'firstName'} still work.
 */
final class ProfileJson {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String US_PERSON = "isUsPerson";
    private static final String PROFILE = "USER_PROFILE";

    private ProfileJson() { }

    static String personal(PersonalData personal) {
        return JSON.writeValueAsString(personalNode(personal));
    }

    static PersonalData personal(String json) {
        return personal(JSON.readTree(json));
    }

    static String settings(UserSettings settings) {
        return JSON.writeValueAsString(settingsNode(settings));
    }

    static UserSettings settings(String json) {
        return settings(JSON.readTree(json));
    }

    /** The full result of a mutation, so a replay returns it unchanged even after later edits. */
    static byte[] snapshot(Object result) {
        var node = switch (result) {
            case UserProfile profile -> profileNode(profile);
            default -> throw new IllegalArgumentException("No snapshot form for " + result.getClass().getSimpleName());
        };
        return JSON.writeValueAsBytes(node);
    }

    static <T> T restore(byte[] snapshot, Class<T> type) {
        var node = JSON.readTree(new String(snapshot, StandardCharsets.UTF_8));
        String kind = node.path("type").asString("");
        Object result;
        if (type == UserProfile.class && kind.equals(PROFILE)) result = profile(node);
        else throw new IllegalStateException("Receipt does not hold a " + type.getSimpleName());
        return type.cast(result);
    }

    private static ObjectNode personalNode(PersonalData personal) {
        var node = JSON.createObjectNode();
        personal.values().forEach((field, value) -> {
            if (!value.isEmpty()) node.put(camel(field.name()), value);
        });
        if (personal.usPerson()) node.put(US_PERSON, true);
        return node;
    }

    private static PersonalData personal(JsonNode node) {
        var values = new EnumMap<PersonalField, String>(PersonalField.class);
        for (var field : PersonalField.values()) {
            var value = node.get(camel(field.name()));
            if (value != null) values.put(field, value.stringValue());
        }
        return PersonalData.of(values, node.path(US_PERSON).asBoolean(false));
    }

    private static ObjectNode settingsNode(UserSettings settings) {
        var node = JSON.createObjectNode();
        putIfPresent(node, "language", settings.language());
        putIfPresent(node, "theme", settings.theme());
        putIfPresent(node, "timeZone", settings.timeZone());
        putIfPresent(node, "tableSettingsJson", settings.tableSettingsJson());
        putIfPresent(node, "lastCompanyId", settings.lastCompanyId());
        putIfPresent(node, "preferredCurrency", settings.preferredCurrency());
        return node;
    }

    private static UserSettings settings(JsonNode node) {
        return new UserSettings(node.path("language").asString(""), node.path("theme").asString(""),
                node.path("timeZone").asString(""), node.path("tableSettingsJson").asString(""),
                node.path("lastCompanyId").asString(""), node.path("preferredCurrency").asString(""));
    }

    private static ObjectNode profileNode(UserProfile profile) {
        var node = JSON.createObjectNode();
        node.put("type", PROFILE);
        node.put("userId", profile.id().toString());
        node.set("personal", personalNode(profile.personal()));
        node.set("settings", settingsNode(profile.settings()));
        node.put("firstNameLatin", profile.firstNameLatin());
        node.put("lastNameLatin", profile.lastNameLatin());
        node.put("middleNameLatin", profile.middleNameLatin());
        node.put("version", profile.version());
        node.put("createdAt", profile.createdAt().toString());
        node.put("updatedAt", profile.updatedAt().toString());
        return node;
    }

    private static UserProfile profile(JsonNode node) {
        return UserProfile.restore(UserId.parse(node.get("userId").stringValue()), personal(node.get("personal")),
                settings(node.get("settings")), node.get("firstNameLatin").stringValue(), node.get("lastNameLatin").stringValue(),
                node.get("middleNameLatin").stringValue(), node.get("version").longValue(),
                Instant.parse(node.get("createdAt").stringValue()), Instant.parse(node.get("updatedAt").stringValue()));
    }

    private static void putIfPresent(ObjectNode node, String name, String value) {
        if (!value.isEmpty()) node.put(name, value);
    }

    /** FIRST_NAME becomes firstName, as protobuf names the JSON field. */
    private static String camel(String constant) {
        var out = new StringBuilder();
        boolean upper = false;
        for (char ch : constant.toLowerCase(Locale.ROOT).toCharArray()) {
            if (ch == '_') {
                upper = true;
                continue;
            }
            out.append(upper ? Character.toUpperCase(ch) : ch);
            upper = false;
        }
        return out.toString();
    }
}
