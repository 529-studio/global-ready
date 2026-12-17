package com.globalready.interview.api;

import com.globalready.interview.application.CreateInterviewSessionUseCase;
import com.globalready.interview.application.ReadInterviewSessionUseCase;
import com.globalready.interview.domain.GrantInvalidException;
import com.globalready.interview.domain.InterviewSession;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Creates a draft interview session for a valid unbound grant and serves the
 * owned M2 session summary (Issue #6). Creation requires both the anonymous
 * bearer token and a session-creation Idempotency-Key; the read requires
 * only the bearer token and no idempotency key. Every response exposes the
 * documented contract fields only and never context text, token metadata, or
 * fingerprints.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Interview sessions",
        description = "Adaptive interview session creation (anonymous, grant-bound).")
public class InterviewSessionController {

    static final String CREATE_PATH = "/api/v1/interview-sessions";

    private final CreateInterviewSessionUseCase createInterviewSession;
    private final ReadInterviewSessionUseCase readInterviewSession;

    public InterviewSessionController(
            CreateInterviewSessionUseCase createInterviewSession,
            ReadInterviewSessionUseCase readInterviewSession) {
        this.createInterviewSession = createInterviewSession;
        this.readInterviewSession = readInterviewSession;
    }

    @PostMapping("/interview-sessions")
    @Operation(summary = "Create a draft interview session and bind the caller's grant.",
            description = "Requires the anonymous bearer token and a session-creation "
                    + "Idempotency-Key. Atomically creates one DRAFT session with a fixed "
                    + "24-hour expiry. The same key with an equivalent payload replays the "
                    + "existing session (200); the same key with a different payload is 409.",
            parameters = {
                    @Parameter(name = "Authorization", in = ParameterIn.HEADER, required = true,
                            description = "Bearer anonymous access token; raw value is never stored or logged.",
                            schema = @Schema(type = "string", format = "password")),
                    @Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = true,
                            description = "Operation-specific key for session creation; stored only as a hash.",
                            schema = @Schema(type = "string", minLength = 1, maxLength = 200))
            })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description =
            "Candidate context for the new session.",
            required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = CreateSessionRequestDto.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Session created and grant bound.",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = InterviewSessionCreatedResponse.class))),
            @ApiResponse(responseCode = "200", description =
                    "Replay of the same idempotency key with an equivalent payload; "
                            + "returns the existing session.",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = InterviewSessionCreatedResponse.class))),
            @ApiResponse(responseCode = "400", description = "Missing Idempotency-Key.",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description =
                    "Missing/invalid/expired bearer grant (no existence information).",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description =
                    "Idempotency key reused with a different payload, or grant already bound.",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "422", description = "Candidate context invalid.",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public ResponseEntity<InterviewSessionCreatedResponse> create(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @jakarta.validation.Valid @RequestBody CreateSessionRequestDto request) {
        var rawToken = extractBearerToken(authorization);
        var outcome = createInterviewSession.createReturningOutcome(
                new CreateInterviewSessionUseCase.CreateSessionRequest(
                        request.targetRole(), request.profileText(), request.jobDescriptionText()),
                rawToken,
                idempotencyKey);
        var status = outcome.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(toResponse(outcome.session()));
    }

    /**
     * Reads the owned, unexpired M2 session summary (docs §5.2 GET, Issue
     * #6). Requires the anonymous bearer token; no Idempotency-Key. A
     * missing/malformed/unknown bearer is a non-enumerating 401; an unbound
     * grant, a foreign id, a nonexistent id, and a logically expired session
     * all return the same stable 404 (recorded non-enumeration decision: the
     * requested path is caller-supplied, so it leaks nothing). The response
     * is the M2 read-only summary — exactly the seven creation-contract
     * fields; context text and token metadata never appear.
     */
    @GetMapping("/interview-sessions/{sessionId}")
    @Operation(summary = "Read the owned, unexpired M2 session summary.",
            description = "Requires only the anonymous bearer token; reads take no "
                    + "idempotency header. Returns the seven-field M2 session summary "
                    + "for the grant-bound session while it is unexpired. A foreign id, "
                    + "an unbound grant, a nonexistent id, and an effectively expired "
                    + "session all return the same stable 404; a missing or invalid "
                    + "bearer returns 401.",
            parameters = {
                    @Parameter(name = "Authorization", in = ParameterIn.HEADER, required = true,
                            description = "Bearer anonymous access token; raw value is never stored or logged.",
                            schema = @Schema(type = "string", format = "password")),
                    @Parameter(name = "sessionId", in = ParameterIn.PATH, required = true,
                            description = "Persisted session identifier.",
                            schema = @Schema(type = "integer", format = "int64"))
            })
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description =
                    "Owned, unexpired session summary.",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = InterviewSessionSummaryResponse.class))),
            @ApiResponse(responseCode = "401", description =
                    "Missing/invalid bearer grant (no existence information).",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description =
                    "No owned unexpired session for this grant and id: foreign id, "
                            + "unbound grant, nonexistent id, or effectively expired "
                            + "session — indistinguishable by design.",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public InterviewSessionSummaryResponse read(
            @Parameter(hidden = true)
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable("sessionId") long sessionId) {
        var rawToken = extractBearerToken(authorization);
        var summary = readInterviewSession.readOwnedSummary(rawToken, sessionId);
        return new InterviewSessionSummaryResponse(
                summary.id(),
                summary.state(),
                summary.mode(),
                summary.maxTurns(),
                summary.answeredTurnCount(),
                summary.createdAt(),
                summary.expiresAt());
    }

    private static InterviewSessionCreatedResponse toResponse(InterviewSession session) {
        return new InterviewSessionCreatedResponse(
                session.id(),
                session.state().name(),
                session.mode().name(),
                session.maxTurns(),
                session.answeredTurnCount(),
                session.createdAt(),
                session.expiresAt());
    }

    /**
     * Splits the Authorization header. A missing, non-Bearer, or empty token
     * throws the same non-enumerating 401 as an unknown token so the
     * endpoint never reveals whether a grant exists.
     */
    private static String extractBearerToken(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new GrantInvalidException();
        }
        var rawToken = authorization.substring(7).strip();
        if (rawToken.isEmpty()) {
            throw new GrantInvalidException();
        }
        return rawToken;
    }

    @Schema(description = "Candidate context supplied at session creation.")
    record CreateSessionRequestDto(

            @Schema(description = "Non-blank target role, at most 200 characters.")
            @NotNull(message = "targetRole must not be blank")
            String targetRole,

            @Schema(description = "Non-blank profile/CV/project text, at most 20000 characters.")
            @NotNull(message = "profileText must not be blank")
            String profileText,

            @Schema(description = "Optional pasted job description, at most 20000 characters.")
            @Size(max = 20000, message = "jobDescriptionText exceeds maximum length")
            String jobDescriptionText) {
    }
}
