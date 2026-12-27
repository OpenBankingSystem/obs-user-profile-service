CREATE TABLE user_profile.audit_outbox (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    partition_key VARCHAR(200) NOT NULL,
    payload TEXT NOT NULL CHECK (octet_length(payload) <= 65536),
    state VARCHAR(12) NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING','LEASED','PUBLISHED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    available_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    lease_owner UUID,
    lease_until TIMESTAMPTZ,
    published_at TIMESTAMPTZ,
    CHECK ((state = 'LEASED') = (lease_owner IS NOT NULL AND lease_until IS NOT NULL)),
    CHECK ((state = 'PUBLISHED') = (published_at IS NOT NULL))
);
CREATE INDEX audit_outbox_due ON user_profile.audit_outbox (available_at,sequence) WHERE state <> 'PUBLISHED';
CREATE INDEX audit_outbox_key ON user_profile.audit_outbox (partition_key,sequence) WHERE state <> 'PUBLISHED';
