package com.globalready.interview.domain;

/**
 * Raised when the same idempotency key is replayed with a different request
 * fingerprint. Maps to 409 IDEMPOTENCY_KEY_REUSED and never carries the
 * conflicting input.
 */
public class IdempotencyKeyReusedException extends RuntimeException {

    public IdempotencyKeyReusedException() {
        super("idempotency key was already used with a different request");
    }
}
