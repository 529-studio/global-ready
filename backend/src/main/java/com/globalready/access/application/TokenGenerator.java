package com.globalready.access.application;

import com.globalready.access.domain.IssuedAccessGrant;
import java.time.Instant;

/**
 * Generates high-entropy opaque bearer tokens. Production uses a
 * cryptographically secure generator; tests inject a deterministic one.
 */
public interface TokenGenerator {

    /**
     * Generates at least 256 random bits encoded as unpadded Base64URL, plus
     * the issuance instant supplied by the caller's clock context.
     */
    String generate();

    /**
     * Computes the one-way SHA-256 lowercase hex representation (64
     * characters) of the raw token for persistence.
     */
    String hash(String rawToken);

    Instant issuedAt();
}
