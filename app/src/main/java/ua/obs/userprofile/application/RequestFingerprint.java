package ua.obs.userprofile.application;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/** SHA-256 over the operation and every request value, each length-prefixed so no two requests share an encoding. */
public final class RequestFingerprint {
    private final byte[] digest;

    private RequestFingerprint(byte[] digest) {
        this.digest = digest;
    }

    public static Builder of(String operation) {
        return new Builder().add(operation);
    }

    public static RequestFingerprint restore(byte[] digest) {
        return new RequestFingerprint(digest.clone());
    }

    public byte[] bytes() {
        return digest.clone();
    }

    @Override public boolean equals(Object other) {
        return other instanceof RequestFingerprint that && MessageDigest.isEqual(digest, that.digest);
    }

    @Override public int hashCode() {
        return Arrays.hashCode(digest);
    }

    public static final class Builder {
        private final MessageDigest hash;

        private Builder() {
            try {
                hash = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException ex) {
                throw new IllegalStateException(ex);
            }
        }

        /** A null value is encoded apart from the empty string. */
        public Builder add(String value) {
            if (value == null) {
                hash.update(ByteBuffer.allocate(4).putInt(-1).array());
                return this;
            }
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            hash.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
            hash.update(bytes);
            return this;
        }

        public Builder add(long value) {
            return add(Long.toString(value));
        }

        public RequestFingerprint build() {
            return new RequestFingerprint(hash.digest());
        }
    }
}
