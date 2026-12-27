package ua.obs.userprofile.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.profile.ProfilePage;
import ua.obs.userprofile.domain.profile.ProfileQuery;
import ua.obs.userprofile.domain.profile.ProfileRepository;
import ua.obs.userprofile.domain.profile.ProfileSummary;
import ua.obs.userprofile.domain.profile.UserProfile;

/** Personal data in users.personal, settings in user_settings, one shared version in users. No joins to other schemas. */
@Repository
class JdbcProfileRepository implements ProfileRepository {
    private final JdbcTemplate jdbc;

    JdbcProfileRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override public Optional<UserProfile> find(UserId id) {
        return jdbc.query("""
                SELECT u.user_id, u.personal, u.first_name_latin, u.last_name_latin, u.middle_name_latin, u.version,
                       u.created_at, u.updated_at, s.settings
                FROM user_profile.users u JOIN user_profile.user_settings s USING (user_id) WHERE user_id = ?
                """, (rs, row) -> profile(rs), id.value()).stream().findFirst();
    }

    @Override public Optional<UserProfile> lock(UserId id) {
        // Wait for a concurrent writer before starting the JOIN snapshot. A locking JOIN can combine a new users.version
        // with stale settings under READ COMMITTED when its users row was concurrently updated.
        var rows = jdbc.query("SELECT user_id FROM user_profile.users WHERE user_id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), id.value());
        return rows.isEmpty() ? Optional.empty() : find(id);
    }

    @Override public boolean add(UserProfile profile) {
        int inserted = jdbc.update("""
                INSERT INTO user_profile.users (user_id, personal, first_name_latin, last_name_latin, middle_name_latin,
                    version, created_at, updated_at)
                VALUES (?, ?::jsonb, ?, ?, ?, ?, ?, ?) ON CONFLICT (user_id) DO NOTHING
                """, profile.id().value(), ProfileJson.personal(profile.personal()), profile.firstNameLatin(),
                profile.lastNameLatin(), profile.middleNameLatin(), profile.version(), Timestamp.from(profile.createdAt()),
                Timestamp.from(profile.updatedAt()));
        if (inserted == 0) return false;
        jdbc.update("INSERT INTO user_profile.user_settings (user_id, settings) VALUES (?, ?::jsonb)",
                profile.id().value(), ProfileJson.settings(profile.settings()));
        return true;
    }

    @Override public void update(UserProfile profile) {
        jdbc.update("""
                UPDATE user_profile.users SET personal = ?::jsonb, first_name_latin = ?, last_name_latin = ?,
                    middle_name_latin = ?, version = ?, updated_at = ? WHERE user_id = ?
                """, ProfileJson.personal(profile.personal()), profile.firstNameLatin(), profile.lastNameLatin(),
                profile.middleNameLatin(), profile.version(), Timestamp.from(profile.updatedAt()), profile.id().value());
        jdbc.update("UPDATE user_profile.user_settings SET settings = ?::jsonb WHERE user_id = ?",
                ProfileJson.settings(profile.settings()), profile.id().value());
    }

    @Override public ProfilePage list(ProfileQuery query) {
        UUID after = query.after() == null ? null : query.after().value();
        String pattern = "%" + query.search().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        var rows = jdbc.query("""
                SELECT user_id, personal, version, updated_at FROM user_profile.users
                WHERE (?::uuid IS NULL OR user_id > ?::uuid)
                  AND (? = '' OR concat_ws(' ', personal->>'firstName', personal->>'lastName',
                    personal->>'middleName', personal->>'email', personal->>'phoneNum') ILIKE ? ESCAPE '!')
                ORDER BY user_id LIMIT ?
                """, (rs, row) -> summary(rs), after, after, query.search(), pattern, query.pageSize() + 1);
        return new ProfilePage(rows.subList(0, Math.min(query.pageSize(), rows.size())), rows.size() > query.pageSize());
    }

    private static UserProfile profile(ResultSet rs) throws SQLException {
        return UserProfile.restore(new UserId(rs.getObject("user_id", UUID.class)), ProfileJson.personal(rs.getString("personal")),
                ProfileJson.settings(rs.getString("settings")), rs.getString("first_name_latin"), rs.getString("last_name_latin"),
                rs.getString("middle_name_latin"), rs.getLong("version"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    private static ProfileSummary summary(ResultSet rs) throws SQLException {
        var personal = ProfileJson.personal(rs.getString("personal"));
        return new ProfileSummary(new UserId(rs.getObject("user_id", UUID.class)), personal.firstName(), personal.lastName(),
                personal.middleName(), personal.email(), personal.phoneNum(), rs.getLong("version"),
                rs.getTimestamp("updated_at").toInstant());
    }
}
