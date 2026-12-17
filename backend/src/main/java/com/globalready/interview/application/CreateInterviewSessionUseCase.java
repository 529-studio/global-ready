package com.globalready.interview.application;

/**
 * Creates exactly one DRAFT interview session for a valid unbound access
 * grant, atomically binding the grant and storing the operation's
 * idempotency metadata (hash + fingerprint) on the grant row.
 * Implementations commit creation, binding, and idempotency metadata in
 * one short transaction. Returns whether the call created the session
 * (201) or replayed an existing bound session (200, recorded decision).
 */
public interface CreateInterviewSessionUseCase {

    /**
     * @param rawBearerToken the raw anonymous bearer token as presented; it is
     *        hashed for the grant lookup and never persisted or logged
     * @param idempotencyKey the raw operation-specific key as presented; it is
     *        hashed before storage and never persisted or logged
     */
    CreatedOrReplayed createReturningOutcome(
            CreateSessionRequest request, String rawBearerToken, String idempotencyKey);

    /**
     * The complete validated creation payload. Field order is fixed for
     * fingerprint canonicalisation.
     */
    record CreateSessionRequest(String targetRole, String profileText, String jobDescriptionText) {
    }

    /** Creation result: the session and whether the call was a replay. */
    record CreatedOrReplayed(
            com.globalready.interview.domain.InterviewSession session, boolean replayed) {
    }
}
