package com.globalready.shared.api;

import com.globalready.interview.domain.GrantAlreadyBoundException;
import com.globalready.interview.domain.GrantExpiredException;
import com.globalready.interview.domain.GrantInvalidException;
import com.globalready.interview.domain.IdempotencyKeyReusedException;
import com.globalready.interview.domain.InvalidCandidateContextException;
import com.globalready.interview.domain.MissingIdempotencyKeyException;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps interview creation failures to stable ProblemDetail responses per the
 * canonical API conventions (docs §4): stable type URI, title, status,
 * detail, instance, code, correlationId, and retryable. Details name fields
 * or categories only and never echo candidate text, tokens, keys, hashes, or
 * other rows' existence.
 */
@RestControllerAdvice
public class InterviewProblemDetailHandler {

    private static final String PROBLEMS_BASE = "https://global-ready.dev/problems/";
    private static final String CREATE_PATH = "/api/v1/interview-sessions";

    @ExceptionHandler(GrantInvalidException.class)
    ProblemDetail grantInvalid(GrantInvalidException exception) {
        return problem(HttpStatus.UNAUTHORIZED, "grant-invalid", "Grant required",
                "A valid anonymous access grant is required.", "GRANT_INVALID", false);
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

    private ProblemDetail problem(
            HttpStatus status, String slug, String title, String detail,
            String code, boolean retryable) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(java.net.URI.create(PROBLEMS_BASE + slug));
        problem.setTitle(title);
        problem.setInstance(java.net.URI.create(CREATE_PATH));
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
