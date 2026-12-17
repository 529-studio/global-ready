package com.globalready.access.domain;

import java.time.Instant;

/**
 * A freshly issued unbound anonymous access grant. The raw bearer token exists
 * only inside the issuance flow long enough to build the response; only its
 * SHA-256 hash leaves the application layer.
 */
public record IssuedAccessGrant(String accessToken, Instant issuedAt, Instant unboundExpiresAt) {

    public IssuedAccessGrant {
        if (accessToken == null || accessToken.isBlank()) {
            throw new IllegalArgumentException("accessToken must not be blank");
        }
        if (issuedAt == null || unboundExpiresAt == null) {
            throw new IllegalArgumentException("issuance timestamps must not be null");
        }
        if (unboundExpiresAt.isBefore(issuedAt)) {
            throw new IllegalArgumentException("unboundExpiresAt must not precede issuedAt");
        }
    }
}
