package com.globalready.interview.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * Public creation contract (docs §5.2): exactly these fields, nothing else.
 * The identifier is the persisted bigint exposed as a JSON number
 * (recorded deviation from the canonical UUID planning shape; see
 * PROJECT_STATUS.md for the decision).
 */
@Schema(description = "Draft interview session created for the caller's grant.")
public record InterviewSessionCreatedResponse(

        @Schema(description = "Persisted session identifier (bigint identity exposed as a JSON number).")
        Long id,

        @Schema(description = "Lifecycle state; always DRAFT at creation.", example = "DRAFT")
        String state,

        @Schema(description = "Fixed interview mode.", example = "PROJECT_DEEP_DIVE")
        String mode,

        @Schema(description = "Maximum number of turns; fixed at 6.", example = "6")
        int maxTurns,

        @Schema(description = "Answered turn count; always 0 at creation.", example = "0")
        int answeredTurnCount,

        @Schema(description = "Creation instant, ISO-8601 UTC.")
        Instant createdAt,

        @Schema(description = "Fixed expiry: createdAt + 24 hours, never refreshed, ISO-8601 UTC.")
        Instant expiresAt) {
}
