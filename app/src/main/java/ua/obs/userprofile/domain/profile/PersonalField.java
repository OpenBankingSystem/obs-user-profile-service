package ua.obs.userprofile.domain.profile;

/** Personal attributes kept as text, with their maximum length. */
public enum PersonalField {
    FIRST_NAME(100),
    LAST_NAME(100),
    MIDDLE_NAME(100),
    EMAIL(255),
    PHONE_NUM(20),
    GENDER(100),
    BIRTH_DATE(100),
    BIRTH_PLACE_CITY(100),
    BIRTH_PLACE_COUNTRY(100),
    COUNTRY_CODE(100),
    REGION(100),
    CITY(100),
    ADDRESS(2000),
    POSTAL_CODE(10),
    TIN(50),
    FOREIGN_TAX_ID(50),
    PASSPORT_TYPE(100),
    PASSPORT_SERIES(10),
    PASSPORT_NUM(20),
    PASSPORT_ISSUED_BY(255),
    PASSPORT_ISSUED_DATE(100),
    ID_CARD_NUMBER(20),
    ID_CARD_ISSUED_BY(255),
    CITIZENSHIP_COUNTRY(100),
    PROFILE_PHOTO_FILE_ID(36);

    private final int maxLength;

    PersonalField(int maxLength) {
        this.maxLength = maxLength;
    }

    public int maxLength() {
        return maxLength;
    }
}
