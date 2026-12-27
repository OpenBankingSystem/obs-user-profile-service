package ua.obs.userprofile.domain.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static ua.obs.userprofile.domain.profile.PersonalField.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import ua.obs.userprofile.domain.InvalidValue;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.VersionConflict;

class UserProfileTest {
    private static final UserId ID = UserId.parse("01900000-0000-7000-8000-000000000001");
    private static final LocalDate TODAY = LocalDate.parse("2026-10-12");
    private static final Instant CREATED = Instant.parse("2026-10-12T08:00:00Z");
    private static final Instant LATER = Instant.parse("2026-10-12T09:00:00Z");

    @Test void registersFirstVersionWithTransliteratedNames() {
        var profile = registered(Map.of(MIDDLE_NAME, "Євгенівна"));
        assertThat(profile.version()).isEqualTo(1);
        assertThat(profile.firstNameLatin()).isEqualTo("Yuliia");
        assertThat(profile.lastNameLatin()).isEqualTo("Zghoranska-Yizhakevych");
        assertThat(profile.middleNameLatin()).isEqualTo("Yevhenivna");
        assertThat(profile.settings()).isEqualTo(UserSettings.DEFAULTS);
        assertThat(profile.createdAt()).isEqualTo(profile.updatedAt()).isEqualTo(CREATED);
    }

    @Test void renameRecomputesLatinNamesAndAnUnchangedEditIsNoChange() {
        var profile = registered(Map.of());
        var renamed = profile.changePersonal(1, new PersonalChange(Map.of(FIRST_NAME, "Євгенія"), null), TODAY, LATER);
        assertThat(renamed.changed()).isTrue();
        assertThat(renamed.value().version()).isEqualTo(2);
        assertThat(renamed.value().firstNameLatin()).isEqualTo("Yevheniia");
        assertThat(renamed.value().updatedAt()).isEqualTo(LATER);
        assertThat(renamed.value().createdAt()).isEqualTo(CREATED);

        var same = renamed.value().changePersonal(2, new PersonalChange(Map.of(FIRST_NAME, "Євгенія"), null), TODAY, LATER.plusSeconds(1));
        assertThat(same.changed()).isFalse();
        assertThat(same.value()).isSameAs(renamed.value());
    }

    @Test void staleVersionConflictsAndVersionBelowOneIsMalformed() {
        var profile = registered(Map.of());
        var change = new PersonalChange(Map.of(EMAIL, "new@example.com"), null);
        assertThatThrownBy(() -> profile.changePersonal(2, change, TODAY, LATER)).isInstanceOf(VersionConflict.class);
        assertThatThrownBy(() -> profile.changePersonal(0, change, TODAY, LATER)).isInstanceOf(InvalidValue.class);
        assertThatThrownBy(() -> profile.changeSettings(5, new SettingsChange(Map.of(SettingsField.THEME, "DARK")), LATER))
                .isInstanceOf(VersionConflict.class);
    }

    @Test void namesCannotBeClearedAndDatesCannotBeInTheFuture() {
        var profile = registered(Map.of());
        assertThatThrownBy(() -> profile.changePersonal(1, new PersonalChange(Map.of(LAST_NAME, ""), null), TODAY, LATER))
                .isInstanceOf(InvalidValue.class);
        assertThatThrownBy(() -> profile.changePersonal(1, new PersonalChange(Map.of(BIRTH_DATE, "2026-10-13"), null), TODAY, LATER))
                .isInstanceOf(InvalidValue.class);
        assertThatThrownBy(() -> registered(Map.of(BIRTH_DATE, "2000-01-01", PASSPORT_ISSUED_DATE, "1999-12-31")))
                .isInstanceOf(InvalidValue.class);
        assertThatThrownBy(() -> registered(Map.of(BIRTH_DATE, "2000-1-1"))).isInstanceOf(InvalidValue.class);
        assertThatThrownBy(() -> registered(Map.of(PHONE_NUM, "0671234567"))).isInstanceOf(InvalidValue.class);
        assertThatThrownBy(() -> registered(Map.of(PROFILE_PHOTO_FILE_ID, "01900000-0000-7000-8000-00000000003A")))
                .isInstanceOf(InvalidValue.class);
    }

    @Test void contactChangeCarriesTheNewPhoneOnlyWhenThePhoneItselfChanged() {
        var profile = registered(Map.of(PHONE_NUM, "+380671234567", EMAIL, "old@example.com"));
        var renamed = profile.changePersonal(1, new PersonalChange(Map.of(FIRST_NAME, "Іванна"), null), TODAY, LATER).value();
        assertThat(renamed.contactChangeSince(profile)).isEmpty();

        var phone = renamed.changePersonal(2, new PersonalChange(Map.of(PHONE_NUM, "+380991234567"), null), TODAY, LATER).value();
        assertThat(phone.contactChangeSince(renamed)).hasValueSatisfying(event -> {
            assertThat(event.newPhone()).isEqualTo("+380991234567");
            assertThat(event.user()).isEqualTo(ID);
            assertThat(event.toString()).doesNotContain("+380991234567");
        });

        var email = phone.changePersonal(3, new PersonalChange(Map.of(EMAIL, "new@example.com"), null), TODAY, LATER).value();
        assertThat(email.contactChangeSince(phone)).hasValueSatisfying(event -> assertThat(event.newPhone()).isNull());

        var cleared = email.changePersonal(4, new PersonalChange(Map.of(PHONE_NUM, ""), null), TODAY, LATER).value();
        assertThat(cleared.contactChangeSince(email)).hasValueSatisfying(event -> assertThat(event.newPhone()).isNull());
    }

    @Test void settingsShareTheProfileVersionAndKeepPersonalData() {
        var profile = registered(Map.of());
        var dark = profile.changeSettings(1, new SettingsChange(Map.of(SettingsField.THEME, "DARK", SettingsField.LANGUAGE, "en")), LATER);
        assertThat(dark.value().version()).isEqualTo(2);
        assertThat(dark.value().settings().theme()).isEqualTo("DARK");
        assertThat(dark.value().settings().timeZone()).isEqualTo("Europe/Kyiv");
        assertThat(dark.value().personal()).isEqualTo(profile.personal());
        assertThatThrownBy(() -> profile.changeSettings(1, new SettingsChange(Map.of(SettingsField.TABLE_SETTINGS_JSON, "[]")), LATER))
                .isInstanceOf(InvalidValue.class);
        assertThatThrownBy(() -> profile.changeSettings(1, new SettingsChange(Map.of(SettingsField.PREFERRED_CURRENCY, "XYZ")), LATER))
                .isInstanceOf(InvalidValue.class);
    }

    @Test void personalDataNeverPrintsPersonalValues() {
        var profile = registered(Map.of(TIN, "1234567890", EMAIL, "private@example.com"));
        assertThat(profile.personal().toString()).doesNotContain("1234567890", "private@example.com", "Юлія");
        assertThat(profile.toString()).doesNotContain("1234567890", "Юлія");
    }

    private static UserProfile registered(Map<PersonalField, String> extra) {
        var values = new HashMap<PersonalField, String>(Map.of(FIRST_NAME, "Юлія", LAST_NAME, "Згоранська-Їжакевич"));
        values.putAll(extra);
        return UserProfile.register(ID, PersonalData.of(values, false), UserSettings.DEFAULTS, TODAY, CREATED);
    }
}
