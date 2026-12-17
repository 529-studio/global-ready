package com.globalready.interview.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Unit contract for the session-creation fingerprint (Issue #5): the
 * canonical encoding must be injective — distinct field tuples can never
 * share a fingerprint — while whitespace normalisation, the null marker for
 * {@code jobDescriptionText} and the SHA-256 hex form stay unchanged for
 * inputs without escaping-relevant characters.
 */
class SessionCreationRequestFingerprintTest {

    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");

    @Test
    void canonicalEncodingIsInjectiveAndStableForOrdinaryInput() {
        // 1. The reported collision: pre-fix both tuples canonicalised to
        // "a|b|c|<nul>" and shared one fingerprint, so a replay with a
        // DIFFERENT payload wrongly replayed instead of 409.
        assertNotEquals(
                SessionCreationRequestFingerprint.of("a|b", "c", null).fingerprint(),
                SessionCreationRequestFingerprint.of("a", "b|c", null).fingerprint());

        // 2. Escaping only the delimiter would still be ambiguous once a
        // value itself contains a backslash ("a\" + "|b" versus "a" +
        // "\|b"), so every pipe/backslash combination must hash distinctly.
        var tuples = new String[][] {
            {"a", "a|", null},
            {"a|", "a", null},
            {"a\\", "a|", null},
            {"a|", "a\\", null},
            {"a\\|", "a", null},
            {"a", "a\\|", null},
            {"a||b", "a|", "a\\"},
            {"a|", "a||b", "a\\|"},
        };
        var fingerprints = new LinkedHashSet<String>();
        for (var tuple : tuples) {
            assertTrue(fingerprints.add(SessionCreationRequestFingerprint
                    .of(tuple[0], tuple[1], tuple[2]).fingerprint()),
                    () -> "fingerprint collision for " + Arrays.toString(tuple));
        }
        assertEquals(tuples.length, fingerprints.size());

        // 3. Regression: golden values from the pre-fix encoder — strip
        // normalisation, the null marker and the SHA-256 hex form must not
        // move for input without escaping-relevant characters.
        assertEquals(
                "30026200e0b2271c7ce84c18421690a76a605b8fd31848e72c56cb0aa65b4c70",
                SessionCreationRequestFingerprint.of("a", "b", null).fingerprint());
        assertEquals(
                SessionCreationRequestFingerprint.of("a", "b", "").fingerprint(),
                SessionCreationRequestFingerprint.of("  a  ", "b", "  ").fingerprint());

        var fingerprint = SessionCreationRequestFingerprint.of("Role", "Profile", null);
        assertTrue(SHA256_HEX.matcher(fingerprint.fingerprint()).matches());
        assertTrue(
                fingerprint.matches(SessionCreationRequestFingerprint.of(" Role ", "Profile", null)));
        assertNotEquals(fingerprint.fingerprint(),
                SessionCreationRequestFingerprint.of("Role", "Profile", "").fingerprint());
    }
}
