package com.globalready.interview.domain;

/**
 * Raised by the creation use case when the presented anonymous bearer token
 * does not match any grant. Carries no existence information.
 */
public class GrantInvalidException extends RuntimeException {

    public GrantInvalidException() {
        super("grant is not valid");
    }
}
