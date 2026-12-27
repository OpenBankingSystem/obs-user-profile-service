package ua.obs.userprofile.domain;

/** A failure with a stable, client-visible reason code. The code never carries rejected input. */
public interface FailureCode {
    String code();
}
