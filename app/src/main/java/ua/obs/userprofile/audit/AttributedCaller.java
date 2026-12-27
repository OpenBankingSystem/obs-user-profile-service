package ua.obs.userprofile.audit;

/** A caller its adapter has already authenticated. The audit actor is taken only from here, never from a payload. */
public interface AttributedCaller {
    AuditContext auditContext();
}
