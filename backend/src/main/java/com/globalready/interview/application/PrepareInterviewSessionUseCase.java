package com.globalready.interview.application;

/**
 * Prepares the caller's owned, unexpired DRAFT session (docs §5.2 POST
 * prepare): validates the current context, freezes it exactly once, and
 * transitions DRAFT to READY in one short transaction. No idempotency key.
 *
 * <p>Repeated prepare in READY is idempotent: it returns the current READY
 * result without any mutation (recorded Issue #7 decision), so the freeze
 * stamp can never move to a later instant.</p>
 */
public interface PrepareInterviewSessionUseCase {

    /**
     * @param rawBearerToken the raw anonymous bearer token as presented; it
     *        is hashed for the grant lookup and never persisted or logged
     * @param requestedSessionId the session identifier from the request path
     * @throws com.globalready.interview.domain.GrantInvalidException when the
     *         bearer is missing, malformed, or unknown (non-enumerating 401)
     * @throws com.globalready.interview.domain.SessionNotFoundException when
     *         the grant is unbound, the session does not exist, belongs to
     *         another grant, or is effectively expired (one stable 404)
     * @throws com.globalready.interview.domain.InvalidCandidateContextException
     *         when the stored context fails validation (stable 422)
     * @throws com.globalready.interview.domain.InvalidSessionTransitionException
     *         when the session is in a state that cannot prepare (stable 409;
     *         the READY replay is handled inside the use case instead)
     */
    EditInterviewSessionContextUseCase.VersionedSessionSummary prepareOwnedSession(
            String rawBearerToken, long requestedSessionId);
}
