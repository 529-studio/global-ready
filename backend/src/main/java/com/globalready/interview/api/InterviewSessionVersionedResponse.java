package com.globalready.interview.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * Public write contract for the conflict-safe context edit (PATCH) and the
 * prepare transition (docs §5.2, recorded Issue #7 decision): the seven M2
 * summary fields of the creation contract plus the optimistic
 * {@code version} the client must send back as {@code expectedVersion} on
 * the next PATCH. The GET summary stays the seven-field shape (recorded
 * Issue #6 decision); context text, token metadata, hashes, fingerprints,
 * and persistence-only fields are never exposed.
 */
@Schema(description = "Owned M2 interview session summary with the optimistic version "
        + "returned by the write endpoints (PATCH context, prepare).")
public record InterviewSessionVersionedResponse(

        @Schema(description = "Persisted session identifier (bigint identity exposed as a JSON number).")
        Long id,

        @Schema(description = "Lifecycle state; DRAFT or READY in M2.", example = "DRAFT")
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
        Instant expiresAt,

        @Schema(description = "Optimistic session version after this write; "
                + "send it back as expectedVersion on the next context PATCH.",
                example = "1")
        long version) {
}
