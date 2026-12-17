package com.globalready.interview.application;

import com.globalready.interview.domain.InterviewSessionState;
import com.globalready.interview.domain.SessionVersionConflictException;
import com.globalready.interview.infrastructure.InterviewSessionEntity;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Prepares the caller's owned, unexpired DRAFT session in ONE short
 * transaction (docs §5.2 POST prepare, Issue #7): the validated aggregate
 * freezes the context exactly once at the clock's instant and transitions
 * DRAFT to READY, then the domain result is applied to the MANAGED entity
 * (state, context embeddable including the freeze stamp) and flushed so the
 * {@code @Version} UPDATE lands inside the same transaction.
 *
 * <p>Repeated prepare in READY is idempotent: the current READY summary is
 * returned without any mutation, so the freeze stamp can never move to a
 * later instant (recorded Issue #7 replay decision). A state that cannot
 * prepare raises the domain transition conflict; a stored context that fails
 * validation fails closed with 422 and leaves the row DRAFT and unfrozen.
 * Candidate text never reaches logs.</p>
 */
@Service
public class PrepareInterviewSessionService implements PrepareInterviewSessionUseCase {

    private final OwnedSessionWriterDiscovery discovery;

    public PrepareInterviewSessionService(OwnedSessionWriterDiscovery discovery) {
        this.discovery = discovery;
    }

    @Override
    @Transactional
    public EditInterviewSessionContextUseCase.VersionedSessionSummary prepareOwnedSession(
            String rawBearerToken, long requestedSessionId) {
        var writable = discovery.resolve(rawBearerToken, requestedSessionId);
        var entity = writable.entity();

        // Idempotent replay (recorded Issue #7 decision): a READY session is
        // already frozen; return the existing result without any mutation so
        // the freeze stamp stays the original one.
        if (entity.getState() == InterviewSessionState.READY) {
            return EditInterviewSessionContextService.toVersionedSummary(entity);
        }

        var domain = writable.domain();
        // A rejected prepare changed nothing on the aggregate, so nothing can
        // flush: the persisted row stays DRAFT and unfrozen.
        domain.prepare(discovery.clock());

        entity.applyDomainUpdate(domain);
        try {
            discovery.saveAndFlush(entity);
        } catch (OptimisticLockingFailureException lost) {
            // A concurrent prepare already froze and readied the row; the
            // loser reports the same idempotent replay semantics would hide
            // it, but the loser's own version expectation is stale, so the
            // optimistic conflict is the honest outcome.
            throw new SessionVersionConflictException();
        }
        return EditInterviewSessionContextService.toVersionedSummary(entity);
    }
}
