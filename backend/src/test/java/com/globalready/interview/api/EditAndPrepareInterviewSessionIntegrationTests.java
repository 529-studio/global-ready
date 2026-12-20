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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
 * API/persistence slice for conflict-safe context editing and prepare
 * (Issue #7): proves the documented PATCH and prepare contracts against
 * PostgreSQL Testcontainers:
 *
 * <ul>
 *   <li>PATCH replaces the complete context in DRAFT under optimistic
 *       version protection (cheap pre-check plus the JPA {@code @Version}
 *       backstop) and returns the eight-field body including the new
 *       version (recorded decision);</li>
 *   <li>a stale expectedVersion, a READY session, and invalid context are
 *       rejected with stable 409/422 problems and leave the persisted row
 *       unchanged;</li>
 *   <li>prepare freezes the context exactly once and transitions DRAFT to
 *       READY; repeated prepare in READY returns the existing result with
 *       no second mutation;</li>
 *   <li>the #6 non-enumeration decisions carry over: one stable 404 for a
 *       foreign id, an unbound grant, a nonexistent id, and an expired
 *       session; 401 GRANT_INVALID for a bad bearer;</li>
 *   <li>raw tokens and candidate text never reach persistence or output.</li>
 * </ul>
 *
 * Only the Clock is a deterministic test double; hashing, persistence and
 * the endpoints are production code. Correlation IDs are pinned to one safe
 * value so ProblemDetail bodies can be compared byte for byte.
 */
@ExtendWith(OutputCaptureExtension.class)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class EditAndPrepareInterviewSessionIntegrationTests {

    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");
    private static final Instant UNBOUND_EXPIRY = NOW.plus(Duration.ofMinutes(15));
    private static final Instant SESSION_EXPIRY = NOW.plus(Duration.ofHours(24));
    private static final String CREATE_PATH = "/api/v1/interview-sessions";
    private static final String SESSION_PATH_PREFIX = "/api/v1/interview-sessions/";
    private static final String CORRELATION_PIN = "issue7-edit-prepare";

    private static final String TARGET_ROLE = "Java Backend Engineer";
    private static final String PROFILE_TEXT = "Synthetic profile text for one test.";
    private static final String JOB_DESCRIPTION = "Synthetic JD text.";
    private static final String IDENTITY_KEY = "11111111-1111-1111-1111-111111111111";

    private static final String PATCHED_ROLE = "Platform Engineer";
    private static final String PATCHED_PROFILE = "Patched synthetic profile.";
    private static final String PATCHED_JD = "Patched synthetic JD.";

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

    private static String createBody(String targetRole, String profileText, String jobDescriptionText) {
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

    private static String patchBody(String targetRole, String profileText,
            String jobDescriptionText, Long expectedVersion) {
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
        if (expectedVersion != null) {
            json.append("\"expectedVersion\":").append(expectedVersion).append(",");
        }
        return json.append("}").toString().replace(",}", "}");
    }

    private MvcResult createSession(String rawToken) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post(CREATE_PATH)
                        .header("Authorization", bearer(rawToken))
                        .header("Idempotency-Key", IDENTITY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION)))
                .andReturn();
    }

    /** Creates a session for the given fresh grant and returns its id. */
    private long givenOwnedSession(String rawToken) throws Exception {
        var created = createSession(rawToken);
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        return objectMapper.readTree(created.getResponse().getContentAsString())
                .get("id").asLong();
    }

    /** PATCH with a pinned correlation id; a null raw token sends no bearer. */
    private MvcResult patchContext(String rawToken, long sessionId, String json) throws Exception {
        var request = MockMvcRequestBuilders
                .patch(SESSION_PATH_PREFIX + sessionId + "/context")
                .header("X-Correlation-Id", CORRELATION_PIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json);
        if (rawToken != null) {
            request = request.header("Authorization", bearer(rawToken));
        }
        return mockMvc.perform(request).andReturn();
    }

    /** POST prepare with a pinned correlation id; a null raw token sends no bearer. */
    private MvcResult prepareSession(String rawToken, long sessionId) throws Exception {
        var request = MockMvcRequestBuilders
                .post(SESSION_PATH_PREFIX + sessionId + "/prepare")
                .header("X-Correlation-Id", CORRELATION_PIN);
        if (rawToken != null) {
            request = request.header("Authorization", bearer(rawToken));
        }
        return mockMvc.perform(request).andReturn();
    }

    private static String responseBody(MvcResult result) {
        return new String(result.getResponse().getContentAsByteArray(),
                StandardCharsets.UTF_8);
    }

    /** Reads the persisted mutation-relevant columns of the session row. */
    private Object[] storedRow(long sessionId) {
        return jdbcClient.sql("""
                        select state, target_role, profile_text, job_description_text,
                               version, context_frozen_at
                        from interview_session where id = ?
                        """)
                .param(sessionId)
                .query((rs, rowNum) -> new Object[] {
                        rs.getString(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getLong(5),
                        rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant() })
                .single();
    }

    @Test
    void patchHappyPathReplacesContextAndReturnsTheEightFieldVersionedBody() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-patch-happy");
        long sessionId = givenOwnedSession(rawToken);

        // A later instant still well before expiry.
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofMinutes(5)));

        var patched = patchContext(rawToken, sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));

        assertThat(patched.getResponse().getStatus()).isEqualTo(200);
        var body = responseBody(patched);
        var tree = objectMapper.readTree(body);

        var fieldNames = new LinkedHashSet<String>();
        fieldNames.addAll(tree.propertyNames());
        // Recorded Issue #7 decision: PATCH and prepare return the seven M2
        // summary fields plus the optimistic version; GET stays seven fields.
        assertThat(fieldNames).containsExactly("id", "state", "mode", "maxTurns",
                "answeredTurnCount", "createdAt", "expiresAt", "version");
        assertThat(fieldNames).hasSize(8);

        assertThat(tree.get("id").asLong()).isEqualTo(sessionId);
        assertThat(tree.get("state").asText()).isEqualTo("DRAFT");
        assertThat(tree.get("mode").asText()).isEqualTo("PROJECT_DEEP_DIVE");
        assertThat(tree.get("maxTurns").asInt()).isEqualTo(6);
        assertThat(tree.get("answeredTurnCount").asInt()).isEqualTo(0);
        assertThat(Instant.parse(tree.get("createdAt").asText())).isEqualTo(NOW);
        assertThat(Instant.parse(tree.get("expiresAt").asText())).isEqualTo(SESSION_EXPIRY);
        assertThat(tree.get("version").asLong()).isEqualTo(1);

        // Row updated, not inserted: exactly one row, with the patched text.
        assertThat(jdbcClient.sql("select count(*) from interview_session")
                .query(Long.class).single()).isEqualTo(1);
        var row = storedRow(sessionId);
        assertThat(row[0]).isEqualTo("DRAFT");
        assertThat(row[1]).isEqualTo(PATCHED_ROLE);
        assertThat(row[2]).isEqualTo(PATCHED_PROFILE);
        assertThat(row[3]).isEqualTo(PATCHED_JD);
        assertThat(row[4]).isEqualTo(1L);
        assertThat(row[5]).as("PATCH must not freeze the context").isNull();

        // The response body never carries candidate text.
        assertThat(body).doesNotContain(PATCHED_ROLE);
        assertThat(body).doesNotContain(PATCHED_PROFILE);
        assertThat(body).doesNotContain(PATCHED_JD);
        assertThat(body).doesNotContain(TARGET_ROLE);
        assertThat(body).doesNotContain(PROFILE_TEXT);
        assertThat(body).doesNotContain(rawToken);
    }

    @Test
    void staleExpectedVersionReturns409AndLeavesTheRowUnchanged() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-patch-stale");
        long sessionId = givenOwnedSession(rawToken);
        var before = storedRow(sessionId);

        var stale = patchContext(rawToken, sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 999L));

        assertThat(stale.getResponse().getStatus()).isEqualTo(409);
        var problem = objectMapper.readTree(responseBody(stale));
        assertThat(problem.get("code").asText()).isEqualTo("SESSION_VERSION_CONFLICT");
        assertThat(problem.get("type").asText())
                .isEqualTo("https://global-ready.dev/problems/session-version-conflict");
        assertThat(problem.get("title").asText()).isNotBlank();
        assertThat(problem.get("status").asInt()).isEqualTo(409);
        assertThat(problem.get("detail").asText()).isNotBlank();
        assertThat(problem.get("instance").asText())
                .isEqualTo(SESSION_PATH_PREFIX + sessionId + "/context");
        assertThat(problem.get("correlationId").asText()).isEqualTo(CORRELATION_PIN);
        assertThat(problem.get("retryable").asBoolean()).isFalse();
        // The problem names no candidate text and no stored version value.
        var raw = responseBody(stale);
        assertThat(raw).doesNotContain(PATCHED_ROLE);
        assertThat(raw).doesNotContain(PATCHED_PROFILE);
        assertThat(raw).doesNotContain("999");

        // The row is unchanged: version and context survived untouched.
        assertThat(storedRow(sessionId)).isEqualTo(before);

        // The version really is still the old one: the correct PATCH succeeds.
        var corrected = patchContext(rawToken, sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));
        assertThat(corrected.getResponse().getStatus()).isEqualTo(200);
        assertThat(objectMapper.readTree(responseBody(corrected)).get("version").asLong())
                .isEqualTo(1);
    }

    @Test
    void patchOnReadySessionReturns409SessionInvalidStateWithoutMutating() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-patch-ready");
        long sessionId = givenOwnedSession(rawToken);

        when(clock.instant()).thenReturn(NOW.plus(Duration.ofMinutes(5)));
        var prepared = prepareSession(rawToken, sessionId);
        assertThat(prepared.getResponse().getStatus()).isEqualTo(200);
        var preparedVersion = objectMapper.readTree(responseBody(prepared))
                .get("version").asLong();
        var frozenRow = storedRow(sessionId);
        assertThat(frozenRow[0]).isEqualTo("READY");
        assertThat(frozenRow[5]).isNotNull();

        var patched = patchContext(rawToken, sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, preparedVersion));

        assertThat(patched.getResponse().getStatus()).isEqualTo(409);
        var problem = objectMapper.readTree(responseBody(patched));
        assertThat(problem.get("code").asText()).isEqualTo("SESSION_INVALID_STATE");
        assertThat(problem.get("type").asText())
                .isEqualTo("https://global-ready.dev/problems/session-invalid-state");
        assertThat(problem.get("status").asInt()).isEqualTo(409);
        assertThat(problem.get("correlationId").asText()).isEqualTo(CORRELATION_PIN);
        assertThat(responseBody(patched)).doesNotContain(PATCHED_ROLE);
        assertThat(responseBody(patched)).doesNotContain(PATCHED_PROFILE);

        // READY context is immutable: state, text, version and freeze stamp
        // are exactly what prepare wrote.
        assertThat(storedRow(sessionId)).isEqualTo(frozenRow);
    }

    @Test
    void patchInvalidContextReturns422AndMalformedRequestsReturn400WithoutMutation()
            throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-patch-invalid");
        long sessionId = givenOwnedSession(rawToken);
        var before = storedRow(sessionId);

        var blank = patchContext(rawToken, sessionId,
                patchBody("   ", PATCHED_PROFILE, PATCHED_JD, 0L));
        assertThat(blank.getResponse().getStatus()).isEqualTo(422);
        var blankProblem = objectMapper.readTree(responseBody(blank));
        assertThat(blankProblem.get("code").asText()).isEqualTo("SESSION_CONTEXT_INVALID");
        assertThat(blankProblem.get("type").asText())
                .isEqualTo("https://global-ready.dev/problems/session-context-invalid");
        assertThat(blankProblem.get("status").asInt()).isEqualTo(422);
        assertThat(blankProblem.get("detail").asText()).contains("targetRole");
        assertThat(responseBody(blank)).doesNotContain("   ");

        var controlChars = patchContext(rawToken, sessionId,
                "{\"targetRole\":\"Role\\u0007Beeper\",\"profileText\":\""
                        + PATCHED_PROFILE + "\",\"expectedVersion\":0}");
        assertThat(controlChars.getResponse().getStatus()).isEqualTo(422);
        var controlProblem = objectMapper.readTree(responseBody(controlChars));
        assertThat(controlProblem.get("code").asText()).isEqualTo("SESSION_CONTEXT_INVALID");
        assertThat(controlProblem.get("detail").asText()).contains("targetRole");
        assertThat(responseBody(controlChars)).doesNotContain("Beeper");

        var oversized = "x".repeat(250);
        var tooLong = patchContext(rawToken, sessionId,
                patchBody(oversized, PATCHED_PROFILE, PATCHED_JD, 0L));
        assertThat(tooLong.getResponse().getStatus()).isEqualTo(422);
        var tooLongProblem = objectMapper.readTree(responseBody(tooLong));
        assertThat(tooLongProblem.get("code").asText()).isEqualTo("SESSION_CONTEXT_INVALID");
        assertThat(responseBody(tooLong)).doesNotContain("xxxxx");

        // Malformed requests: missing expectedVersion (bean validation) and
        // syntactically invalid JSON. Both are 400 and mutate nothing.
        var missingVersion = patchContext(rawToken, sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, null));
        assertThat(missingVersion.getResponse().getStatus()).isEqualTo(400);

        var malformed = patchContext(rawToken, sessionId,
                "{\"targetRole\":\"" + PATCHED_ROLE + "\",\"profileText\":");
        assertThat(malformed.getResponse().getStatus()).isEqualTo(400);
        assertThat(responseBody(malformed)).doesNotContain(PATCHED_ROLE);

        // Every rejection left version, state and stored text unchanged.
        assertThat(storedRow(sessionId)).isEqualTo(before);
    }

    @Test
    void concurrentPatchesWithTheSameVersionYieldExactlyOneWinner() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-patch-concurrent");
        long sessionId = givenOwnedSession(rawToken);
        var startGate = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<MvcResult> attempt = () -> {
                assertThat(startGate.await(10, TimeUnit.SECONDS)).isTrue();
                return patchContext(rawToken, sessionId,
                        patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));
            };
            var first = executor.submit(attempt);
            var second = executor.submit(attempt);
            startGate.countDown();
            int won = 0;
            int conflicted = 0;
            for (var outcome : List.of(first.get(30, TimeUnit.SECONDS),
                    second.get(30, TimeUnit.SECONDS))) {
                int status = outcome.getResponse().getStatus();
                if (status == 200) {
                    won++;
                } else if (status == 409) {
                    var problem = objectMapper.readTree(responseBody(outcome));
                    assertThat(problem.get("code").asText())
                            .isEqualTo("SESSION_VERSION_CONFLICT");
                    conflicted++;
                }
            }
            // Exactly one writer commits; the @Version backstop rejects the
            // stale writer with the same stable conflict problem.
            assertThat(won).isEqualTo(1);
            assertThat(conflicted).isEqualTo(1);

            var row = storedRow(sessionId);
            assertThat(row[0]).isEqualTo("DRAFT");
            assertThat(row[1]).isEqualTo(PATCHED_ROLE);
            assertThat(row[4]).as("the version advanced exactly once").isEqualTo(1L);
            assertThat(jdbcClient.sql("select count(*) from interview_session")
                    .query(Long.class).single()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void patchExpiredSessionReturnsTheUnified404AndLeavesTheRowUnchanged() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-patch-expired");
        var foreignToken = givenUnboundGrant("raw-token-patch-expired-foreign");
        long sessionId = givenOwnedSession(rawToken);
        var before = storedRow(sessionId);

        when(clock.instant()).thenReturn(SESSION_EXPIRY);
        var expired = patchContext(rawToken, sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));
        assertThat(expired.getResponse().getStatus()).isEqualTo(404);

        // Same path and correlation: expiry is indistinguishable from a
        // foreign token's 404 (recorded #6 non-enumeration decision).
        when(clock.instant()).thenReturn(NOW);
        var foreign = patchContext(foreignToken, sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(responseBody(expired)).isEqualTo(responseBody(foreign));

        var problem = objectMapper.readTree(responseBody(expired));
        assertThat(problem.get("code").asText()).isEqualTo("SESSION_NOT_FOUND");
        assertThat(problem.get("status").asInt()).isEqualTo(404);

        // The rejected writes mutated nothing.
        assertThat(storedRow(sessionId)).isEqualTo(before);
    }

    @Test
    void patchForeignTokenUnboundGrantAndBadBearerAreRejectedWithoutEnumeration()
            throws Exception {
        fixedClock();
        var ownerToken = givenUnboundGrant("raw-token-patch-owner");
        var foreignToken = givenUnboundGrant("raw-token-patch-foreign");
        long sessionId = givenOwnedSession(ownerToken);
        var path = SESSION_PATH_PREFIX + sessionId + "/context";

        var foreign = patchContext(foreignToken, sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));
        var nonexistent = patchContext(ownerToken, sessionId + 999_000,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));
        var unbound = patchContext(givenUnboundGrant("raw-token-patch-unbound"),
                sessionId, patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));

        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(nonexistent.getResponse().getStatus()).isEqualTo(404);
        assertThat(unbound.getResponse().getStatus()).isEqualTo(404);

        // Same requested path and pinned correlation: byte-identical 404s.
        assertThat(responseBody(foreign)).isEqualTo(responseBody(unbound));
        var foreignProblem = objectMapper.readTree(responseBody(foreign));
        var nonexistentProblem = objectMapper.readTree(responseBody(nonexistent));
        assertThat(foreignProblem.get("code").asText()).isEqualTo("SESSION_NOT_FOUND");
        assertThat(nonexistentProblem.get("code").asText()).isEqualTo("SESSION_NOT_FOUND");
        var sharedNames = new LinkedHashSet<String>();
        sharedNames.addAll(foreignProblem.propertyNames());
        sharedNames.addAll(nonexistentProblem.propertyNames());
        sharedNames.remove("instance");
        for (var name : sharedNames) {
            assertThat(String.valueOf(foreignProblem.get(name)))
                    .as(name)
                    .isEqualTo(String.valueOf(nonexistentProblem.get(name)));
        }
        assertThat(responseBody(foreign)).doesNotContain(PATCHED_ROLE);
        assertThat(responseBody(foreign)).doesNotContain(foreignToken);
        assertThat(responseBody(foreign)).doesNotContain(sha256Hex(ownerToken));

        // Missing, garbage, and non-Bearer authorization headers are 401.
        var missing = patchContext(null, sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));
        var garbage = patchContext("raw-token-never-issued", sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));
        var nonBearer = mockMvc.perform(MockMvcRequestBuilders.patch(path)
                        .header("X-Correlation-Id", CORRELATION_PIN)
                        .header("Authorization", "Basic dXNlcjpwYXNz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L)))
                .andReturn();
        for (var result : List.of(missing, garbage, nonBearer)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(401);
            assertThat(objectMapper.readTree(responseBody(result)).get("code").asText())
                    .isEqualTo("GRANT_INVALID");
        }
        assertThat(responseBody(missing)).isEqualTo(responseBody(garbage));
        assertThat(responseBody(missing)).isEqualTo(responseBody(nonBearer));
        assertThat(responseBody(missing)).doesNotContain(ownerToken);

        // Nothing was mutated by any rejected call.
        var row = storedRow(sessionId);
        assertThat(row[0]).isEqualTo("DRAFT");
        assertThat(row[1]).isEqualTo(TARGET_ROLE);
        assertThat(row[4]).isEqualTo(0L);
    }

    @Test
    void prepareHappyPathFreezesContextOnceAndReturnsTheReadyVersionedBody() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-prepare-happy");
        long sessionId = givenOwnedSession(rawToken);

        var prepareInstant = NOW.plus(Duration.ofMinutes(5));
        when(clock.instant()).thenReturn(prepareInstant);

        var prepared = prepareSession(rawToken, sessionId);
        assertThat(prepared.getResponse().getStatus()).isEqualTo(200);
        var body = responseBody(prepared);
        var tree = objectMapper.readTree(body);

        var fieldNames = new LinkedHashSet<String>();
        fieldNames.addAll(tree.propertyNames());
        assertThat(fieldNames).containsExactly("id", "state", "mode", "maxTurns",
                "answeredTurnCount", "createdAt", "expiresAt", "version");
        assertThat(fieldNames).hasSize(8);
        assertThat(tree.get("id").asLong()).isEqualTo(sessionId);
        assertThat(tree.get("state").asText()).isEqualTo("READY");
        assertThat(tree.get("version").asLong()).isEqualTo(1);
        assertThat(Instant.parse(tree.get("createdAt").asText())).isEqualTo(NOW);
        assertThat(Instant.parse(tree.get("expiresAt").asText())).isEqualTo(SESSION_EXPIRY);
        assertThat(body).doesNotContain(PROFILE_TEXT);
        assertThat(body).doesNotContain(JOB_DESCRIPTION);
        assertThat(body).doesNotContain(rawToken);

        // The freeze stamp was written exactly once, at the prepare instant,
        // and the context text survived into READY.
        var row = storedRow(sessionId);
        assertThat(row[0]).isEqualTo("READY");
        assertThat(row[1]).isEqualTo(TARGET_ROLE);
        assertThat(row[2]).isEqualTo(PROFILE_TEXT);
        assertThat(row[4]).isEqualTo(1L);
        assertThat(row[5]).isEqualTo(prepareInstant);
    }

    @Test
    void repeatedPrepareInReadyReturnsTheExistingResultWithoutSecondMutation()
            throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-prepare-repeat");
        long sessionId = givenOwnedSession(rawToken);

        when(clock.instant()).thenReturn(NOW.plus(Duration.ofMinutes(5)));
        var first = prepareSession(rawToken, sessionId);
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        var firstBody = responseBody(first);
        var frozenRow = storedRow(sessionId);
        assertThat(frozenRow[0]).isEqualTo("READY");

        // A repeated prepare returns the existing READY result byte for byte.
        var second = prepareSession(rawToken, sessionId);
        assertThat(second.getResponse().getStatus()).isEqualTo(200);
        assertThat(responseBody(second)).isEqualTo(firstBody);

        // No second mutation: version and freeze stamp are unchanged, and a
        // later clock instant was not stamped over the original freeze.
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofMinutes(9)));
        var third = prepareSession(rawToken, sessionId);
        assertThat(third.getResponse().getStatus()).isEqualTo(200);
        assertThat(responseBody(third)).isEqualTo(firstBody);
        assertThat(storedRow(sessionId)).isEqualTo(frozenRow);
    }

    @Test
    void prepareBlankStoredContextFailsClosedThenValidContextPreparesIdempotently()
            throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-prepare-blank");
        long sessionId = givenOwnedSession(rawToken);

        // A row reset out-of-band to the canonical empty-draft shape (the
        // create and PATCH endpoints themselves reject blank context) must
        // fail closed at prepare: no READY state, no freeze stamp.
        jdbcClient.sql("""
                        update interview_session
                        set target_role = '', profile_text = '', job_description_text = null
                        where id = ?
                        """)
                .param(sessionId)
                .update();

        when(clock.instant()).thenReturn(NOW.plus(Duration.ofMinutes(5)));
        var blank = prepareSession(rawToken, sessionId);
        assertThat(blank.getResponse().getStatus()).isEqualTo(422);
        var blankProblem = objectMapper.readTree(responseBody(blank));
        assertThat(blankProblem.get("code").asText()).isEqualTo("SESSION_CONTEXT_INVALID");
        assertThat(blankProblem.get("type").asText())
                .isEqualTo("https://global-ready.dev/problems/session-context-invalid");
        assertThat(blankProblem.get("status").asInt()).isEqualTo(422);
        assertThat(blankProblem.get("detail").asText()).contains("targetRole");
        var afterBlank = storedRow(sessionId);
        assertThat(afterBlank[0]).as("prepare must not change the state").isEqualTo("DRAFT");
        assertThat(afterBlank[5]).as("prepare must not freeze blank context").isNull();

        // A valid PATCH repairs the row; prepare then succeeds, and a
        // repeated prepare returns the same result without a second mutation.
        var patched = patchContext(rawToken, sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));
        assertThat(patched.getResponse().getStatus()).isEqualTo(200);

        var prepared = prepareSession(rawToken, sessionId);
        assertThat(prepared.getResponse().getStatus()).isEqualTo(200);
        var preparedBody = responseBody(prepared);
        assertThat(objectMapper.readTree(preparedBody).get("state").asText())
                .isEqualTo("READY");
        var frozenRow = storedRow(sessionId);
        assertThat(frozenRow[0]).isEqualTo("READY");
        assertThat(frozenRow[1]).isEqualTo(PATCHED_ROLE);
        assertThat(frozenRow[5]).isNotNull();

        var repeated = prepareSession(rawToken, sessionId);
        assertThat(repeated.getResponse().getStatus()).isEqualTo(200);
        assertThat(responseBody(repeated)).isEqualTo(preparedBody);
        assertThat(storedRow(sessionId)).isEqualTo(frozenRow);
    }

    @Test
    void prepareExpiredSessionReturnsTheUnified404() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-prepare-expired");
        var foreignToken = givenUnboundGrant("raw-token-prepare-expired-foreign");
        long sessionId = givenOwnedSession(rawToken);
        var before = storedRow(sessionId);

        when(clock.instant()).thenReturn(SESSION_EXPIRY);
        var expired = prepareSession(rawToken, sessionId);
        assertThat(expired.getResponse().getStatus()).isEqualTo(404);

        // Same path and correlation: expiry is indistinguishable from a
        // foreign token's 404 (recorded #6 non-enumeration decision).
        when(clock.instant()).thenReturn(NOW);
        var foreign = prepareSession(foreignToken, sessionId);
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(responseBody(expired)).isEqualTo(responseBody(foreign));
        assertThat(objectMapper.readTree(responseBody(expired)).get("code").asText())
                .isEqualTo("SESSION_NOT_FOUND");

        // The row is untouched and still DRAFT with an unfrozen context.
        assertThat(storedRow(sessionId)).isEqualTo(before);
        assertThat(before[5]).as("expired prepare must not freeze").isNull();
    }

    @Test
    void noCandidateTextOrTokenAppearsInStorageOrLogsOnPatchAndPrepare(
            CapturedOutput output) throws Exception {
        fixedClock();
        var rawToken = "raw-token-edit-privacy-é-Z9";
        var uniqueProfile = "unique-patched-profile-phrase-é-7Qf2";
        var uniqueJd = "unique-patched-jd-phrase-é-K4x";
        givenUnboundGrant(rawToken);
        long sessionId = givenOwnedSession(rawToken);

        var patched = patchContext(rawToken, sessionId,
                patchBody(PATCHED_ROLE, uniqueProfile, uniqueJd, 0L));
        assertThat(patched.getResponse().getStatus()).isEqualTo(200);

        // Rejected edit path while still DRAFT: invalid context → 422.
        var invalid = patchContext(rawToken, sessionId,
                patchBody("   ", uniqueProfile, uniqueJd, 1L));
        assertThat(invalid.getResponse().getStatus()).isEqualTo(422);

        var prepared = prepareSession(rawToken, sessionId);
        assertThat(prepared.getResponse().getStatus()).isEqualTo(200);

        // Rejected paths on the frozen session: stale PATCH → 409, repeated
        // prepare → idempotent 200.
        var stale = patchContext(rawToken, sessionId,
                patchBody("Another Role", uniqueProfile, uniqueJd, 999L));
        assertThat(stale.getResponse().getStatus()).isEqualTo(409);
        var repeated = prepareSession(rawToken, sessionId);
        assertThat(repeated.getResponse().getStatus()).isEqualTo(200);

        // No grant column may carry the raw token or the unique text. The
        // session row legitimately stores the candidate context text
        // (canonical §2.2: the context is owned by the session row), so it
        // is scanned for token material only.
        jdbcClient.sql("select * from anonymous_access_grant")
                .query((rs, rowNum) -> {
                    var meta = rs.getMetaData();
                    for (int column = 1; column <= meta.getColumnCount(); column++) {
                        var value = rs.getString(column);
                        if (value == null) {
                            continue;
                        }
                        assertThat(value).doesNotContain(rawToken);
                        assertThat(value).doesNotContain(uniqueProfile);
                        assertThat(value).doesNotContain(uniqueJd);
                    }
                    return null;
                })
                .list();
        jdbcClient.sql("select * from interview_session")
                .query((rs, rowNum) -> {
                    var meta = rs.getMetaData();
                    for (int column = 1; column <= meta.getColumnCount(); column++) {
                        var value = rs.getString(column);
                        if (value == null) {
                            continue;
                        }
                        assertThat(value).doesNotContain(rawToken);
                        assertThat(value).doesNotContain(sha256Hex(rawToken));
                    }
                    return null;
                })
                .list();

        // Logs and any written output must not carry the raw values.
        var written = output.toString();
        assertThat(written).doesNotContain(rawToken);
        assertThat(written).doesNotContain(uniqueProfile);
        assertThat(written).doesNotContain(uniqueJd);
        assertThat(written).doesNotContain(sha256Hex(rawToken));

        // Response bodies carry contract fields only.
        for (var result : List.of(patched, prepared, stale, invalid, repeated)) {
            var bodyText = responseBody(result);
            assertThat(bodyText).doesNotContain(rawToken);
            assertThat(bodyText).doesNotContain(uniqueProfile);
            assertThat(bodyText).doesNotContain(uniqueJd);
        }
    }

    @Test
    void openApiDocumentsPatchAndPrepareWithBearerAndStableErrors() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-openapi-edit");
        long sessionId = givenOwnedSession(rawToken);
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofMinutes(5)));
        var patched = patchContext(rawToken, sessionId,
                patchBody(PATCHED_ROLE, PATCHED_PROFILE, PATCHED_JD, 0L));
        assertThat(patched.getResponse().getStatus()).isEqualTo(200);
        var prepared = prepareSession(rawToken, sessionId);
        assertThat(prepared.getResponse().getStatus()).isEqualTo(200);

        var docs = mockMvc.perform(MockMvcRequestBuilders.get("/api-docs")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .status().isOk())
                .andReturn().getResponse().getContentAsString();

        var docTree = objectMapper.readTree(docs);
        var patchOperation = docTree.at(
                "/paths/~1api~1v1~1interview-sessions~1{sessionId}~1context/patch");
        assertThat(patchOperation.isMissingNode()).isFalse();
        var patchSlice = patchOperation.toString();
        assertThat(patchSlice).contains("bearerAuth");
        assertThat(patchSlice).contains("expectedVersion");
        assertThat(patchSlice).contains("requestBody");
        var patchResponses = patchOperation.get("responses");
        for (var status : List.of("200", "401", "404", "409", "422")) {
            assertThat(patchResponses.has(status))
                    .as("PATCH documents %s", status).isTrue();
        }
        // PATCH requires no idempotency header (full-context replacement).
        assertThat(patchSlice).doesNotContain("Idempotency-Key");

        var prepareOperation = docTree.at(
                "/paths/~1api~1v1~1interview-sessions~1{sessionId}~1prepare/post");
        assertThat(prepareOperation.isMissingNode()).isFalse();
        var prepareSlice = prepareOperation.toString();
        assertThat(prepareSlice).contains("bearerAuth");
        var prepareResponses = prepareOperation.get("responses");
        for (var status : List.of("200", "401", "404", "409")) {
            assertThat(prepareResponses.has(status))
                    .as("prepare documents %s", status).isTrue();
        }
        assertThat(prepareSlice).doesNotContain("Idempotency-Key");

        // The versioned response schema is declared for both operations.
        assertThat(docs).contains("\"InterviewSessionVersionedResponse\"");

        // No sensitive example values may leak into the document.
        assertThat(docs).doesNotContain(rawToken);
        assertThat(docs).doesNotContain(sha256Hex(rawToken));
        assertThat(docs).doesNotContain(TARGET_ROLE);
        assertThat(docs).doesNotContain(PATCHED_PROFILE);
        assertThat(docs).doesNotContain(PROFILE_TEXT);
        assertThat(docs).doesNotContain(JOB_DESCRIPTION);
        assertThat(docs).doesNotContain(PATCHED_JD);
    }
}
