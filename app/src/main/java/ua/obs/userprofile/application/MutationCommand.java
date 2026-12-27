package ua.obs.userprofile.application;

import ua.obs.userprofile.audit.AuditedCommand;
import ua.obs.userprofile.domain.UserId;

/** A state change that is idempotent per caller and key, recorded locally and audited. */
public interface MutationCommand extends AuditedCommand {
    /** Stored with the local record and part of the fingerprint, so one key never replays another operation. */
    String operation();

    /** The person whose data changes. */
    UserId subject();

    /** Identical for requests with the same content, whatever order the caller listed fields in. */
    RequestFingerprint fingerprint();

    @Override default String auditResourceId() {
        return subject().toString();
    }
}
