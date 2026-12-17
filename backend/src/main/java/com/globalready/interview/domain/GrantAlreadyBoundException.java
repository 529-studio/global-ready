package com.globalready.interview.domain;

/**
 * Raised when a grant that already binds a session is presented for session
 * creation again. Maps to 409 GRANT_ALREADY_BOUND and never exposes the
 * bound session.
 */
public class GrantAlreadyBoundException extends RuntimeException {

    public GrantAlreadyBoundException() {
        super("grant is already bound to a session");
    }
}
