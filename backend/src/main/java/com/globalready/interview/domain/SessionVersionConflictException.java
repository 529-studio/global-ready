package com.globalready.interview.domain;

/**
 * Raised by the edit/prepare use cases when the caller-supplied
 * {@code expectedVersion} does not match the persisted optimistic version of
 * the session row, or when the JPA {@code @Version} check rejects the write
 * (a concurrent commit won). Maps to one stable 409
 * {@code SESSION_VERSION_CONFLICT}; the problem never reveals the stored
 * version, so the caller re-reads the session instead of probing values.
 */
public class SessionVersionConflictException extends RuntimeException {

    public SessionVersionConflictException() {
        super("session version conflict");
    }
}
