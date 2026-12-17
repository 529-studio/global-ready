package com.globalready.interview.application;

/**
 * Deletes the caller's owned, unexpired M2 session together with its bound
 * anonymous access grant in ONE short transaction (docs §5.2 DELETE,
 * Issue #8). No idempotency key is required: the canonical contract states
 * that DELETE does not use a new operation-specific idempotency key, and the
 * recorded replay decision makes replay recognition unnecessary — the bound
 * grant (the authorisation) is deleted atomically with the session, so a
 * replayed DELETE presents a token that no longer resolves and receives the
 * byte-identical 401 {@code GRANT_INVALID} of any unknown token.
 *
 * <p>The implementation performs the authorisation discovery of Issues #6/#7
 * under a pessimistic grant lock, then removes both entities explicitly in
 * the same transaction. Candidate text, raw tokens, and hashes never reach
 * logs or error responses.</p>
 */
public interface DeleteInterviewSessionUseCase {

    /**
     * Deletes the owned session and its bound grant.
     *
     * @param rawBearerToken the raw anonymous bearer token as presented; it
     *        is hashed for the grant lookup and never persisted or logged
     * @param requestedSessionId the session identifier from the request path
     * @throws com.globalready.interview.domain.GrantInvalidException when the
     *        bearer is missing, malformed, unknown, or — after a successful
     *        deletion — no longer resolvable (non-enumerating 401)
     * @throws com.globalready.interview.domain.SessionNotFoundException when
     *        the grant is unbound, the session does not exist, belongs to
     *        another grant, or is effectively expired (one stable 404)
     */
    void deleteOwnedSession(String rawBearerToken, long requestedSessionId);
}
