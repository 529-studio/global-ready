package com.globalready.interview.domain;

/**
 * Raised when a session operation is invalid for the session's current state
 * (for example preparing a session that is already READY, or editing context
 * after freeze).
 */
public class InvalidSessionTransitionException extends RuntimeException {

    public InvalidSessionTransitionException(String message) {
        super(message);
    }
}
