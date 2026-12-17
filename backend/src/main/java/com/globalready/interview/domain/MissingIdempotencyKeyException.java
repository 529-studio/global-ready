package com.globalready.interview.domain;

/**
 * Raised when a mutating single-use operation is presented without its
 * required {@code Idempotency-Key} header. Maps to 400.
 */
public class MissingIdempotencyKeyException extends RuntimeException {

    public MissingIdempotencyKeyException() {
        super("Idempotency-Key header is required");
    }
}
