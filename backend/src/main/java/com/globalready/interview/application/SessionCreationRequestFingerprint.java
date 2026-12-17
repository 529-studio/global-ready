package com.globalready.interview.application;

import java.util.Objects;

/**
 * Canonicalises the relevant session-creation input into a stable string and
 * its SHA-256 fingerprint. The canonical form fixes the field order
 * targetRole | profileText | jobDescriptionText (with null as the empty
 * marker) over the trimmed values, so whitespace and key-order differences in
 * the JSON body are semantically identical replays. The fingerprint is a
 * hash: candidate text never enters persistence or logs through it.
 */
final class SessionCreationRequestFingerprint {

    private static final String NULL_MARKER = "\u0000";

    private final String canonicalInput;
    private final String fingerprint;

    private SessionCreationRequestFingerprint(String canonicalInput, String fingerprint) {
        this.canonicalInput = canonicalInput;
        this.fingerprint = fingerprint;
    }

    static SessionCreationRequestFingerprint of(
            String targetRole, String profileText, String jobDescriptionText) {
        var canonical = canonicalPart(targetRole) + "|"
                + canonicalPart(profileText) + "|"
                + canonicalPart(jobDescriptionText);
        return new SessionCreationRequestFingerprint(canonical, hash(canonical));
    }

    private static String canonicalPart(String value) {
        return value == null ? NULL_MARKER : value.strip();
    }

    private static String hash(String canonicalInput) {
        return com.globalready.shared.security.Sha256Hasher.sha256Hex(canonicalInput);
    }

    /** SHA-256 hex of the canonical input; safe to persist and compare. */
    String fingerprint() {
        return fingerprint;
    }

    /** True when both fingerprints were computed from identical canonical input. */
    boolean matches(SessionCreationRequestFingerprint other) {
        Objects.requireNonNull(other, "other must not be null");
        return this.fingerprint.equals(other.fingerprint);
    }
}
