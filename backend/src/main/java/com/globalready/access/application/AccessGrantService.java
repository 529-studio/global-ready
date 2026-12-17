package com.globalready.access.application;

import com.globalready.access.domain.IssuedAccessGrant;
import com.globalready.access.infrastructure.AnonymousAccessGrantEntity;
import com.globalready.access.infrastructure.AnonymousAccessGrantRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues an unbound anonymous access grant in one short transaction: generate
 * the raw token, hash it, persist the hash with issuance and unbound expiry,
 * and return the raw token once. The raw token never reaches a log, URL,
 * ProblemDetail, or any column of the grant table.
 */
@Service
public class AccessGrantService implements IssueGrantUseCase {

    static final Duration UNBOUND_LIFETIME = Duration.ofMinutes(15);

    private final TokenGenerator tokenGenerator;
    private final AnonymousAccessGrantRepository grantRepository;
    private final Clock clock;

    public AccessGrantService(
            TokenGenerator tokenGenerator,
            AnonymousAccessGrantRepository grantRepository,
            Clock clock) {
        this.tokenGenerator = tokenGenerator;
        this.grantRepository = grantRepository;
        this.clock = clock;
    }

    @Override
    @Transactional
    public IssuedAccessGrant issue() {
        var issuedAt = tokenGenerator.issuedAt();
        var unboundExpiresAt = issuedAt.plus(UNBOUND_LIFETIME);
        var rawToken = tokenGenerator.generate();
        var tokenHash = tokenGenerator.hash(rawToken);

        grantRepository.saveAndFlush(AnonymousAccessGrantEntity.create(tokenHash, issuedAt, unboundExpiresAt));

        return new IssuedAccessGrant(rawToken, issuedAt, unboundExpiresAt);
    }
}
