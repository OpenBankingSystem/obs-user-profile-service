package ua.obs.userprofile.domain;

/** An aggregate with optimistic locking: every effective change increments the version by one. */
public interface Versioned {
    long version();
}
