package com.globalready.interview.domain;

/**
 * A session operation was attempted on a session whose effective lifetime has
 * ended. Sessions are considered expired when {@code now >= expiresAt}.
 *
 * <p>EXPIRED is never a stored state; callers keep the stored state and reject
 * access instead.</p>
 */
public class ExpiredSessionAccessException extends RuntimeException {

    public ExpiredSessionAccessException(String message) {
        super(message);
    }
}
