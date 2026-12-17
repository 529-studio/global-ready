package com.globalready.interview.application;

import com.globalready.access.infrastructure.AnonymousAccessGrantRepository;
import com.globalready.interview.domain.ExpiredSessionAccessException;
import com.globalready.interview.domain.GrantInvalidException;
import com.globalready.interview.domain.InterviewSession;
import com.globalready.interview.domain.SessionNotFoundException;
import com.globalready.interview.infrastructure.InterviewSessionEntity;
import com.globalready.interview.infrastructure.InterviewSessionRepository;
import com.globalready.shared.security.Sha256Hasher;
import java.time.Clock;
import org.springframework.stereotype.Component;

/**
 * Shared authorisation discovery for owned session write operations
 * (Issues #6/#7). Given the presented bearer token and the requested session
 * id, resolves the single managed session entity the caller may touch:
 *
 * <ol>
 *   <li>hash the bearer token and resolve the grant by token hash;</li>
 *   <li>reject a missing, malformed, or unknown token with 401
 *       {@code GRANT_INVALID};</li>
 *   <li>load the grant-bound session and verify the requested id belongs to
 *       this grant — a valid unbound grant, a foreign id, and a nonexistent
 *       id all collapse into the same {@link SessionNotFoundException}
 *       (non-enumerating 404 {@code SESSION_NOT_FOUND});</li>
 *   <li>rehydrate the aggregate and call {@link InterviewSession#assertAccessible(Clock)}
 *       so the domain invariant from Issue #2 governs effective expiry; the
 *       caught {@link ExpiredSessionAccessException} maps to the same 404.</li>
 * </ol>
 *
 * <p>The guard runs before any caller-supplied payload is examined or any
 * sensitive field is touched. The returned entity stays managed inside the
 * caller's transaction so the {@code @Version} backstop applies to the
 * subsequent UPDATE. Raw tokens never reach persistence or logs.</p>
 */
@Component
class OwnedSessionWriterDiscovery {

    private final AnonymousAccessGrantRepository grantRepository;
    private final InterviewSessionRepository sessionRepository;
    private final Clock clock;

    OwnedSessionWriterDiscovery(
            AnonymousAccessGrantRepository grantRepository,
            InterviewSessionRepository sessionRepository,
            Clock clock) {
        this.grantRepository = grantRepository;
        this.sessionRepository = sessionRepository;
        this.clock = clock;
    }

    /**
     * Resolves the owned managed session entity, or throws one of the three
     * stable authorisation exceptions. The domain result is rehydrated from
     * the same managed row so mapping stays honest.
     */
    OwnedWritableSession resolve(String rawBearerToken, long requestedSessionId) {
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
            // Domain guard runs before any payload work; the full aggregate
            // invariants from Issue #2 apply on every write as well.
            domain.assertAccessible(clock);
        } catch (ExpiredSessionAccessException expired) {
            // now >= expiresAt: the row still exists but is inaccessible;
            // expiry is reported as the same non-enumerating 404.
            throw new SessionNotFoundException();
        }
        return new OwnedWritableSession(session, domain);
    }

    /** The injected application clock, read exactly once per operation. */
    Clock clock() {
        return clock;
    }

    /**
     * Flushes the managed entity inside the caller's transaction so the
     * {@code @Version} UPDATE lands before the commit boundary.
     */
    void saveAndFlush(InterviewSessionEntity entity) {
        sessionRepository.saveAndFlush(entity);
    }

    /**
     * The managed entity plus the rehydrated domain aggregate of the one
     * session this grant owns and may write.
     */
    record OwnedWritableSession(
            InterviewSessionEntity entity, InterviewSession domain) {
    }
}
