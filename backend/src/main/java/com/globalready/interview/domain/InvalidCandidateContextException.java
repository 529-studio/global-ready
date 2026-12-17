package com.globalready.interview.domain;

/**
 * Raised when candidate context input violates validation rules, or when an
 * edit/freeze is attempted on an already frozen context.
 *
 * <p>Messages name the offending field only; they never echo candidate text.</p>
 */
public class InvalidCandidateContextException extends RuntimeException {

    public InvalidCandidateContextException(String message) {
        super(message);
    }
}
