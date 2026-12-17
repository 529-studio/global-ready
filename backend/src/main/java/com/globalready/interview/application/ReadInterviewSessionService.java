package com.globalready.interview.application;

import com.globalready.access.infrastructure.AnonymousAccessGrantRepository;
import com.globalready.interview.domain.ExpiredSessionAccessException;
import com.globalready.interview.domain.GrantInvalidException;
import com.globalready.interview.domain.InterviewSession;
import com.globalready.interview.domain.SessionNotFoundException;
import com.globalready.interview.infrastructure.InterviewSessionRepository;
import com.globalready.shared.security.Sha256Hasher;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Single application-level authorisation discovery point for session reads
 * (Issue #6). One read-only transaction performs, in order:
 *
 * <ol>
 *   <li>hash the presented bearer token and resolve the grant by token hash
 *       (plain read, no {@code FOR UPDATE}: a read must not serialise behind
 *       concurrent creations);</li>
 *   <li>reject a missing, malformed, or unknown token with 401
 *       {@code GRANT_INVALID};</li>
 *   <li>load the grant-bound session and verify the requested id belongs to
 *       this grant — a valid unbound grant, a foreign id, and a nonexistent
 *       id all collapse into the same {@link SessionNotFoundException}
 *       (non-enumerating 404 {@code SESSION_NOT_FOUND});</li>
 *   <li>rehydrate the aggregate and call {@link InterviewSession#assertAccessible(Clock)}
 *       so the domain invariant from Issue #2 governs effective expiry
 *       ({@code now >= expiresAt}); the caught
 *       {@link ExpiredSessionAccessException} maps to the same 404, because
 *       revealing expiry would confirm that the row exists.</li>
 * </ol>
 *
 * <p>The guard runs before any summary mapping, so no caller can obtain a
 * session value before the ownership and expiry checks. The transaction is
 * {@code readOnly}: the read never refreshes expiry, mutates, or deletes the
 * row. Raw tokens never reach persistence or logs.</p>
 */
@Service
public class ReadInterviewSessionService implements ReadInterviewSessionUseCase {

    private final AnonymousAccessGrantRepository grantRepository;
    private final InterviewSessionRepository sessionRepository;
    private final Clock clock;

    public ReadInterviewSessionService(
            AnonymousAccessGrantRepository grantRepository,
            InterviewSessionRepository sessionRepository,
            Clock clock) {
        this.grantRepository = grantRepository;
        this.sessionRepository = sessionRepository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public OwnedSessionSummary readOwnedSummary(String rawBearerToken, long requestedSessionId) {
        if (rawBearerToken == null || rawBearerToken.isBlank()) {
            throw new GrantInvalidException();
        }

        var grant = grantRepository.findByTokenHash(Sha256Hasher.sha256Hex(rawBearerToken))
                .orElseThrow(GrantInvalidException::new);

        var session = sessionRepository.findByGrantId(grant.getId())
                // Unbound grant: identical 404 as a foreign or nonexistent id.
                .orElseThrow(SessionNotFoundException::new);
        if (!session.getId().equals(requestedSessionId)) {
            // Foreign session: identical 404, no existence information.
            throw new SessionNotFoundException();
        }

        InterviewSession domain;
        try {
            domain = session.toDomain();
            // Domain guard runs before any summary mapping; the full
            // aggregate invariants from Issue #2 apply on every read.
            domain.assertAccessible(clock);
        } catch (ExpiredSessionAccessException expired) {
            // now >= expiresAt: the row still exists but is inaccessible;
            // expiry is reported as the same non-enumerating 404.
            throw new SessionNotFoundException();
        }
        return new OwnedSessionSummary(
                domain.id(),
                domain.state().name(),
                domain.mode().name(),
                domain.maxTurns(),
                domain.answeredTurnCount(),
                domain.createdAt(),
                domain.expiresAt());
    }
}
