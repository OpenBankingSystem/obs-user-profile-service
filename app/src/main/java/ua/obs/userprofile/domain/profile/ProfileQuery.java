package ua.obs.userprofile.domain.profile;

import ua.obs.userprofile.domain.InvalidValue;
import ua.obs.userprofile.domain.UserId;

/**
 * One page of profiles ordered by ID. {@code search} is a case-insensitive literal substring of names, email and
 * phone. {@code after} is the last ID of the previous page, or null for the first page.
 */
public record ProfileQuery(String search, int pageSize, UserId after) {
    public static final int DEFAULT_PAGE_SIZE = 50;

    public ProfileQuery {
        if (search == null) throw new InvalidValue();
        search = search.strip();
        if (pageSize < 1 || pageSize > 100 || search.length() > 100 || search.codePoints().anyMatch(Character::isISOControl))
            throw new InvalidValue();
    }

    public ProfileQuery startingAfter(UserId id) {
        return new ProfileQuery(search, pageSize, id);
    }
}
