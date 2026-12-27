package ua.obs.userprofile.interfaces.http.mapper;

import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import ua.obs.userprofile.domain.profile.UserProfile;
import ua.obs.userprofile.interfaces.http.response.ProfileResponse;
import ua.obs.userprofile.interfaces.http.response.SettingsResponse;

/** Client projections of domain objects. What is left out here never reaches a browser or a mobile app. */
@Component
public class ClientViewMapper {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public ProfileResponse profile(UserProfile profile) {
        var personal = profile.personal();
        return new ProfileResponse(personal.firstName(), personal.lastName(), personal.middleName(), profile.firstNameLatin(),
                profile.lastNameLatin(), profile.middleNameLatin(), personal.email(), personal.phoneNum(), personal.hasPhoto(),
                profile.version());
    }

    public SettingsResponse settings(UserProfile profile) {
        var settings = profile.settings();
        return new SettingsResponse(settings.language(), settings.theme(), settings.timeZone(), tree(settings.tableSettingsJson()),
                settings.preferredCurrency(), settings.hasLastCompany(), profile.version());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> tree(String json) {
        return JSON.readValue(json, Map.class);
    }
}
