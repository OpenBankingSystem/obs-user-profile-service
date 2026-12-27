-- Each application includes this template in its OWN Flyway migration, replacing user_profile.
-- No rows are automatically deleted or dead-lettered. Operational retention is a separate policy.
CREATE TABLE user_profile.messaging_outbox (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    message_id UUID NOT NULL UNIQUE,
    workflow_id UUID NOT NULL,
    envelope TEXT NOT NULL CHECK (octet_length(envelope) <= 1048576),
    fingerprint CHAR(64) NOT NULL,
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
CREATE INDEX messaging_outbox_due ON user_profile.messaging_outbox (available_at,sequence) WHERE state <> 'PUBLISHED';
CREATE INDEX messaging_outbox_workflow ON user_profile.messaging_outbox (workflow_id,sequence) WHERE state <> 'PUBLISHED';

CREATE TABLE user_profile.messaging_inbox (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    message_id UUID NOT NULL UNIQUE,
    workflow_id UUID NOT NULL,
    command_id UUID NOT NULL,
    envelope TEXT NOT NULL CHECK (octet_length(envelope) <= 1048576),
    fingerprint CHAR(64) NOT NULL,
    reply_id UUID NOT NULL UNIQUE,
    state VARCHAR(12) NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING','LEASED','COMPLETED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    available_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    lease_owner UUID,
    lease_until TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    CHECK ((state = 'LEASED') = (lease_owner IS NOT NULL AND lease_until IS NOT NULL)),
    CHECK ((state = 'COMPLETED') = (completed_at IS NOT NULL))
);
CREATE INDEX messaging_inbox_due ON user_profile.messaging_inbox (available_at,sequence) WHERE state <> 'COMPLETED';
CREATE INDEX messaging_inbox_workflow ON user_profile.messaging_inbox (workflow_id,sequence) WHERE state <> 'COMPLETED';
