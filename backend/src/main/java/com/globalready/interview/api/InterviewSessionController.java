package com.globalready.interview.api;

import com.globalready.interview.application.CreateInterviewSessionUseCase;
import com.globalready.interview.application.DeleteInterviewSessionUseCase;
import com.globalready.interview.application.EditInterviewSessionContextUseCase;
import com.globalready.interview.application.PrepareInterviewSessionUseCase;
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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Creates a draft interview session for a valid unbound grant, serves the
 * owned M2 session summary (Issue #6), provides the conflict-safe context
 * edit and prepare transitions (Issue #7), and deletes the owned session
 * with its bound grant (Issue #8). Creation requires both the anonymous
 * bearer token and a session-creation Idempotency-Key; the read requires
 * only the bearer token; the context PATCH requires the bearer and the
 * caller's expectedVersion; prepare requires only the bearer; DELETE
 * requires only the bearer (no idempotency key — the recorded replay
 * decision deletes the grant atomically, so replay cannot be recognised and
 * returns the standard 401). Every response exposes the documented contract
 * fields only and never context text, token metadata, or fingerprints.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Interview sessions",
        description = "Adaptive interview session creation (anonymous, grant-bound).")
public class InterviewSessionController {

    static final String CREATE_PATH = "/api/v1/interview-sessions";

    private final CreateInterviewSessionUseCase createInterviewSession;
    private final ReadInterviewSessionUseCase readInterviewSession;
    private final EditInterviewSessionContextUseCase editInterviewSessionContext;
    private final PrepareInterviewSessionUseCase prepareInterviewSession;
    private final DeleteInterviewSessionUseCase deleteInterviewSession;

    public InterviewSessionController(
            CreateInterviewSessionUseCase createInterviewSession,
            ReadInterviewSessionUseCase readInterviewSession,
            EditInterviewSessionContextUseCase editInterviewSessionContext,
            PrepareInterviewSessionUseCase prepareInterviewSession,
            DeleteInterviewSessionUseCase deleteInterviewSession) {
        this.createInterviewSession = createInterviewSession;
        this.readInterviewSession = readInterviewSession;
        this.editInterviewSessionContext = editInterviewSessionContext;
        this.prepareInterviewSession = prepareInterviewSession;
        this.deleteInterviewSession = deleteInterviewSession;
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

    /**
     * Replaces the complete candidate context of the owned, unexpired DRAFT
     * session under optimistic version protection (docs §5.2 PATCH, Issue
     * #7). Requires the anonymous bearer token and the caller's
     * {@code expectedVersion}; no Idempotency-Key because the request
     * replaces the complete context. A stale expectedVersion, or a lost
     * concurrent write, returns the stable 409 SESSION_VERSION_CONFLICT; a
     * non-DRAFT session returns 409 SESSION_INVALID_STATE; invalid context
     * returns 422 SESSION_CONTEXT_INVALID. The response is the eight-field
     * versioned summary (recorded decision: the client needs the advanced
     * version for the next PATCH; the GET summary stays seven fields).
     */
    @PatchMapping("/interview-sessions/{sessionId}/context")
    @Operation(summary = "Replace the complete context of the owned DRAFT session.",
            description = "Requires the anonymous bearer token and the expectedVersion "
                    + "of the caller's last known state; no idempotency key because "
                    + "the request replaces the complete context. A stale version or "
                    + "a lost concurrent write is 409; a non-DRAFT session is 409; "
                    + "invalid replacement context is 422. Responses never echo "
                    + "candidate text.",
            parameters = {
                    @Parameter(name = "Authorization", in = ParameterIn.HEADER, required = true,
                            description = "Bearer anonymous access token; raw value is never stored or logged.",
                            schema = @Schema(type = "string", format = "password")),
                    @Parameter(name = "sessionId", in = ParameterIn.PATH, required = true,
                            description = "Persisted session identifier.",
                            schema = @Schema(type = "integer", format = "int64"))
            })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description =
            "Complete replacement context with the expected optimistic version.",
            required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = ContextEditRequestDto.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description =
                    "Context replaced; version advanced.",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = InterviewSessionVersionedResponse.class))),
            @ApiResponse(responseCode = "400", description =
                    "Malformed request body or missing expectedVersion.",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description =
                    "Missing/invalid bearer grant (no existence information).",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description =
                    "No owned unexpired session for this grant and id: foreign id, "
                            + "unbound grant, nonexistent id, or effectively expired "
                            + "session — indistinguishable by design.",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description =
                    "Stale expectedVersion or lost concurrent write "
                            + "(SESSION_VERSION_CONFLICT), or the session is no longer "
                            + "DRAFT (SESSION_INVALID_STATE).",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "422", description = "Replacement context invalid.",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public InterviewSessionVersionedResponse editContext(
            @Parameter(hidden = true)
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable("sessionId") long sessionId,
            @jakarta.validation.Valid @RequestBody ContextEditRequestDto request) {
        var rawToken = extractBearerToken(authorization);
        var summary = editInterviewSessionContext.editOwnedContext(
                new EditInterviewSessionContextUseCase.ContextEditRequest(
                        request.targetRole(), request.profileText(),
                        request.jobDescriptionText(), request.expectedVersion()),
                rawToken,
                sessionId);
        return toVersionedResponse(summary);
    }

    /**
     * Prepares the owned, unexpired DRAFT session: validates the context,
     * freezes it exactly once, and transitions DRAFT to READY (docs §5.2
     * POST prepare, Issue #7). Requires only the anonymous bearer token; no
     * Idempotency-Key. A repeated call in READY is idempotent and returns
     * the existing result without mutation; other non-preparable states
     * return 409 SESSION_INVALID_STATE; stored context that fails
     * validation returns 422.
     */
    @PostMapping("/interview-sessions/{sessionId}/prepare")
    @Operation(summary = "Prepare the owned DRAFT session (freeze context, DRAFT → READY).",
            description = "Requires only the anonymous bearer token; no idempotency "
                    + "key. Validates the stored context, freezes it exactly once, "
                    + "and transitions DRAFT to READY. A repeated call in READY "
                    + "returns the existing result without mutation; invalid stored "
                    + "context is 422; a non-preparable state is 409. Responses "
                    + "never echo candidate text.",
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
                    "Session prepared (or idempotent READY replay); version advanced "
                            + "only when the transition happened.",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = InterviewSessionVersionedResponse.class))),
            @ApiResponse(responseCode = "401", description =
                    "Missing/invalid bearer grant (no existence information).",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description =
                    "No owned unexpired session for this grant and id: foreign id, "
                            + "unbound grant, nonexistent id, or effectively expired "
                            + "session — indistinguishable by design.",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description =
                    "The session state cannot prepare (SESSION_INVALID_STATE).",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "422", description = "Stored context invalid.",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public InterviewSessionVersionedResponse prepare(
            @Parameter(hidden = true)
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable("sessionId") long sessionId) {
        var rawToken = extractBearerToken(authorization);
        var summary = prepareInterviewSession.prepareOwnedSession(rawToken, sessionId);
        return toVersionedResponse(summary);
    }

    /**
     * Deletes the owned, unexpired M2 session together with its bound
     * access grant in one transaction (docs §5.2 DELETE, Issue #8).
     * Requires only the anonymous bearer token; no Idempotency-Key (the
     * canonical contract forbids a new operation-specific idempotency key
     * here, and the recorded replay decision makes replay recognition
     * unnecessary). A missing/malformed/unknown bearer is the standard
     * non-enumerating 401; a foreign id, an unbound grant, a nonexistent
     * id, and an effectively expired session all return the same stable 404
     * and delete nothing. After a successful 204 the token no longer
     * resolves, so a repeated DELETE with the same token receives the
     * byte-identical 401 of any unknown token (recorded non-enumerating
     * replay outcome — the grant is the authorisation and is deleted
     * atomically with the session).
     */
    @DeleteMapping("/interview-sessions/{sessionId}")
    @Operation(summary = "Delete the owned session and its bound access grant.",
            description = "Requires only the anonymous bearer token; no idempotency "
                    + "key. Removes the session aggregate and its bound grant (the "
                    + "grant also carries the creation-idempotency metadata) in one "
                    + "transaction, so the deleted token can no longer authorise any "
                    + "request. Repeated deletion: the same token afterwards "
                    + "receives the same 401 as any unknown token — non-enumerating, "
                    + "identical to a never-issued token. A foreign id, an unbound "
                    + "grant, a nonexistent id, and an effectively expired session "
                    + "all return the same stable 404 and delete nothing; expired "
                    + "retained sessions are never purged here (physical purge is "
                    + "deferred to M6). Responses never echo candidate text.",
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
            @ApiResponse(responseCode = "204", description =
                    "Session and bound grant deleted; the token no longer "
                            + "authorises any request."),
            @ApiResponse(responseCode = "401", description =
                    "Missing/invalid bearer grant, or a token whose grant was "
                            + "already deleted by an earlier successful deletion "
                            + "(non-enumerating replay outcome: identical to the "
                            + "response for a never-issued token).",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description =
                    "No owned unexpired session for this grant and id: foreign id, "
                            + "unbound grant, nonexistent id, or effectively expired "
                            + "session — indistinguishable by design; nothing is "
                            + "deleted.",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public ResponseEntity<Void> delete(
            @Parameter(hidden = true)
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable("sessionId") long sessionId) {
        var rawToken = extractBearerToken(authorization);
        deleteInterviewSession.deleteOwnedSession(rawToken, sessionId);
        return ResponseEntity.noContent().build();
    }

    private static InterviewSessionVersionedResponse toVersionedResponse(
            EditInterviewSessionContextUseCase.VersionedSessionSummary summary) {
        return new InterviewSessionVersionedResponse(
                summary.id(),
                summary.state(),
                summary.mode(),
                summary.maxTurns(),
                summary.answeredTurnCount(),
                summary.createdAt(),
                summary.expiresAt(),
                summary.version());
    }

    private static InterviewSessionCreatedResponse toResponse(InterviewSession session) {        return new InterviewSessionCreatedResponse(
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

    @Schema(description = "Complete replacement context with the caller's expected "
            + "optimistic version (docs §5.2 PATCH).")
    record ContextEditRequestDto(

            @Schema(description = "Non-blank target role, at most 200 characters.")
            @NotNull(message = "targetRole must not be blank")
            String targetRole,

            @Schema(description = "Non-blank profile/CV/project text, at most 20000 characters.")
            @NotNull(message = "profileText must not be blank")
            String profileText,

            @Schema(description = "Optional replacement job description; a whitespace-only "
                    + "value clears the stored text, at most 20000 characters.")
            @Size(max = 20000, message = "jobDescriptionText exceeds maximum length")
            String jobDescriptionText,

            @Schema(description = "Optimistic version the caller last read; a stale value "
                    + "is rejected with 409 SESSION_VERSION_CONFLICT.")
            @NotNull(message = "expectedVersion must not be null")
            Long expectedVersion) {
    }
}
