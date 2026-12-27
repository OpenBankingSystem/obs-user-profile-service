package ua.obs.userprofile.interfaces.grpc;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import ua.obs.userprofile.domain.InvalidValue;
import ua.obs.userprofile.domain.UserId;

/** Query-bound keyset position, never an authorization token or a trusted claim. */
final class UserListCursor {
    private UserListCursor() { }

    /** Null for the first page. */
    static UserId decode(String token, int pageSize, String search) {
        if (token.isEmpty()) return null;
        if (token.length() > 128) throw new InvalidValue();
        try {
            byte[] raw = Base64.getUrlDecoder().decode(token);
            if (raw.length != 53) throw new InvalidValue();
            var payload = ByteBuffer.wrap(raw);
            if (payload.get() != 1 || payload.getInt() != pageSize) throw new InvalidValue();
            byte[] query = new byte[32];
            payload.get(query);
            if (!MessageDigest.isEqual(query, digest(search))) throw new InvalidValue();
            return new UserId(new java.util.UUID(payload.getLong(), payload.getLong()));
        } catch (IllegalArgumentException e) {
            throw new InvalidValue();
        }
    }

    static String encode(int pageSize, String search, UserId after) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(ByteBuffer.allocate(53)
                .put((byte) 1).putInt(pageSize).put(digest(search))
                .putLong(after.value().getMostSignificantBits()).putLong(after.value().getLeastSignificantBits()).array());
    }

    private static byte[] digest(String search) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(search.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
