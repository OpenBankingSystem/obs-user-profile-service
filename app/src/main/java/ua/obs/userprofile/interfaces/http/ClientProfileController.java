package ua.obs.userprofile.interfaces.http;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ua.obs.userprofile.application.Caller;
import ua.obs.userprofile.application.ManageProfiles;
import ua.obs.userprofile.application.ProfileQueries;
import ua.obs.userprofile.interfaces.http.mapper.ClientRequestMapper;
import ua.obs.userprofile.interfaces.http.mapper.ClientViewMapper;
import ua.obs.userprofile.interfaces.http.request.ContactsPatchRequest;
import ua.obs.userprofile.interfaces.http.request.SettingsPatchRequest;
import ua.obs.userprofile.interfaces.http.response.ProfileResponse;
import ua.obs.userprofile.interfaces.http.response.SettingsResponse;
import ua.obs.userprofile.interfaces.http.security.CurrentClient;

@RestController
@RequestMapping({"/api/web/v1/users/me", "/api/mobile/v1/users/me"})
public class ClientProfileController {
    private final ProfileQueries queries;
    private final ManageProfiles profiles;
    private final ClientRequestMapper requests;
    private final ClientViewMapper views;

    public ClientProfileController(ProfileQueries queries, ManageProfiles profiles, ClientRequestMapper requests, ClientViewMapper views) {
        this.queries = queries;
        this.profiles = profiles;
        this.requests = requests;
        this.views = views;
    }

    @GetMapping
    public ProfileResponse profile(@CurrentClient Caller.Client client) {
        return views.profile(queries.get(client.user()));
    }

    @GetMapping("/settings")
    public SettingsResponse settings(@CurrentClient Caller.Client client) {
        return views.settings(queries.get(client.user()));
    }

    @PatchMapping("/contacts")
    public ProfileResponse changeContacts(@CurrentClient Caller.Client client, @RequestHeader("Idempotency-Key") String key,
            @RequestBody ContactsPatchRequest body) {
        return views.profile(profiles.changePersonalData(client, requests.key(key), requests.contacts(client, body)));
    }

    @PatchMapping("/settings")
    public SettingsResponse changeSettings(@CurrentClient Caller.Client client, @RequestHeader("Idempotency-Key") String key,
            @RequestBody SettingsPatchRequest body) {
        return views.settings(profiles.changeSettings(client, requests.key(key), requests.settings(client, body)));
    }
}
