package ua.obs.userprofile.domain.profile;

import static ua.obs.userprofile.domain.profile.PersonalField.*;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import ua.obs.userprofile.domain.CanonicalUuid;
import ua.obs.userprofile.domain.InvalidValue;

/**
 * Personal details of one person: names, contacts, address, identity documents and tax identifiers. Format rules
 * hold for every instance; dates are checked against the current day separately, by {@link #requireNoFutureDates}.
 * An absent text value is the empty string.
 */
public final class PersonalData {
    private static final Pattern NAME = Pattern.compile("[\\p{IsLatin}А-ЩЬЮЯЄІЇҐа-щьюяєіїґ\\p{M} '’ʼ`–—-]+");
    private static final Pattern MAIL = Pattern.compile("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
    private static final Pattern PHONE = Pattern.compile("\\+[1-9][0-9]{6,14}");
    private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");
    private static final Pattern NUMERIC_COUNTRY = Pattern.compile("[0-9]{3}");
    private static final Set<String> GENDERS = Set.of("MALE", "FEMALE", "OTHER");
    private static final Set<String> PASSPORT_TYPES = Set.of("PAPER", "ID_CARD");
    private static final List<PersonalField> DATES = List.of(BIRTH_DATE, PASSPORT_ISSUED_DATE);
    private final Map<PersonalField, String> values;
    private final boolean usPerson;

    private PersonalData(Map<PersonalField, String> values, boolean usPerson) {
        this.values = values;
        this.usPerson = usPerson;
    }

    /** Fields missing from {@code values} are absent. {@code usPerson} is a personal declaration, not a risk check. */
    public static PersonalData of(Map<PersonalField, String> values, boolean usPerson) {
        if (values == null) throw new InvalidValue();
        var complete = new EnumMap<PersonalField, String>(PersonalField.class);
        for (var field : PersonalField.values()) complete.put(field, "");
        for (var entry : values.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) throw new InvalidValue();
            complete.put(entry.getKey(), entry.getValue());
        }
        validate(complete);
        return new PersonalData(Collections.unmodifiableMap(complete), usPerson);
    }

    public PersonalData apply(PersonalChange change) {
        var next = new EnumMap<PersonalField, String>(PersonalField.class);
        next.putAll(values);
        next.putAll(change.values());
        return of(next, change.usPerson() == null ? usPerson : change.usPerson());
    }

    public void requireNoFutureDates(LocalDate today) {
        for (var field : DATES) {
            String value = values.get(field);
            if (!value.isEmpty() && LocalDate.parse(value).isAfter(today)) throw new InvalidValue();
        }
    }

    public String get(PersonalField field) {
        return values.get(field);
    }

    /** Every field in declaration order; absent ones are empty. */
    public Map<PersonalField, String> values() {
        return values;
    }

    public boolean usPerson() {
        return usPerson;
    }

    public String firstName() {
        return values.get(FIRST_NAME);
    }

    public String lastName() {
        return values.get(LAST_NAME);
    }

    public String middleName() {
        return values.get(MIDDLE_NAME);
    }

    public String email() {
        return values.get(EMAIL);
    }

    public String phoneNum() {
        return values.get(PHONE_NUM);
    }

    /** Only a reference to the file service; ownership and type of the file are checked by the calling workflow. */
    public boolean hasPhoto() {
        return !values.get(PROFILE_PHOTO_FILE_ID).isEmpty();
    }

    private static void validate(Map<PersonalField, String> v) {
        for (var entry : v.entrySet()) {
            String value = entry.getValue();
            if (value.length() > entry.getKey().maxLength() || value.chars().anyMatch(Character::isISOControl)) throw new InvalidValue();
        }
        for (var field : List.of(FIRST_NAME, LAST_NAME, MIDDLE_NAME)) {
            String name = v.get(field);
            if (!name.isEmpty() && !NAME.matcher(name).matches()) throw new InvalidValue();
        }
        for (var field : List.of(FIRST_NAME, LAST_NAME)) {
            String name = v.get(field);
            if (name.isBlank() || name.codePoints().noneMatch(Character::isLetter)) throw new InvalidValue();
        }
        matchesIfPresent(v.get(EMAIL), MAIL);
        matchesIfPresent(v.get(PHONE_NUM), PHONE);
        matchesIfPresent(v.get(BIRTH_PLACE_COUNTRY), COUNTRY);
        matchesIfPresent(v.get(CITIZENSHIP_COUNTRY), COUNTRY);
        matchesIfPresent(v.get(COUNTRY_CODE), NUMERIC_COUNTRY);
        if (!v.get(GENDER).isEmpty() && !GENDERS.contains(v.get(GENDER))) throw new InvalidValue();
        if (!v.get(PASSPORT_TYPE).isEmpty() && !PASSPORT_TYPES.contains(v.get(PASSPORT_TYPE))) throw new InvalidValue();
        for (var field : DATES) {
            if (!v.get(field).isEmpty()) date(v.get(field));
        }
        String birth = v.get(BIRTH_DATE);
        String issued = v.get(PASSPORT_ISSUED_DATE);
        if (!birth.isEmpty() && !issued.isEmpty() && date(issued).isBefore(date(birth))) throw new InvalidValue();
        if (!v.get(PROFILE_PHOTO_FILE_ID).isEmpty()) CanonicalUuid.parse(v.get(PROFILE_PHOTO_FILE_ID));
    }

    private static void matchesIfPresent(String value, Pattern format) {
        if (!value.isEmpty() && !format.matcher(value).matches()) throw new InvalidValue();
    }

    /** ISO-8601 calendar date in its only canonical spelling. */
    private static LocalDate date(String value) {
        try {
            LocalDate date = LocalDate.parse(value);
            if (!date.toString().equals(value)) throw new InvalidValue();
            return date;
        } catch (DateTimeException ex) {
            throw new InvalidValue();
        }
    }

    @Override public boolean equals(Object other) {
        return other instanceof PersonalData that && usPerson == that.usPerson && values.equals(that.values);
    }

    @Override public int hashCode() {
        return Objects.hash(values, usPerson);
    }

    @Override public String toString() {
        return "PersonalData[redacted]";
    }
}
