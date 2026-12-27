package ua.obs.userprofile.interfaces.grpc;

import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.FieldMask;
import com.google.protobuf.Message;
import com.google.protobuf.Struct;
import com.google.protobuf.Timestamp;
import com.google.protobuf.util.JsonFormat;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import ua.obs.userprofile.api.v1.CreateUserRequest;
import ua.obs.userprofile.api.v1.ListUsersRequest;
import ua.obs.userprofile.api.v1.ListUsersResponse;
import ua.obs.userprofile.api.v1.UpdateSettingsRequest;
import ua.obs.userprofile.api.v1.UpdateUserRequest;
import ua.obs.userprofile.api.v1.UserSettingsView;
import ua.obs.userprofile.api.v1.UserSummary;
import ua.obs.userprofile.application.IdempotencyKey;
import ua.obs.userprofile.application.command.ChangePersonalData;
import ua.obs.userprofile.application.command.ChangeSettings;
import ua.obs.userprofile.application.command.CreateProfile;
import ua.obs.userprofile.domain.InvalidValue;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.profile.PersonalChange;
import ua.obs.userprofile.domain.profile.PersonalData;
import ua.obs.userprofile.domain.profile.PersonalField;
import ua.obs.userprofile.domain.profile.ProfilePage;
import ua.obs.userprofile.domain.profile.ProfileQuery;
import ua.obs.userprofile.domain.profile.SettingsChange;
import ua.obs.userprofile.domain.profile.SettingsField;
import ua.obs.userprofile.domain.profile.UserProfile;
import ua.obs.userprofile.domain.profile.UserSettings;

/**
 * Translates the protobuf contract into commands and domain objects back into messages. Field masks stop here: the
 * domain only sees the fields to change. Protobuf field names are the snake_case of the domain constants.
 */
public final class ProfileMessages {
    private static final String US_PERSON = "is_us_person";

    private ProfileMessages() { }

    public static IdempotencyKey key(String value) {
        return new IdempotencyKey(value);
    }

    /** Omitted settings take the defaults; present settings must be complete. */
    public static CreateProfile toCreate(CreateUserRequest request) {
        return new CreateProfile(UserId.parse(request.getUserId()), personal(request.getPersonal()),
                request.hasSettings() ? settings(request.getSettings()) : UserSettings.DEFAULTS);
    }

    public static ChangePersonalData toChange(UpdateUserRequest request) {
        var patch = request.getPersonal();
        var values = new EnumMap<PersonalField, String>(PersonalField.class);
        Boolean usPerson = null;
        for (var field : masked(request.getUpdateMask(), patch)) {
            if (field.getName().equals(US_PERSON)) usPerson = patch.getIsUsPerson();
            else values.put(PersonalField.valueOf(constant(field)), (String) patch.getField(field));
        }
        return new ChangePersonalData(UserId.parse(request.getUserId()), request.getExpectedVersion(), new PersonalChange(values, usPerson));
    }

    public static ChangeSettings toSettingsChange(UpdateSettingsRequest request) {
        var patch = request.getSettings();
        var values = new EnumMap<SettingsField, String>(SettingsField.class);
        for (var field : masked(request.getUpdateMask(), patch)) {
            var setting = SettingsField.valueOf(constant(field));
            String value = (String) patch.getField(field);
            if (setting == SettingsField.TABLE_SETTINGS_JSON) requireJsonObject(value);
            values.put(setting, value);
        }
        return new ChangeSettings(UserId.parse(request.getUserId()), request.getExpectedVersion(), new SettingsChange(values));
    }

    public static ProfileQuery toQuery(ListUsersRequest request) {
        var query = new ProfileQuery(request.getSearch(),
                request.getPageSize() == 0 ? ProfileQuery.DEFAULT_PAGE_SIZE : request.getPageSize(), null);
        var after = UserListCursor.decode(request.getPageToken(), query.pageSize(), query.search());
        return after == null ? query : query.startingAfter(after);
    }

    public static ListUsersResponse toResponse(ProfileQuery query, ProfilePage page) {
        var response = ListUsersResponse.newBuilder();
        for (var profile : page.profiles()) {
            response.addUsers(UserSummary.newBuilder().setUserId(profile.id().toString()).setFirstName(profile.firstName())
                    .setLastName(profile.lastName()).setMiddleName(profile.middleName()).setEmail(profile.email())
                    .setPhoneNum(profile.phoneNum()).setVersion(profile.version()).setUpdatedAt(timestamp(profile.updatedAt())));
        }
        if (page.hasMore()) response.setNextPageToken(UserListCursor.encode(query.pageSize(), query.search(), page.profiles().getLast().id()));
        return response.build();
    }

    public static ua.obs.userprofile.api.v1.UserProfile toMessage(UserProfile profile) {
        return ua.obs.userprofile.api.v1.UserProfile.newBuilder().setUserId(profile.id().toString())
                .setPersonal(toMessage(profile.personal())).setSettings(toMessage(profile.settings()))
                .setFirstNameLatin(profile.firstNameLatin()).setLastNameLatin(profile.lastNameLatin())
                .setMiddleNameLatin(profile.middleNameLatin()).setVersion(profile.version())
                .setCreatedAt(timestamp(profile.createdAt())).setUpdatedAt(timestamp(profile.updatedAt())).build();
    }

    /** Settings-only projection: no contacts or documents. */
    public static UserSettingsView settingsView(UserProfile profile) {
        return UserSettingsView.newBuilder().setUserId(profile.id().toString()).setSettings(toMessage(profile.settings()))
                .setVersion(profile.version()).setUpdatedAt(timestamp(profile.updatedAt())).build();
    }

    public static ua.obs.userprofile.api.v1.UserSettings toMessage(UserSettings settings) {
        return ua.obs.userprofile.api.v1.UserSettings.newBuilder().setLanguage(settings.language()).setTheme(settings.theme())
                .setTimeZone(settings.timeZone()).setTableSettingsJson(settings.tableSettingsJson())
                .setLastCompanyId(settings.lastCompanyId()).setPreferredCurrency(settings.preferredCurrency()).build();
    }

    static Timestamp timestamp(Instant instant) {
        return Timestamp.newBuilder().setSeconds(instant.getEpochSecond()).setNanos(instant.getNano()).build();
    }

    private static PersonalData personal(ua.obs.userprofile.api.v1.PersonalData message) {
        var values = new EnumMap<PersonalField, String>(PersonalField.class);
        for (var field : PersonalField.values()) values.put(field, (String) message.getField(descriptor(field)));
        return PersonalData.of(values, message.getIsUsPerson());
    }

    private static ua.obs.userprofile.api.v1.PersonalData toMessage(PersonalData personal) {
        var message = ua.obs.userprofile.api.v1.PersonalData.newBuilder();
        personal.values().forEach((field, value) -> message.setField(descriptor(field), value));
        return message.setIsUsPerson(personal.usPerson()).build();
    }

    private static UserSettings settings(ua.obs.userprofile.api.v1.UserSettings message) {
        requireJsonObject(message.getTableSettingsJson());
        return new UserSettings(message.getLanguage(), message.getTheme(), message.getTimeZone(), message.getTableSettingsJson(),
                message.getLastCompanyId(), message.getPreferredCurrency());
    }

    /** Masked fields in mask order. An empty mask, an unknown or repeated path, or a populated unmasked field is refused. */
    private static List<FieldDescriptor> masked(FieldMask mask, Message patch) {
        var type = patch.getDescriptorForType();
        if (mask.getPathsCount() == 0 || mask.getPathsCount() > type.getFields().size()) throw new InvalidValue();
        var fields = new ArrayList<FieldDescriptor>();
        var seen = new HashSet<String>();
        for (String path : mask.getPathsList()) {
            var field = type.findFieldByName(path);
            if (field == null || !seen.add(path)) throw new InvalidValue();
            fields.add(field);
        }
        // Reject populated fields outside the mask rather than silently ignoring typos.
        for (var field : patch.getAllFields().keySet()) {
            if (!seen.contains(field.getName())) throw new InvalidValue();
        }
        return fields;
    }

    private static void requireJsonObject(String json) {
        try {
            JsonFormat.parser().merge(json, Struct.newBuilder());
        } catch (com.google.protobuf.InvalidProtocolBufferException | RuntimeException ex) {
            throw new InvalidValue();
        }
    }

    private static FieldDescriptor descriptor(PersonalField field) {
        return ua.obs.userprofile.api.v1.PersonalData.getDescriptor().findFieldByName(field.name().toLowerCase(Locale.ROOT));
    }

    private static String constant(FieldDescriptor field) {
        return field.getName().toUpperCase(Locale.ROOT);
    }
}
