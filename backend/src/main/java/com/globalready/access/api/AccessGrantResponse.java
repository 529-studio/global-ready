package com.globalready.access.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * Public issuance contract: the raw bearer token, returned once, and the
 * unbound expiry. No grant id, token hash, or database metadata is exposed.
 */
@Schema(description = "Anonymous access grant issued once to the caller.")
public record AccessGrantResponse(

        @Schema(description = "Opaque bearer token; the only time the raw value is returned.",
                format = "password", minLength = 43, maxLength = 43)
        String accessToken,

        @Schema(description = "Unbound grant expiry: issuedAt + 15 minutes, ISO-8601 UTC.")
        Instant unboundExpiresAt) {
}
