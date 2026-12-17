package com.globalready.interview.application;

import com.globalready.access.infrastructure.AnonymousAccessGrantRepository;
import com.globalready.interview.domain.GrantAlreadyBoundException;
import com.globalready.interview.domain.GrantExpiredException;
import com.globalready.interview.domain.GrantInvalidException;
import com.globalready.interview.domain.IdempotencyKeyReusedException;
import com.globalready.interview.domain.MissingIdempotencyKeyException;
import com.globalready.interview.domain.InterviewSession;
import com.globalready.interview.infrastructure.InterviewSessionEntity;
import com.globalready.interview.infrastructure.InterviewSessionRepository;
import com.globalready.shared.security.Sha256Hasher;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates a DRAFT session and binds the caller's grant in ONE short
 * transaction:
 *
 * <ol>
 *   <li>resolve the grant by token hash with {@code SELECT ... FOR UPDATE}
 *       so concurrent creations with the same grant serialise;</li>
 *   <li>reject invalid (401), expired (401), or already-bound (409)
 *       grants without revealing other rows;</li>
 *   <li>compare the idempotency metadata stored on the grant: same key hash
 *       + same fingerprint replays the existing session; same key hash +
 *       different fingerprint is 409 IDEMPOTENCY_KEY_REUSED;</li>
 *   <li>create the domain aggregate (DRAFT, expiresAt = createdAt + 24h),
 *       apply the candidate context, map to the entity bound to the grant,
 *       and persist together with the idempotency metadata on the grant.</li>
 * </ol>
 *
 * <p>Any failure rolls the whole transaction back: neither a half-bound
 * grant, nor an orphan session, nor idempotency metadata survives. Raw
 * tokens, raw keys, and candidate text never reach logs; only hashes are
 * persisted.</p>
 */
@Service
public class CreateInterviewSessionService implements CreateInterviewSessionUseCase {

    private final AnonymousAccessGrantRepository grantRepository;
    private final InterviewSessionRepository sessionRepository;
    private final Clock clock;

    public CreateInterviewSessionService(
            AnonymousAccessGrantRepository grantRepository,
            InterviewSessionRepository sessionRepository,
            Clock clock) {
        this.grantRepository = grantRepository;
        this.sessionRepository = sessionRepository;
        this.clock = clock;
    }

    @Override
    @Transactional
    public CreatedOrReplayed createReturningOutcome(
            CreateSessionRequest request, String rawBearerToken, String idempotencyKey) {
        if (rawBearerToken == null || rawBearerToken.isBlank()) {
            throw new GrantInvalidException();
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new MissingIdempotencyKeyException();
        }

        var tokenHash = Sha256Hasher.sha256Hex(rawBearerToken);
        var keyHash = Sha256Hasher.sha256Hex(idempotencyKey);
        var fingerprint = SessionCreationRequestFingerprint.of(
                request.targetRole(), request.profileText(), request.jobDescriptionText());

        var grant = grantRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(GrantInvalidException::new);
        if (!clock.instant().isBefore(grant.getExpiresAt())) {
            throw new GrantExpiredException();
        }

        var storedKeyHash = grant.getSessionCreationIdempotencyKeyHash();
        if (storedKeyHash != null) {
            if (!storedKeyHash.equals(keyHash)) {
                throw new GrantAlreadyBoundException();
            }
            var storedFingerprint = grant.getSessionCreationRequestFingerprint();
            if (storedFingerprint == null
                    || !storedFingerprint.equals(fingerprint.fingerprint())) {
                throw new IdempotencyKeyReusedException();
            }
            var replayed = sessionRepository.findByGrantId(grant.getId())
                    .orElseThrow(() -> new IllegalStateException(
                            "bound grant metadata exists without a session row"))
                    .toDomain();
            return new CreatedOrReplayed(replayed, true);
        }

        var session = InterviewSession.create(clock);
        session.editContext(
                clock, request.targetRole(), request.profileText(), request.jobDescriptionText());

        grant.bindSessionCreation(keyHash, fingerprint.fingerprint());
        var saved = sessionRepository.saveAndFlush(
                InterviewSessionEntity.fromDomain(grant.getId(), session));
        return new CreatedOrReplayed(saved.toDomain(), false);
    }
}
