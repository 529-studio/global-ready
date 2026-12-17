package com.globalready.interview.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.globalready.TestcontainersConfiguration;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.ObjectMapper;

/**
 * API/persistence slice for owned, logically expired session reads
 * (Issue #6): proves the documented GET contract, ownership isolation
 * between two real persisted grant/session pairs, the exact expiry boundary,
 * and the recorded non-enumeration decisions:
 *
 * <ul>
 *   <li>one 404 {@code SESSION_NOT_FOUND} problem for a foreign session, a
 *       valid unbound grant, a nonexistent id, and a logically expired
 *       session — expiry never reveals existence;</li>
 *   <li>401 {@code GRANT_INVALID} for a missing/garbage/non-Bearer
 *       authorization header;</li>
 *   <li>the response exposes exactly the seven M2 summary fields and never
 *       context text, token material, hashes, fingerprints, or
 *       persistence-only fields;</li>
 *   <li>the read is read-only: no row is deleted and expiry is never
 *       refreshed.</li>
 * </ul>
 *
 * Only the Clock is a deterministic test double; hashing, persistence and the
 * endpoint are production code. Correlation IDs are pinned to one safe value
 * so ProblemDetail bodies can be compared byte for byte.
 */
@ExtendWith(OutputCaptureExtension.class)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ReadInterviewSessionIntegrationTests {

    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");
    private static final Instant UNBOUND_EXPIRY = NOW.plus(Duration.ofMinutes(15));
    private static final Instant SESSION_EXPIRY = NOW.plus(Duration.ofHours(24));
    private static final String CREATE_PATH = "/api/v1/interview-sessions";
    private static final String READ_PATH_PREFIX = "/api/v1/interview-sessions/";
    private static final String CORRELATION_PIN = "issue6-read-isolation";

    private static final String TARGET_ROLE = "Java Backend Engineer";
    private static final String PROFILE_TEXT = "Synthetic profile text for one test.";
    private static final String JOB_DESCRIPTION = "Synthetic JD text.";
    private static final String IDENTITY_KEY = "11111111-1111-1111-1111-111111111111";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private Clock clock;

    @AfterEach
    void cleanPersistedRows() {
        jdbcClient.sql("delete from anonymous_access_grant").update();
    }

    private void fixedClock() {
        when(clock.instant()).thenReturn(NOW);
    }

    private static String sha256Hex(String value) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().withLowerCase()
                    .formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** Inserts an unbound grant row for the given raw token and returns it. */
    private String givenUnboundGrant(String rawToken) {
        insertGrant(rawToken, NOW, UNBOUND_EXPIRY);
        return rawToken;
    }

    private void insertGrant(String rawToken, Instant createdAt, Instant expiresAt) {
        jdbcClient.sql("""
                        insert into anonymous_access_grant (token_hash, created_at, expires_at)
                        values (?, ?, ?)
                        """)
                .param(sha256Hex(rawToken))
                .param(java.sql.Timestamp.from(createdAt))
                .param(java.sql.Timestamp.from(expiresAt))
                .update();
    }

    private static String bearer(String rawToken) {
        return "Bearer " + rawToken;
    }

    private static String body(String targetRole, String profileText, String jobDescriptionText) {
        var json = new StringBuilder("{");
        if (targetRole != null) {
            json.append("\"targetRole\":\"").append(targetRole).append("\",");
        }
        if (profileText != null) {
            json.append("\"profileText\":\"").append(profileText).append("\",");
        }
        if (jobDescriptionText != null) {
            json.append("\"jobDescriptionText\":\"").append(jobDescriptionText).append("\",");
        }
        return json.append("}").toString().replace(",}", "}");
    }

    private MvcResult createSession(String rawToken) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post(CREATE_PATH)
                        .header("Authorization", bearer(rawToken))
                        .header("Idempotency-Key", IDENTITY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION)))
                .andReturn();
    }

    /** GET with a pinned correlation id; a null raw token sends no bearer. */
    private MvcResult getSession(String rawToken, String sessionId) throws Exception {
        var request = MockMvcRequestBuilders.get(READ_PATH_PREFIX + sessionId)
                .header("X-Correlation-Id", CORRELATION_PIN);
        if (rawToken != null) {
            request = request.header("Authorization", bearer(rawToken));
        }
        return mockMvc.perform(request).andReturn();
    }

    /** Creates a session for the given fresh grant and returns its id. */
    private long givenOwnedSession(String rawToken) throws Exception {
        var created = createSession(rawToken);
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        return objectMapper.readTree(created.getResponse().getContentAsString())
                .get("id").asLong();
    }

    private static String responseBody(MvcResult result) {
        return new String(result.getResponse().getContentAsByteArray(),
                StandardCharsets.UTF_8);
    }

    @Test
    void ownerReadReturnsExactlyTheSevenFieldSummary() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-owner-read");
        var created = createSession(rawToken);
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        var createdBody = responseBody(created);
        long sessionId = objectMapper.readTree(createdBody).get("id").asLong();

        // A later instant that is still strictly before expiresAt.
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofMinutes(5)));

        var read = getSession(rawToken, Long.toString(sessionId));
        assertThat(read.getResponse().getStatus()).isEqualTo(200);
        var readBody = responseBody(read);

        var tree = objectMapper.readTree(readBody);
        var fieldNames = new LinkedHashSet<String>();
        fieldNames.addAll(tree.propertyNames());
        assertThat(fieldNames).containsExactly("id", "state", "mode", "maxTurns",
                "answeredTurnCount", "createdAt", "expiresAt");
        assertThat(fieldNames).hasSize(7);

        assertThat(tree.get("id").asLong()).isEqualTo(sessionId);
        assertThat(tree.get("id").isNumber()).isTrue();
        assertThat(tree.get("state").asText()).isEqualTo("DRAFT");
        assertThat(tree.get("mode").asText()).isEqualTo("PROJECT_DEEP_DIVE");
        assertThat(tree.get("maxTurns").asInt()).isEqualTo(6);
        assertThat(tree.get("answeredTurnCount").asInt()).isEqualTo(0);
        assertThat(Instant.parse(tree.get("createdAt").asText())).isEqualTo(NOW);
        assertThat(Instant.parse(tree.get("expiresAt").asText())).isEqualTo(SESSION_EXPIRY);

        // The M2 read summary is exactly the creation summary shape
        // (recorded decision: context text stays out of the GET response).
        assertThat(readBody).isEqualTo(createdBody);

        // A repeated read returns the same summary.
        assertThat(responseBody(getSession(rawToken, Long.toString(sessionId))))
                .isEqualTo(readBody);
    }

    @Test
    void foreignTokenAndNonexistentSessionReturnTheSameNonEnumerating404() throws Exception {
        fixedClock();
        var ownerToken = givenUnboundGrant("raw-token-foreign-owner");
        var foreignToken = givenUnboundGrant("raw-token-foreign-other");
        long sessionId = givenOwnedSession(ownerToken);

        var foreign = getSession(foreignToken, Long.toString(sessionId));
        var nonexistent = getSession(ownerToken, Long.toString(sessionId + 999_000));

        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(nonexistent.getResponse().getStatus()).isEqualTo(404);

        var foreignProblem = objectMapper.readTree(responseBody(foreign));
        var nonexistentProblem = objectMapper.readTree(responseBody(nonexistent));
        for (var problem : List.of(foreignProblem, nonexistentProblem)) {
            assertThat(problem.get("code").asText()).isEqualTo("SESSION_NOT_FOUND");
            assertThat(problem.get("type").asText())
                    .isEqualTo("https://global-ready.dev/problems/session-not-found");
            assertThat(problem.get("title").asText()).isNotBlank();
            assertThat(problem.get("status").asInt()).isEqualTo(404);
            assertThat(problem.get("detail").asText()).isNotBlank();
            assertThat(problem.get("retryable").asBoolean()).isFalse();
            assertThat(problem.get("correlationId").asText()).isEqualTo(CORRELATION_PIN);
        }
        // Identical detail and every property equal; instance only echoes the
        // caller's own requested path (which the caller already knew), so it
        // carries no existence information either.
        assertThat(foreignProblem.get("detail").asText())
                .isEqualTo(nonexistentProblem.get("detail").asText());
        var sharedNames = new LinkedHashSet<String>();
        sharedNames.addAll(foreignProblem.propertyNames());
        sharedNames.addAll(nonexistentProblem.propertyNames());
        sharedNames.remove("instance");
        for (var name : sharedNames) {
            assertThat(String.valueOf(foreignProblem.get(name)))
                    .as(name)
                    .isEqualTo(String.valueOf(nonexistentProblem.get(name)));
        }

        // Neither body reveals ownership, token material, or context text.
        var foreignBody = responseBody(foreign);
        assertThat(foreignBody).doesNotContain(foreignToken);
        assertThat(foreignBody).doesNotContain(sha256Hex(foreignToken));
        assertThat(foreignBody).doesNotContain(sha256Hex(ownerToken));
        assertThat(foreignBody).doesNotContain(TARGET_ROLE);
        assertThat(foreignBody).doesNotContain(PROFILE_TEXT);
        assertThat(foreignBody).doesNotContain(JOB_DESCRIPTION);

        // The owner can still read the session afterwards.
        assertThat(responseBody(getSession(ownerToken, Long.toString(sessionId))))
                .isNotBlank();
    }

    @Test
    void missingGarbageAndNonBearerHeadersReturnIdentical401GrantInvalid() throws Exception {
        fixedClock();
        var ownerToken = givenUnboundGrant("raw-token-401-owner");
        long sessionId = givenOwnedSession(ownerToken);

        var missing = getSession(null, Long.toString(sessionId));
        var garbage = getSession("raw-token-never-issued", Long.toString(sessionId));

        var basicRequest = MockMvcRequestBuilders.get(READ_PATH_PREFIX + sessionId)
                .header("X-Correlation-Id", CORRELATION_PIN)
                .header("Authorization", "Basic dXNlcjpwYXNz");
        var nonBearer = mockMvc.perform(basicRequest).andReturn();

        for (var result : new java.util.ArrayList<>(List.of(missing, garbage, nonBearer))) {
            assertThat(result.getResponse().getStatus()).isEqualTo(401);
        }
        // Same request path and pinned correlation: byte-identical bodies.
        assertThat(responseBody(missing)).isEqualTo(responseBody(garbage));
        assertThat(responseBody(missing)).isEqualTo(responseBody(nonBearer));

        var problem = objectMapper.readTree(responseBody(missing));
        assertThat(problem.get("code").asText()).isEqualTo("GRANT_INVALID");
        assertThat(problem.get("type").asText())
                .isEqualTo("https://global-ready.dev/problems/grant-invalid");
        assertThat(problem.get("status").asInt()).isEqualTo(401);
        assertThat(problem.get("detail").asText()).isNotBlank();
        assertThat(problem.get("correlationId").asText()).isEqualTo(CORRELATION_PIN);
        assertThat(responseBody(missing)).doesNotContain(ownerToken);
        assertThat(responseBody(missing)).doesNotContain("dXNlcjpwYXNz");
    }

    @Test
    void unboundGrantReturnsTheSame404BodyAsAForeignToken() throws Exception {
        fixedClock();
        var ownerToken = givenUnboundGrant("raw-token-unbound-owner");
        var unboundToken = givenUnboundGrant("raw-token-unbound-other");
        long sessionId = givenOwnedSession(ownerToken);

        var unbound = getSession(unboundToken, Long.toString(sessionId));
        var foreign = getSession(givenUnboundGrant("raw-token-unbound-third"),
                Long.toString(sessionId));

        assertThat(unbound.getResponse().getStatus()).isEqualTo(404);
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        // Same path and correlation: an unbound grant and a foreign grant are
        // indistinguishable (recorded non-enumeration decision).
        assertThat(responseBody(unbound)).isEqualTo(responseBody(foreign));
        var problem = objectMapper.readTree(responseBody(unbound));
        assertThat(problem.get("code").asText()).isEqualTo("SESSION_NOT_FOUND");
        assertThat(problem.get("status").asInt()).isEqualTo(404);
    }

    @Test
    void expiryBoundaryAllowsOneInstantBeforeAndRejectsExactExpiryWithoutDeleting()
            throws Exception {
        fixedClock();
        var ownerToken = givenUnboundGrant("raw-token-expiry-owner");
        var foreignToken = givenUnboundGrant("raw-token-expiry-foreign");
        long sessionId = givenOwnedSession(ownerToken);
        var path = Long.toString(sessionId);

        // One instant before expiry: still readable.
        when(clock.instant()).thenReturn(SESSION_EXPIRY.minusNanos(1));
        var readable = getSession(ownerToken, path);
        assertThat(readable.getResponse().getStatus()).isEqualTo(200);
        // The read never refreshes expiry.
        var afterRead = jdbcClient.sql(
                        "select expires_at from interview_session where id = ?")
                .param(sessionId)
                .query((rs, rowNum) -> rs.getTimestamp(1).toInstant())
                .single();
        assertThat(afterRead).isEqualTo(SESSION_EXPIRY);

        // Exactly at expiry: rejected although the row still exists.
        when(clock.instant()).thenReturn(SESSION_EXPIRY);
        var expired = getSession(ownerToken, path);
        assertThat(expired.getResponse().getStatus()).isEqualTo(404);

        // Same path and correlation: expiry is indistinguishable from a
        // foreign token's 404 (recorded non-enumeration decision).
        when(clock.instant()).thenReturn(NOW);
        assertThat(responseBody(expired)).isEqualTo(responseBody(getSession(foreignToken, path)));

        // The row was NOT deleted or mutated by any of the reads.
        var rows = jdbcClient.sql("select count(*) from interview_session where id = ?")
                .param(sessionId)
                .query(Long.class)
                .single();
        assertThat(rows).isEqualTo(1);
        var stored = jdbcClient.sql(
                        "select state, answered_turn_count, expires_at from interview_session where id = ?")
                .param(sessionId)
                .query((rs, rowNum) -> new Object[] {
                        rs.getString(1), rs.getInt(2), rs.getTimestamp(3).toInstant() })
                .single();
        assertThat(stored[0]).isEqualTo("DRAFT");
        assertThat(stored[1]).isEqualTo(0);
        assertThat(stored[2]).isEqualTo(SESSION_EXPIRY);
    }

    @Test
    void summaryOmitsTokenHashFingerprintContextAndPersistenceOnlyFields() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-omissions");
        long sessionId = givenOwnedSession(rawToken);

        var read = getSession(rawToken, Long.toString(sessionId));
        assertThat(read.getResponse().getStatus()).isEqualTo(200);
        var body = responseBody(read);

        var tree = objectMapper.readTree(body);
        var fieldNames = new LinkedHashSet<String>();
        fieldNames.addAll(tree.propertyNames());
        assertThat(fieldNames).containsExactly("id", "state", "mode", "maxTurns",
                "answeredTurnCount", "createdAt", "expiresAt");

        // Neither values nor field names of sensitive or persistence-only data.
        assertThat(body).doesNotContain(rawToken);
        assertThat(body).doesNotContain(sha256Hex(rawToken));
        assertThat(body).doesNotContain("targetRole");
        assertThat(body).doesNotContain("profileText");
        assertThat(body).doesNotContain("jobDescriptionText");
        assertThat(body).doesNotContain("context");
        assertThat(body).doesNotContain("frozen");
        assertThat(body).doesNotContain("version");
        assertThat(body).doesNotContain("grant");
        assertThat(body).doesNotContain("token");
        assertThat(body).doesNotContain("hash");
        assertThat(body).doesNotContain("fingerprint");
        assertThat(body).doesNotContain("started");
        assertThat(body).doesNotContain("ended");
        assertThat(body).doesNotContain(TARGET_ROLE);
        assertThat(body).doesNotContain(PROFILE_TEXT);
        assertThat(body).doesNotContain(JOB_DESCRIPTION);
    }

    @Test
    void rawTokenAndCandidateTextNeverAppearInReadResponsesOrCapturedOutput(
            CapturedOutput output) throws Exception {
        fixedClock();
        var ownerToken = "raw-token-read-privacy-é-Z9";
        var foreignToken = "raw-token-read-foreign-é-K4";
        givenUnboundGrant(ownerToken);
        givenUnboundGrant(foreignToken);
        long sessionId = givenOwnedSession(ownerToken);

        var success = getSession(ownerToken, Long.toString(sessionId));
        assertThat(success.getResponse().getStatus()).isEqualTo(200);

        // Error paths: foreign, garbage bearer, and logically expired.
        var foreign = getSession(foreignToken, Long.toString(sessionId));
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        var invalid = getSession("raw-token-read-garbage", Long.toString(sessionId));
        assertThat(invalid.getResponse().getStatus()).isEqualTo(401);
        when(clock.instant()).thenReturn(SESSION_EXPIRY);
        var expired = getSession(ownerToken, Long.toString(sessionId));
        assertThat(expired.getResponse().getStatus()).isEqualTo(404);

        var written = output.toString();
        assertThat(written).doesNotContain(ownerToken);
        assertThat(written).doesNotContain(foreignToken);
        assertThat(written).doesNotContain("raw-token-read-garbage");
        assertThat(written).doesNotContain(sha256Hex(ownerToken));
        assertThat(written).doesNotContain(TARGET_ROLE);
        assertThat(written).doesNotContain(PROFILE_TEXT);
        assertThat(written).doesNotContain(JOB_DESCRIPTION);

        for (var result : List.of(success, foreign, invalid, expired)) {
            var body = responseBody(result);
            assertThat(body).doesNotContain(ownerToken);
            assertThat(body).doesNotContain(foreignToken);
            assertThat(body).doesNotContain(PROFILE_TEXT);
            assertThat(body).doesNotContain(JOB_DESCRIPTION);
        }
    }

    @Test
    void openApiDocumentsTheReadEndpointWithBearerAndStableErrors() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-openapi-read");
        long sessionId = givenOwnedSession(rawToken);
        assertThat(getSession(rawToken, Long.toString(sessionId)).getResponse().getStatus())
                .isEqualTo(200);

        var docs = mockMvc.perform(MockMvcRequestBuilders.get("/api-docs")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(docs).contains("\"/api/v1/interview-sessions/{sessionId}\"");
        var docTree = objectMapper.readTree(docs);
        var operation = docTree.at("/paths/~1api~1v1~1interview-sessions~1{sessionId}/get");
        assertThat(operation.isMissingNode()).isFalse();
        var operationSlice = operation.toString();
        assertThat(operationSlice).contains("\"sessionId\"");
        assertThat(operationSlice).contains("bearerAuth");
        // Reads require no idempotency parameter.
        assertThat(operationSlice).doesNotContain("\"Idempotency-Key\"");
        // Success and the stable error statuses are documented.
        assertThat(operation.has("responses")).isTrue();
        var responses = operation.get("responses");
        assertThat(responses.has("200")).isTrue();
        assertThat(responses.has("401")).isTrue();
        assertThat(responses.has("404")).isTrue();
        // The response schema declares exactly the summary component.
        assertThat(docs).contains("\"InterviewSessionSummaryResponse\"");
        // No sensitive example values may leak into the document.
        assertThat(docs).doesNotContain(rawToken);
        assertThat(docs).doesNotContain(sha256Hex(rawToken));
        assertThat(docs).doesNotContain(TARGET_ROLE);
        assertThat(docs).doesNotContain(PROFILE_TEXT);
        assertThat(docs).doesNotContain(JOB_DESCRIPTION);
    }

    @Test
    void crossGrantIterationBetweenTwoSessionsAlwaysYieldsTheUniform404() throws Exception {
        fixedClock();
        var ownerAToken = givenUnboundGrant("raw-token-iteration-a");
        var ownerBToken = givenUnboundGrant("raw-token-iteration-b");
        long sessionA = givenOwnedSession(ownerAToken);
        long sessionB = givenOwnedSession(ownerBToken);
        long nonexistent = sessionA + 999_000;

        var aOnB = getSession(ownerAToken, Long.toString(sessionB));
        var bOnA = getSession(ownerBToken, Long.toString(sessionA));
        var aOnA = getSession(ownerAToken, Long.toString(sessionA));
        var aOnMissing = getSession(ownerAToken, Long.toString(nonexistent));
        var bOnMissing = getSession(ownerBToken, Long.toString(nonexistent));

        for (var result : List.of(aOnB, bOnA, aOnMissing, bOnMissing)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(objectMapper.readTree(responseBody(result)).get("code").asText())
                    .isEqualTo("SESSION_NOT_FOUND");
        }
        // Same requested path, different grants: identical 404 bytes.
        assertThat(responseBody(aOnMissing)).isEqualTo(responseBody(bOnMissing));

        // Each grant still reads exactly its own session (isolation, not
        // deletion); both summaries share the seven-field shape (ids differ
        // by design).
        var ownA = responseBody(getSession(ownerAToken, Long.toString(sessionA)));
        var ownB = responseBody(getSession(ownerBToken, Long.toString(sessionB)));
        var treeA = objectMapper.readTree(ownA);
        var treeB = objectMapper.readTree(ownB);
        assertThat(new LinkedHashSet<>(treeA.propertyNames()))
                .isEqualTo(new LinkedHashSet<>(treeB.propertyNames()));
        for (var name : treeA.propertyNames()) {
            if (!name.equals("id")) {
                assertThat(treeA.get(name)).as(name).isEqualTo(treeB.get(name));
            }
        }
        assertThat(treeA.get("id").asLong()).isEqualTo(sessionA);
        assertThat(treeB.get("id").asLong()).isEqualTo(sessionB);

        // No row was removed by the rejected reads.
        assertThat(jdbcClient.sql("select count(*) from interview_session")
                .query(Long.class).single()).isEqualTo(2);
    }
}
