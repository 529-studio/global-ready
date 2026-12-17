package com.globalready.interview.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * Public read contract for the M2 session summary (docs §5.2 GET, recorded
 * Issue #6 decision): exactly the seven fields of the creation response.
 * The full canonical GET contract (context, open turn, report status) is
 * future-scoped; context text, token metadata, hashes, fingerprints, and
 * persistence-only fields are never exposed.
 */
@Schema(description = "Owned M2 interview session summary.")
public record InterviewSessionSummaryResponse(

        @Schema(description = "Persisted session identifier (bigint identity exposed as a JSON number).")
        Long id,

        @Schema(description = "Lifecycle state; DRAFT in M2.", example = "DRAFT")
        String state,

        @Schema(description = "Fixed interview mode.", example = "PROJECT_DEEP_DIVE")
        String mode,

        @Schema(description = "Maximum number of turns; fixed at 6.", example = "6")
        int maxTurns,

        @Schema(description = "Answered turn count in M2.", example = "0")
        int answeredTurnCount,

        @Schema(description = "Creation instant, ISO-8601 UTC.")
        Instant createdAt,

        @Schema(description = "Fixed expiry: createdAt + 24 hours, never refreshed, ISO-8601 UTC.")
        Instant expiresAt) {
}
