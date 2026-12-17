package com.globalready.access.infrastructure;

import com.globalready.access.application.TokenGenerator;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import org.springframework.stereotype.Component;

/**
 * Production token generator: 256 random bits from {@link SecureRandom},
 * unpadded Base64URL (~43 characters). Hash representation is SHA-256 as 64
 * lowercase hex characters. Deterministic test doubles replace this bean;
 * no other generator abstraction exists.
 */
@Component
public class SecureTokenGenerator implements TokenGenerator {

    private static final int TOKEN_BYTES = 32; // 256 random bits

    private final SecureRandom secureRandom;
    private final Clock clock;

    public SecureTokenGenerator(SecureRandom secureRandom, Clock clock) {
        this.secureRandom = secureRandom;
        this.clock = clock;
    }

    @Override
    public String generate() {
        var bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    @Override
    public String hash(String rawToken) {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().withLowerCase()
                    .formatHex(digest.digest(rawToken.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    @Override
    public Instant issuedAt() {
        return clock.instant();
    }
}
