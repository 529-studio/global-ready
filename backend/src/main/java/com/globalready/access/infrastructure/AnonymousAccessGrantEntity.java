package com.globalready.access.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Persistence mapping of an anonymous access grant. Only the one-way token
 * hash is stored; raw bearer tokens never reach this type or the database.
 */
@Entity
@Table(name = "anonymous_access_grant")
public class AnonymousAccessGrantEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /**
     * SHA-256 hex of the presented session-creation idempotency key; null
     * while the grant is unbound. Stored only as a hash (BR-011, NFR-023).
     */
    @Column(name = "session_creation_idempotency_key_hash", length = 64)
    private String sessionCreationIdempotencyKeyHash;

    /**
     * SHA-256 hex of the canonicalised session-creation request; null while
     * the grant is unbound. Never contains candidate text.
     */
    @Column(name = "session_creation_request_fingerprint", length = 64)
    private String sessionCreationRequestFingerprint;

    protected AnonymousAccessGrantEntity() {
    }

    private AnonymousAccessGrantEntity(String tokenHash, Instant createdAt, Instant expiresAt) {
        this.tokenHash = tokenHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public static AnonymousAccessGrantEntity create(String tokenHash, Instant createdAt, Instant expiresAt) {
        return new AnonymousAccessGrantEntity(tokenHash, createdAt, expiresAt);
    }

    /**
     * Records the session-creation idempotency metadata on this grant. Called
     * only inside the creation transaction, immediately before the session
     * insert, so a rollback removes both together.
     */
    public void bindSessionCreation(
            String idempotencyKeyHash, String requestFingerprint) {
        this.sessionCreationIdempotencyKeyHash = idempotencyKeyHash;
        this.sessionCreationRequestFingerprint = requestFingerprint;
    }

    public String getSessionCreationIdempotencyKeyHash() {
        return sessionCreationIdempotencyKeyHash;
    }

    public String getSessionCreationRequestFingerprint() {
        return sessionCreationRequestFingerprint;
    }

    public Long getId() {
        return id;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
