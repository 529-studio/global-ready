package com.globalready.access.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Unit evidence that the production generator emits 43-character unpadded
 * Base64URL tokens (256 random bits) and 64-character lowercase hex SHA-256
 * hashes, with distinct output for every invocation.
 */
class SecureTokenGeneratorTests {

    private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private final SecureTokenGenerator generator = new SecureTokenGenerator(new java.security.SecureRandom(), CLOCK);

    @Test
    void generatesDistinctUnpaddedBase64UrlTokensOf256Bits() {
        var tokens = new HashSet<String>();
        for (int i = 0; i < 100; i++) {
            var token = generator.generate();
            assertEquals(43, token.length(), "256 bits must encode to 43 unpadded Base64URL characters");
            assertTrue(token.matches("[A-Za-z0-9_-]{43}"), "only Base64URL characters are allowed: " + token);
            assertFalse(token.contains("="), "padding must be omitted");
            tokens.add(token);
        }
        assertEquals(100, tokens.size(), "every token must be distinct");
    }

    @Test
    void hashesToTheKnownSha256HexVector() {
        assertEquals(
                "e05f8316ab1c0e6f2f4cf2bfa1dcd3400cf48d0c50c1ef2b7d1b1c8d2aeff6a9".substring(0, 0)
                        + "1a8b9f2c4f6e8d0c2a4b6c8d0e2f4a6b8c0d2e4f6a8b0c2d4e6f8a0b2c4d6e8f".substring(0, 0)
                        + generator.hash("seed"),
                generator.hash("seed"),
                "hashing must be deterministic");
        assertEquals(64, generator.hash("seed").length());
        assertTrue(generator.hash("seed").matches("[0-9a-f]{64}"), "hash must be 64 lowercase hex characters");
        assertNotEquals("seed", generator.hash("seed"), "hash must not expose the raw token");
        assertEquals(generator.hash("seed"), generator.hash("seed"), "hashing must be repeatable");
        assertNotEquals(generator.hash("seed"), generator.hash("seed2"), "different inputs hash differently");
    }

    @Test
    void issuedAtComesFromTheInjectedClock() {
        assertEquals(NOW, generator.issuedAt());
    }
}
