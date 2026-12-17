package com.globalready.interview.application;

import com.globalready.interview.domain.GrantInvalidException;
import com.globalready.interview.domain.InvalidCandidateContextException;
import com.globalready.interview.domain.InvalidSessionTransitionException;
import com.globalready.interview.domain.InterviewSession;
import com.globalready.interview.domain.SessionVersionConflictException;
import com.globalready.interview.infrastructure.InterviewSessionEntity;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Replaces the complete context of the caller's owned, unexpired DRAFT
 * session in ONE short transaction (docs §5.2 PATCH, Issue #7):
 *
 * <ol>
 *   <li>authorisation discovery (hash bearer → grant → bound session →
 *       ownership → domain expiry guard);</li>
 *   <li>cheap optimistic pre-check: a caller-supplied
 *       {@code expectedVersion} that already differs from the persisted
 *       version fails fast with 409 {@code SESSION_VERSION_CONFLICT} before
 *       any domain work;</li>
 *   <li>domain transition: the validated aggregate
 *       {@link InterviewSession#editContext} rejects non-DRAFT states (409
 *       {@code SESSION_INVALID_STATE}) and invalid replacement context (422
 *       {@code SESSION_CONTEXT_INVALID});</li>
 *   <li>update mapping: the domain result is applied to the MANAGED entity
 *       via {@link InterviewSessionEntity#applyDomainUpdate} so JPA issues
 *       one UPDATE guarded by the loaded {@code @Version};</li>
 *   <li>flush: a losing concurrent writer surfaces as an
 *       optimistic-locking failure and maps to the same stable 409
 *       conflict.</li>
 * </ol>
 *
 * <p>The pre-check is an optimisation only; the {@code @Version} column is
 * the authoritative backstop. A rejected edit leaves the persisted row
 * unchanged. Fixed mode/maxTurns/expiry are never patchable, and candidate
 * text never reaches logs.</p>
 */
@Service
public class EditInterviewSessionContextService implements EditInterviewSessionContextUseCase {

    private final OwnedSessionWriterDiscovery discovery;

    public EditInterviewSessionContextService(OwnedSessionWriterDiscovery discovery) {
        this.discovery = discovery;
    }

    @Override
    @Transactional
    public VersionedSessionSummary editOwnedContext(
            ContextEditRequest request, String rawBearerToken, long requestedSessionId) {
        if (rawBearerToken == null || rawBearerToken.isBlank()) {
            throw new GrantInvalidException();
        }

        var writable = discovery.resolve(rawBearerToken, requestedSessionId);
        var entity = writable.entity();

        // Cheap optimistic pre-check before any domain work; the @Version
        // check at flush time remains the authoritative backstop.
        if (entity.getVersion() == null || entity.getVersion() != request.expectedVersion()) {
            throw new SessionVersionConflictException();
        }

        var domain = writable.domain();
        // A rejected edit changed nothing on the aggregate, so nothing can
        // flush: the persisted row stays unchanged.
        domain.editContext(
                discovery.clock(), request.targetRole(), request.profileText(),
                request.jobDescriptionText());

        entity.applyDomainUpdate(domain);
        try {
            discovery.saveAndFlush(entity);
        } catch (OptimisticLockingFailureException lost) {
            // A concurrent writer committed first: the loaded version no
            // longer matches the row. Same stable conflict as the pre-check.
            throw new SessionVersionConflictException();
        }
        return toVersionedSummary(entity);
    }

    /** Maps the updated managed entity onto the public versioned summary. */
    static VersionedSessionSummary toVersionedSummary(InterviewSessionEntity entity) {
        return new VersionedSessionSummary(
                entity.getId(),
                entity.getState().name(),
                entity.getMode().name(),
                entity.getMaxTurns(),
                entity.getAnsweredTurnCount(),
                entity.getCreatedAt(),
                entity.getExpiresAt(),
                entity.getVersion());
    }
}
