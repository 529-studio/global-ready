package com.globalready.interview.application;

/**
 * Replaces the complete candidate context of the caller's owned, unexpired
 * DRAFT session under optimistic version protection (docs §5.2 PATCH).
 * No idempotency key is required because the request replaces the complete
 * context.
 *
 * <p>The implementation performs the authorisation discovery of Issue #6,
 * compares the caller's {@code expectedVersion} with the persisted version,
 * runs the approved aggregate transition, applies the domain result to the
 * managed entity, and commits everything in one short transaction. The JPA
 * {@code @Version} check is the concurrency backstop: a writer that loses a
 * race is rejected with the same stable conflict.</p>
 */
public interface EditInterviewSessionContextUseCase {

    /**
     * @param rawBearerToken the raw anonymous bearer token as presented; it
     *        is hashed for the grant lookup and never persisted or logged
     * @param requestedSessionId the session identifier from the request path
     * @throws com.globalready.interview.domain.GrantInvalidException when the
     *         bearer is missing, malformed, or unknown (non-enumerating 401)
     * @throws com.globalready.interview.domain.SessionNotFoundException when
     *         the grant is unbound, the session does not exist, belongs to
     *         another grant, or is effectively expired (one stable 404)
     * @throws com.globalready.interview.domain.SessionVersionConflictException
     *         when the expected version is stale or a concurrent write won
     *         (stable 409)
     * @throws com.globalready.interview.domain.InvalidSessionTransitionException
     *         when the session is no longer DRAFT (stable 409)
     * @throws com.globalready.interview.domain.InvalidCandidateContextException
     *         when the replacement context violates validation (stable 422)
     */
    VersionedSessionSummary editOwnedContext(
            ContextEditRequest request, String rawBearerToken, long requestedSessionId);

    /**
     * The complete replacement context. A {@code null} job description text
     * clears the stored value; whitespace-only text normalises to null.
     */
    record ContextEditRequest(
            String targetRole, String profileText, String jobDescriptionText,
            long expectedVersion) {
    }

    /**
     * The write-path summary: the seven M2 summary fields plus the optimistic
     * version (recorded Issue #7 decision; the GET summary stays seven
     * fields).
     */
    record VersionedSessionSummary(
            long id,
            String state,
            String mode,
            int maxTurns,
            int answeredTurnCount,
            java.time.Instant createdAt,
            java.time.Instant expiresAt,
            long version) {
    }
}
