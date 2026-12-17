package com.globalready.interview.domain;

/**
 * A session read was attempted for a session the caller must not learn
 * anything about. Maps to one stable non-enumerating 404 so a foreign
 * session, an unbound grant, a nonexistent identifier, and a logically
 * expired session are indistinguishable (recorded Issue #6 decision);
 * revealing any difference would leak existence or expiry state.
 */
public class SessionNotFoundException extends RuntimeException {

    public SessionNotFoundException() {
        super("session is not accessible");
    }
}
