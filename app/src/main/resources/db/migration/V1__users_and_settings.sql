CREATE TABLE users (
    user_id uuid PRIMARY KEY,
    personal jsonb NOT NULL CHECK (jsonb_typeof(personal) = 'object'),
    first_name_latin varchar(400) NOT NULL,
    last_name_latin varchar(400) NOT NULL,
    middle_name_latin varchar(400) NOT NULL,
    version bigint NOT NULL CHECK (version > 0),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);
CREATE TABLE user_settings (
    user_id uuid PRIMARY KEY REFERENCES users(user_id),
    settings jsonb NOT NULL CHECK (jsonb_typeof(settings) = 'object')
);
CREATE TABLE mutation_requests (
    caller varchar(512) NOT NULL,
    idempotency_key varchar(128) NOT NULL,
    request_digest bytea NOT NULL,
    response bytea NOT NULL,
    created_at timestamptz NOT NULL,
    PRIMARY KEY (caller, idempotency_key)
);
CREATE TABLE audit_records (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    caller varchar(512) NOT NULL,
    user_id uuid NOT NULL,
    operation varchar(40) NOT NULL,
    version bigint NOT NULL,
    occurred_at timestamptz NOT NULL
);
