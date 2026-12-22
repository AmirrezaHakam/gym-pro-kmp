CREATE TABLE scoped_idempotency_keys (
    staff_id        TEXT NOT NULL REFERENCES staff_users(id),
    endpoint        TEXT NOT NULL,
    idempotency_key TEXT NOT NULL,
    request_hash    TEXT NOT NULL,
    state           TEXT NOT NULL CHECK (state IN ('IN_PROGRESS', 'COMPLETED', 'FAILED', 'AMBIGUOUS')),
    response_status INTEGER,
    response_body   TEXT,
    created_at_ms   BIGINT NOT NULL,
    PRIMARY KEY (staff_id, endpoint, idempotency_key),
    CHECK ((response_status IS NULL) = (response_body IS NULL)),
    CHECK (state <> 'IN_PROGRESS' OR response_status IS NULL)
);

INSERT INTO scoped_idempotency_keys (
    staff_id, endpoint, idempotency_key, request_hash, state,
    response_status, response_body, created_at_ms
)
SELECT staff_id, endpoint, idempotency_key, request_hash, 'COMPLETED',
       response_status, response_body, created_at_ms
FROM idempotency_keys;
