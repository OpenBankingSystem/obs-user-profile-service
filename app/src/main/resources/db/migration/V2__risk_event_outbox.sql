-- Contact changes for the anti-fraud service, written in the profile update transaction and delivered at least
-- once by RiskEventDispatcher. The payload is the anti-fraud request keyed by this row's id; it may carry the
-- new phone, which anti-fraud only fingerprints. Delivered rows are deleted after a week.
CREATE TABLE user_profile.risk_event_outbox (
    id uuid PRIMARY KEY,
    payload bytea NOT NULL,
    created_at timestamptz NOT NULL,
    attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at timestamptz NOT NULL,
    delivered_at timestamptz,
    failed_at timestamptz,
    last_error varchar(64),
    CHECK (delivered_at IS NULL OR failed_at IS NULL)
);
CREATE INDEX risk_event_outbox_due_idx ON user_profile.risk_event_outbox (next_attempt_at) WHERE delivered_at IS NULL AND failed_at IS NULL;
