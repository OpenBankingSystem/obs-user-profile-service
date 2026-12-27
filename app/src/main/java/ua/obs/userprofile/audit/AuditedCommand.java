package ua.obs.userprofile.audit;

/** Audit metadata a mutation declares about itself, read by the failure boundary and by the success hook alike. */
public interface AuditedCommand {
    /** Service-specific UPPER_SNAKE_CASE action, e.g. USER_PROFILE_UPDATED. */
    String auditAction();

    /** Generic kind of the action: CREATE or UPDATE. */
    String auditOperation();

    String auditResourceType();

    String auditResourceId();
}
