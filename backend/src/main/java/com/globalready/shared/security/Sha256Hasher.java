package com.globalready.shared.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Single shared SHA-256 hasher for every hashed server-side value (bearer
 * tokens, idempotency keys, request fingerprints). Raw values never reach
 * persistence or logs; only this 64-character lowercase hex representation is
 * stored. No other hashing implementation may be added.
 */
public final class Sha256Hasher {

    private Sha256Hasher() {
    }

    /**
     * Returns the SHA-256 digest of the UTF-8 bytes of {@code rawValue} as 64
     * lowercase hex characters.
     */
    public static String sha256Hex(String rawValue) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().withLowerCase()
                    .formatHex(digest.digest(rawValue.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
