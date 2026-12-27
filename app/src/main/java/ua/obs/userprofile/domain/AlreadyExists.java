package ua.obs.userprofile.domain;

public final class AlreadyExists extends Rejection {
    private AlreadyExists(String code) {
        super(code);
    }

    public static AlreadyExists user() {
        return new AlreadyExists("USER_EXISTS");
    }
}
