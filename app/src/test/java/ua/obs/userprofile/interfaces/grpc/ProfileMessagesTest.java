package ua.obs.userprofile.interfaces.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.FieldMask;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import ua.obs.userprofile.api.v1.CreateUserRequest;
import ua.obs.userprofile.api.v1.PersonalData;
import ua.obs.userprofile.api.v1.UpdateUserRequest;
import ua.obs.userprofile.api.v1.UserSettings;
import ua.obs.userprofile.domain.InvalidValue;
import ua.obs.userprofile.domain.profile.PersonalField;
import ua.obs.userprofile.domain.profile.SettingsField;
import ua.obs.userprofile.domain.profile.UserProfile;

class ProfileMessagesTest {
    private static final String ID = "01900000-0000-7000-8000-000000000001";

    @Test void everyProtobufFieldHasExactlyOneDomainCounterpart() {
        var personal = new ArrayList<>(List.of("is_us_person"));
        for (var field : PersonalField.values()) personal.add(field.name().toLowerCase(Locale.ROOT));
        assertThat(PersonalData.getDescriptor().getFields()).extracting(FieldDescriptor::getName).containsExactlyInAnyOrderElementsOf(personal);
        assertThat(UserSettings.getDescriptor().getFields()).extracting(FieldDescriptor::getName)
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(SettingsField.values()).map(field -> field.name().toLowerCase(Locale.ROOT)).toList());
    }

    @Test void everyPersonalFieldSurvivesTheRoundTrip() {
        var personal = PersonalData.newBuilder().setFirstName("Юлія").setLastName("Коваль").setMiddleName("Петрівна")
                .setEmail("yuliia@example.com").setPhoneNum("+380671234567").setGender("FEMALE").setBirthDate("1990-01-01")
                .setBirthPlaceCity("Київ").setBirthPlaceCountry("UA").setCountryCode("804").setRegion("Київська").setCity("Київ")
                .setAddress("вул. Хрещатик, 1").setPostalCode("01001").setTin("1234567890").setForeignTaxId("X-1")
                .setPassportType("ID_CARD").setPassportSeries("").setPassportNum("123456789").setPassportIssuedBy("8000")
                .setPassportIssuedDate("2010-01-01").setIdCardNumber("123456789").setIdCardIssuedBy("8000")
                .setCitizenshipCountry("UA").setProfilePhotoFileId("01900000-0000-7000-8000-000000000030").setIsUsPerson(true).build();
        var command = ProfileMessages.toCreate(CreateUserRequest.newBuilder().setUserId(ID).setIdempotencyKey("k").setPersonal(personal).build());
        var profile = UserProfile.register(command.user(), command.personal(), command.settings(), LocalDate.parse("2026-10-12"),
                Instant.parse("2026-10-12T08:00:00Z"));
        assertThat(ProfileMessages.toMessage(profile).getPersonal()).isEqualTo(personal);
    }

    @Test void maskIsTheOnlyWayToChangeAField() {
        var update = UpdateUserRequest.newBuilder().setUserId(ID).setExpectedVersion(1)
                .setPersonal(PersonalData.newBuilder().setEmail("new@example.com").setPhoneNum("+380671234567"));
        assertThatThrownBy(() -> ProfileMessages.toChange(update.build())).isInstanceOf(InvalidValue.class);
        assertThatThrownBy(() -> ProfileMessages.toChange(update.setUpdateMask(FieldMask.newBuilder().addPaths("email")).build()))
                .isInstanceOf(InvalidValue.class);
        assertThatThrownBy(() -> ProfileMessages.toChange(update.setUpdateMask(FieldMask.newBuilder().addPaths("EMAIL")).build()))
                .isInstanceOf(InvalidValue.class);
        var both = ProfileMessages.toChange(update.setUpdateMask(FieldMask.newBuilder().addPaths("phone_num").addPaths("email")).build());
        var reversed = ProfileMessages.toChange(update.setUpdateMask(FieldMask.newBuilder().addPaths("email").addPaths("phone_num")).build());
        assertThat(both).isEqualTo(reversed);
        assertThat(both.fingerprint()).isEqualTo(reversed.fingerprint());
        var cleared = ProfileMessages.toChange(update.clearPersonal().setUpdateMask(FieldMask.newBuilder().addPaths("email")).build());
        assertThat(cleared.change().values()).containsEntry(PersonalField.EMAIL, "");
    }
}
