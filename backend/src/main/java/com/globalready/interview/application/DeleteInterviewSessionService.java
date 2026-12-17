package com.globalready.interview.application;

import com.globalready.access.infrastructure.AnonymousAccessGrantRepository;
import com.globalready.interview.domain.GrantInvalidException;
import com.globalready.interview.domain.SessionNotFoundException;
import com.globalready.interview.infrastructure.InterviewSessionRepository;
import com.globalready.shared.security.Sha256Hasher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes the caller's owned, unexpired M2 session together with its bound
 * access grant in ONE short transaction (docs §5.2 DELETE, Issue #8):
 *
 * <ol>
 *   <li>authorisation discovery via the shared Issue #7
 *       {@link OwnedSessionWriterDiscovery}: hash the bearer token, resolve
 *       the grant by token hash with {@code SELECT ... FOR UPDATE} (the
 *       delete also writes, so the same pessimistic serialisation as
 *       creation applies), load the grant-bound session, verify the
 *       requested id belongs to this grant, and run the domain
 *       {@code assertAccessible(clock)} expiry guard. A missing/malformed/
 *       unknown token is 401 {@code GRANT_INVALID}; an unbound grant, a
 *       foreign id, a nonexistent id, and an effectively expired session all
 *       collapse into the same non-enumerating 404
 *       {@code SESSION_NOT_FOUND} as in Issues #6/#7 — expired retained
 *       sessions are never purged by this endpoint (physical purge stays
 *       deferred to M6);</li>
 *   <li>removal: BOTH entities are deleted explicitly inside the same
 *       transaction — the session row and the bound grant row. The grant
 *       also carries the session-creation idempotency metadata (V2 columns),
 *       so removing it removes the idempotency data with it; nothing is
 *       orphaned. The V1 {@code ON DELETE CASCADE} from grant to session
 *       would remove the session row as a side effect of the grant delete,
 *       but the session delete is issued explicitly so the removal does not
 *       depend on the cascade, and both repositories are flushed to prove
 *       both rows are really gone before the commit.</li>
 * </ol>
 *
 * <p>Recorded repeated-delete outcome (owner-delegated decision, Issue #8):
 * after a successful deletion the token's grant no longer exists, so a
 * replayed DELETE with the same token fails grant resolution and returns the
 * byte-identical 401 {@code GRANT_INVALID} of any unknown token. That
 * response is non-enumerating by construction — it is identical to the
 * response for a token that was never issued and reveals nothing about past
 * sessions. The "204 or non-enumerating 404 on repetition" clause of the
 * canonical contract refers to replay recognition while recognition is
 * still possible; here the spec itself mandates grant deletion ("post-delete
 * token can no longer authorise any request"), so replay recognition can no
 * longer occur and the safe 401 is the honest, non-enumerating outcome.
 * DELETE takes no operation-specific idempotency key.</p>
 *
 * <p>Raw tokens, hashes, and candidate text never reach logs or error
 * responses; the ProblemDetail shapes are exactly those of Issues #6/#7.</p>
 */
@Service
public class DeleteInterviewSessionService implements DeleteInterviewSessionUseCase {

    private final OwnedSessionWriterDiscovery discovery;
    private final AnonymousAccessGrantRepository grantRepository;
    private final InterviewSessionRepository sessionRepository;

    public DeleteInterviewSessionService(
            OwnedSessionWriterDiscovery discovery,
            AnonymousAccessGrantRepository grantRepository,
            InterviewSessionRepository sessionRepository) {
        this.discovery = discovery;
        this.grantRepository = grantRepository;
        this.sessionRepository = sessionRepository;
    }

    @Override
    @Transactional
    public void deleteOwnedSession(String rawBearerToken, long requestedSessionId) {
        // Discovery under the pessimistic grant lock: bad bearer → 401,
        // foreign/unbound/nonexistent/expired → the one stable 404.
        var writable = discovery.resolve(rawBearerToken, requestedSessionId);
        var sessionEntity = writable.entity();

        // Explicit removal of both rows in one transaction. The grant is the
        // authorisation AND carries the creation-idempotency metadata (V2),
        // so deleting it removes the token's ability to authorise anything
        // and the idempotency data together with the session.
        var grantEntity = grantRepository
                .findByTokenHashForUpdate(
                        Sha256Hasher.sha256Hex(rawBearerToken))
                .orElseThrow(GrantInvalidException::new);
        if (!grantEntity.getId().equals(sessionEntity.getGrantId())) {
            // Defensive binding re-check (discovery already guarantees this
            // via findByGrantId); fail closed rather than delete blindly.
            throw new SessionNotFoundException();
        }
        sessionRepository.delete(sessionEntity);
        grantRepository.delete(grantEntity);
        sessionRepository.flush();
        grantRepository.flush();
    }
}
