package com.globalready.shared.api;

import com.globalready.interview.domain.GrantAlreadyBoundException;
import com.globalready.interview.domain.GrantExpiredException;
import com.globalready.interview.domain.GrantInvalidException;
import com.globalready.interview.domain.IdempotencyKeyReusedException;
import com.globalready.interview.domain.InvalidCandidateContextException;
import com.globalready.interview.domain.InvalidSessionTransitionException;
import com.globalready.interview.domain.MissingIdempotencyKeyException;
import com.globalready.interview.domain.SessionNotFoundException;
import com.globalready.interview.domain.SessionVersionConflictException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps interview creation, read, edit, and prepare failures to stable
 * ProblemDetail responses per the canonical API conventions (docs §4):
 * stable type URI, title, status, detail, instance, code, correlationId,
 * and retryable. Details name fields or categories only and never echo
 * candidate text, tokens, keys, hashes, or other rows' existence.
 *
 * <p>Expiry mapping distinction (recorded Issue #6 decision):
 * {@link com.globalready.interview.domain.ExpiredSessionAccessException}
 * never reaches this handler directly — the read/write use cases catch it
 * and raise {@link SessionNotFoundException}, so an expired bound session maps
 * to the same non-enumerating 404 as a foreign or nonexistent session.
 * {@link GrantExpiredException} (an expired unbound grant, access layer)
 * keeps its creation-time 401 from Issue #5.</p>
 *
 * <p>Issue #7 additions: {@link SessionVersionConflictException} maps to 409
 * {@code SESSION_VERSION_CONFLICT} (stale expectedVersion or a lost
 * concurrent write, storage version never revealed) and
 * {@link InvalidSessionTransitionException} maps to 409
 * {@code SESSION_INVALID_STATE}; both carry a request-aware instance.</p>
 */
@RestControllerAdvice
public class InterviewProblemDetailHandler {

    private static final String PROBLEMS_BASE = "https://global-ready.dev/problems/";
    private static final String CREATE_PATH = "/api/v1/interview-sessions";

    @ExceptionHandler(SessionNotFoundException.class)
    ProblemDetail sessionNotFound(
            SessionNotFoundException exception, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "session-not-found", "Session not found",
                "No owned unexpired session exists for this grant.",
                "SESSION_NOT_FOUND", false, currentPath(request));
    }

    /**
     * Resolves the caller-supplied request path for the ProblemDetail
     * instance. Path variables and query strings stay out; the value is
     * whatever the caller already typed, so it leaks nothing.
     */
    private static String currentPath(HttpServletRequest request) {
        var path = request.getRequestURI();
        return path == null || path.isBlank() ? CREATE_PATH : path;
    }

    @ExceptionHandler(GrantInvalidException.class)
    ProblemDetail grantInvalid(GrantInvalidException exception, HttpServletRequest request) {
        return problem(HttpStatus.UNAUTHORIZED, "grant-invalid", "Grant required",
                "A valid anonymous access grant is required.", "GRANT_INVALID", false,
                currentPath(request));
    }

    @ExceptionHandler(GrantExpiredException.class)
    ProblemDetail grantExpired(GrantExpiredException exception) {
        return problem(HttpStatus.UNAUTHORIZED, "grant-expired", "Grant expired",
                "A valid anonymous access grant is required.", "GRANT_EXPIRED", false);
    }

    @ExceptionHandler(MissingIdempotencyKeyException.class)
    ProblemDetail missingIdempotencyKey(MissingIdempotencyKeyException exception) {
        return problem(HttpStatus.BAD_REQUEST, "idempotency-key-required",
                "Idempotency key required",
                "The Idempotency-Key header is required for this operation.",
                "IDEMPOTENCY_KEY_REQUIRED", false);
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    ProblemDetail idempotencyKeyReused(IdempotencyKeyReusedException exception) {
        return problem(HttpStatus.CONFLICT, "idempotency-key-reused",
                "Idempotency key reused",
                "The Idempotency-Key was already used with a different request.",
                "IDEMPOTENCY_KEY_REUSED", false);
    }

    @ExceptionHandler(GrantAlreadyBoundException.class)
    ProblemDetail grantAlreadyBound(GrantAlreadyBoundException exception) {
        return problem(HttpStatus.CONFLICT, "grant-already-bound", "Grant already bound",
                "This grant has already created its session.",
                "GRANT_ALREADY_BOUND", false);
    }

    @ExceptionHandler(InvalidCandidateContextException.class)
    ProblemDetail invalidCandidateContext(InvalidCandidateContextException exception) {
        // The domain message names the failing field only; it never carries
        // candidate text by construction (CandidateContext validation).
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "session-context-invalid",
                "Session context invalid",
                exception.getMessage(), "SESSION_CONTEXT_INVALID", false);
    }

    /**
     * Stable 409 for a stale {@code expectedVersion} or a write that lost a
     * concurrent commit (Issue #7). The problem never reveals the stored
     * version value.
     */
    @ExceptionHandler(SessionVersionConflictException.class)
    ProblemDetail sessionVersionConflict(
            SessionVersionConflictException exception, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "session-version-conflict",
                "Session version conflict",
                "The session was changed concurrently; reload it and retry with "
                        + "the current version.",
                "SESSION_VERSION_CONFLICT", false, currentPath(request));
    }

    /**
     * Stable 409 for an operation invalid in the session's current state
     * (editing frozen context, preparing from a non-preparable state). The
     * domain message names the rule, never candidate content.
     */
    @ExceptionHandler(InvalidSessionTransitionException.class)
    ProblemDetail invalidSessionTransition(
            InvalidSessionTransitionException exception, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "session-invalid-state",
                "Session state conflict",
                exception.getMessage(), "SESSION_INVALID_STATE", false, currentPath(request));
    }

    private ProblemDetail problem(
            HttpStatus status, String slug, String title, String detail,
            String code, boolean retryable) {
        return problem(status, slug, title, detail, code, retryable, CREATE_PATH);
    }

    private ProblemDetail problem(
            HttpStatus status, String slug, String title, String detail,
            String code, boolean retryable, String instance) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(java.net.URI.create(PROBLEMS_BASE + slug));
        problem.setTitle(title);
        problem.setInstance(java.net.URI.create(instance));
        problem.setProperty("code", code);
        problem.setProperty("retryable", retryable);
        var correlationId = MDC.get("correlationId");
        if (correlationId != null) {
            problem.setProperty("correlationId", correlationId);
        } else {
            problem.setProperty("correlationId", java.util.UUID.randomUUID().toString());
        }
        return problem;
    }
}
