package com.globalready.access.api;

import com.globalready.access.application.IssueGrantUseCase;
import com.globalready.access.domain.IssuedAccessGrant;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Issues an unbound anonymous access grant. The response exposes only the
 * raw bearer token (once) and the unbound expiry; grant identifiers, token
 * hashes, and database metadata are never returned.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Anonymous access", description = "Anonymous access grant issuance.")
public class AccessGrantController {

    private final IssueGrantUseCase issueGrantUseCase;

    public AccessGrantController(IssueGrantUseCase issueGrantUseCase) {
        this.issueGrantUseCase = issueGrantUseCase;
    }

    @PostMapping("/access-grants")
    @Operation(summary = "Issue an anonymous access grant.",
            description = "Returns a single-use bearer token and its 15-minute unbound expiry. "
                    + "No account or invite code is required; no request body is accepted.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Access grant issued.",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AccessGrantResponse.class))),
            @ApiResponse(responseCode = "500", description = "Grant issuance failed.",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public ResponseEntity<AccessGrantResponse> issue() {
        IssuedAccessGrant issued = issueGrantUseCase.issue();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new AccessGrantResponse(issued.accessToken(), issued.unboundExpiresAt()));
    }
}
