-- Issue #5: idempotent session creation binding.
-- Adds session-creation idempotency metadata to anonymous_access_grant:
--   session_creation_idempotency_key_hash  SHA-256 hex of the presented
--                                          Idempotency-Key (stored only as a
--                                          hash; raw keys never persisted).
--   session_creation_request_fingerprint   SHA-256 hex of the canonicalised
--                                          relevant request input.
-- Both are nullable: null while the grant is unbound, set together with the
-- session insert in the creation transaction. The one-to-one binding itself
-- remains interview_session.grant_id (unique FK added in V1); no second
-- session_id column is added to avoid double bookkeeping. Raw tokens, raw
-- keys, and candidate text never enter any column.
alter table anonymous_access_grant
    add column session_creation_idempotency_key_hash varchar(64),
    add column session_creation_request_fingerprint varchar(64);
