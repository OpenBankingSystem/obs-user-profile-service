package ua.obs.userprofile.domain;

public final class NotFound extends Rejection {
    private NotFound(String code) {
        super(code);
    }

    public static NotFound user() {
        return new NotFound("USER_NOT_FOUND");
    }
}
