package com.globalready.interview.domain;

/**
 * Raised by the creation use case when the presented bearer token matches an
 * unbound grant whose unbound lifetime has passed. Distinct from
 * {@link GrantInvalidException} only at the type level; both map to a
 * non-enumerating 401.
 */
public class GrantExpiredException extends RuntimeException {

    public GrantExpiredException() {
        super("grant has expired");
    }
}
