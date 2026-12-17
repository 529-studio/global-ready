package com.globalready.interview.domain;

/**
 * Lifecycle of an {@link InterviewSession}. There is deliberately no FAILED
 * state: provider failure is recorded on turns/report, not on the session.
 *
 * <p>DRAFT and READY are the only states reachable in the current milestone;
 * the remaining values are declared as the canonical aggregate enum.</p>
 */
public enum InterviewSessionState {
    DRAFT,
    READY,
    ACTIVE,
    ENDED,
    ABANDONED
}
