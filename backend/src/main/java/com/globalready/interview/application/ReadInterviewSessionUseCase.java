package com.globalready.interview.application;

/**
 * Reads the owned, unexpired M2 session summary for the caller's grant
 * (docs §5.2 GET). The authorisation discovery point hashes the presented
 * bearer token, verifies grant/session binding, and enforces the domain
 * expiry rule before any summary value leaves the boundary.
 *
 * <p>The read is read-only: it never mutates, refreshes, or deletes the
 * session, and it takes no idempotency key.</p>
 */
public interface ReadInterviewSessionUseCase {

    /**
     * Resolves the summary of the requested session for the presented
     * bearer token.
     *
     * @param rawBearerToken the raw anonymous bearer token as presented; it
     *        is hashed for the grant lookup and never persisted or logged
     * @param requestedSessionId the session identifier from the request path
     * @throws com.globalready.interview.domain.GrantInvalidException when the
     *         bearer is missing, malformed, or unknown (non-enumerating 401)
     * @throws com.globalready.interview.domain.SessionNotFoundException when
     *         the grant is unbound, the session does not exist, belongs to
     *         another grant, or is effectively expired (one stable 404)
     */
    OwnedSessionSummary readOwnedSummary(String rawBearerToken, long requestedSessionId);

    /**
     * The M2 read-only summary: exactly the seven documented fields of the
     * creation contract. Context text, token metadata, hashes, fingerprints,
     * and persistence-only fields are never exposed.
     */
    record OwnedSessionSummary(
            long id,
            String state,
            String mode,
            int maxTurns,
            int answeredTurnCount,
            java.time.Instant createdAt,
            java.time.Instant expiresAt) {
    }
}
