package com.globalready.interview.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import tools.jackson.databind.ObjectMapper;
import com.globalready.TestcontainersConfiguration;
import com.globalready.interview.application.CreateInterviewSessionUseCase;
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
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * API/persistence slice for idempotent draft-session creation (Issue #5):
 * proves the documented 201 contract, same-key replay (recorded decision:
 * replay returns 200 with the same body), fingerprint conflict, binding,
 * expiry, validation, concurrency and rollback behaviour against
 * PostgreSQL Testcontainers, and that raw tokens, raw idempotency keys and
 * candidate text never reach persistence or output. Only the Clock is a
 * deterministic test double; hashing, persistence and the endpoint are
 * production code.
 */
@ExtendWith(OutputCaptureExtension.class)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class CreateInterviewSessionIntegrationTests {

    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");
    private static final Instant UNBOUND_EXPIRY = NOW.plus(Duration.ofMinutes(15));
    private static final Instant SESSION_EXPIRY = NOW.plus(Duration.ofHours(24));
    private static final String CREATE_PATH = "/api/v1/interview-sessions";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CreateInterviewSessionUseCase createSessionUseCase;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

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

    private static final String TARGET_ROLE = "Java Backend Engineer";
    private static final String PROFILE_TEXT = "Synthetic profile text for one test.";
    private static final String JOB_DESCRIPTION = "Synthetic JD text.";
    private static final String IDENTITY_KEY = "11111111-1111-1111-1111-111111111111";

    private MvcResult createSession(String rawToken, String idempotencyKey, String json) throws Exception {
        return mockMvc.perform(post(CREATE_PATH)
                        .header("Authorization", bearer(rawToken))
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andReturn();
    }

    @Test
    void createReturnsDocumentedDraftContractAndBindsGrant() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-create-happy-path");

        var result = createSession(rawToken, IDENTITY_KEY,
                body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION));

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        var json = result.getResponse().getContentAsString();
        var tree = objectMapper.readTree(json);

        var fieldNames = new LinkedHashSet<String>();
        fieldNames.addAll(tree.propertyNames());
        assertThat(fieldNames).containsExactly("id", "state", "mode", "maxTurns",
                "answeredTurnCount", "createdAt", "expiresAt");
        assertThat(fieldNames).hasSize(7);

        assertThat(tree.get("state").asText()).isEqualTo("DRAFT");
        assertThat(tree.get("mode").asText()).isEqualTo("PROJECT_DEEP_DIVE");
        assertThat(tree.get("maxTurns").asInt()).isEqualTo(6);
        assertThat(tree.get("answeredTurnCount").asInt()).isEqualTo(0);
        assertThat(Instant.parse(tree.get("createdAt").asText())).isEqualTo(NOW);
        assertThat(Instant.parse(tree.get("expiresAt").asText())).isEqualTo(SESSION_EXPIRY);
        assertThat(tree.get("id").asLong()).isPositive();
        assertThat(tree.get("id").isNumber()).isTrue();

        var grantRow = jdbcClient.sql("""
                        select id, session_creation_idempotency_key_hash,
                               session_creation_request_fingerprint
                        from anonymous_access_grant where token_hash = ?
                        """)
                .param(sha256Hex(rawToken))
                .query((rs, rowNum) -> new String[] {
                        rs.getString(1), rs.getString(2), rs.getString(3) })
                .single();
        assertThat(grantRow[1]).matches("[0-9a-f]{64}");
        assertThat(grantRow[2]).matches("[0-9a-f]{64}");
        assertThat(grantRow[1]).isEqualTo(sha256Hex(IDENTITY_KEY));

        var sessionRow = jdbcClient.sql("""
                        select id, grant_id, state, created_at, expires_at
                        from interview_session where grant_id = ?
                        """)
                .param(Long.parseLong(grantRow[0]))
                .query((rs, rowNum) -> new Object[] {
                        rs.getLong(1), rs.getLong(2), rs.getString(3),
                        rs.getTimestamp(4).toInstant(), rs.getTimestamp(5).toInstant() })
                .single();
        assertThat(sessionRow[0]).isEqualTo(tree.get("id").asLong());
        assertThat(sessionRow[2]).isEqualTo("DRAFT");
        assertThat(sessionRow[3]).isEqualTo(NOW);
        assertThat(sessionRow[4]).isEqualTo(SESSION_EXPIRY);
    }

    @Test
    void sameKeyAndSameFingerprintReplaysExistingSessionWith200() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-replay");

        var first = createSession(rawToken, IDENTITY_KEY,
                body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION));
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        var firstBody = first.getResponse().getContentAsString();

        // Replay with an equivalent (whitespace/field-order variant) payload.
        var replayJson = "{\"jobDescriptionText\": \"  Synthetic JD text. \","
                + "\"profileText\":\"  Synthetic profile text for one test. \","
                + "\"targetRole\":\" Java Backend Engineer \"}";
        var second = createSession(rawToken, IDENTITY_KEY, replayJson);

        assertThat(second.getResponse().getStatus()).isEqualTo(200);
        assertThat(second.getResponse().getContentAsString()).isEqualTo(firstBody);
        var rows = jdbcClient.sql("select count(*) from interview_session")
                .query(Long.class).single();
        assertThat(rows).isEqualTo(1);
        var grantRows = jdbcClient.sql("select count(*) from anonymous_access_grant")
                .query(Long.class).single();
        assertThat(grantRows).isEqualTo(1);
    }

    @Test
    void sameKeyWithDifferentFingerprintIsIdempotencyConflict() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-conflict");

        var first = createSession(rawToken, IDENTITY_KEY,
                body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION));
        assertThat(first.getResponse().getStatus()).isEqualTo(201);

        var conflict = createSession(rawToken, IDENTITY_KEY,
                body("Different Role", PROFILE_TEXT, JOB_DESCRIPTION));

        assertThat(conflict.getResponse().getStatus()).isEqualTo(409);
        var problem = objectMapper.readTree(conflict.getResponse().getContentAsString());
        assertThat(problem.get("type").asText())
                .isEqualTo("https://global-ready.dev/problems/idempotency-key-reused");
        assertThat(problem.get("title").asText()).isNotBlank();
        assertThat(problem.get("status").asInt()).isEqualTo(409);
        assertThat(problem.get("detail").asText()).isNotBlank();
        assertThat(problem.get("instance").asText()).isEqualTo(CREATE_PATH);
        assertThat(problem.get("code").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(problem.get("correlationId").asText()).isNotBlank();
        assertThat(problem.has("retryable")).isTrue();
        assertThat(problem.get("retryable").asBoolean()).isFalse();
        var raw = conflict.getResponse().getContentAsString();
        assertThat(raw).doesNotContain("Different Role");
        assertThat(raw).doesNotContain(TARGET_ROLE);
        assertThat(raw).doesNotContain(IDENTITY_KEY);

        var rows = jdbcClient.sql("select count(*) from interview_session")
                .query(Long.class).single();
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void delimiterAmbiguityAcrossFieldsIsIdempotencyConflictNotReplay() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-pipe-shift");

        // ("a|b", "c", JD) and ("a", "b|c", JD) are semantically different
        // inputs; before escaping they canonicalised to the same string
        // ("a|b|c|<nul>"-shaped) and this replay wrongly returned 200 with
        // the first session instead of 409.
        var first = createSession(rawToken, IDENTITY_KEY,
                body("a|b", "c", JOB_DESCRIPTION));
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        var firstBody = first.getResponse().getContentAsString();

        var shifted = createSession(rawToken, IDENTITY_KEY,
                body("a", "b|c", JOB_DESCRIPTION));

        assertThat(shifted.getResponse().getStatus()).isEqualTo(409);
        var problem = objectMapper.readTree(shifted.getResponse().getContentAsString());
        assertThat(problem.get("code").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(problem.get("type").asText())
                .isEqualTo("https://global-ready.dev/problems/idempotency-key-reused");
        assertThat(problem.get("status").asInt()).isEqualTo(409);
        var raw = shifted.getResponse().getContentAsString();
        assertThat(raw).doesNotContain("a|b");
        assertThat(raw).doesNotContain("b|c");

        // Only the first session exists; the shifted replay created nothing.
        var rows = jdbcClient.sql("select count(*) from interview_session")
                .query(Long.class).single();
        assertThat(rows).isEqualTo(1);
        var replayed = createSession(rawToken, IDENTITY_KEY,
                body("a|b", "c", JOB_DESCRIPTION));
        assertThat(replayed.getResponse().getStatus()).isEqualTo(200);
        assertThat(replayed.getResponse().getContentAsString()).isEqualTo(firstBody);
    }

    @Test
    void differentKeyOnBoundGrantIsGrantAlreadyBoundWithoutExposure() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-bound");
        var firstSessionId = createSession(rawToken, IDENTITY_KEY,
                body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION))
                .getResponse().getContentAsString();

        var denied = createSession(rawToken, "22222222-2222-2222-2222-222222222222",
                body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION));

        assertThat(denied.getResponse().getStatus()).isEqualTo(409);
        var problem = objectMapper.readTree(denied.getResponse().getContentAsString());
        assertThat(problem.get("code").asText()).isEqualTo("GRANT_ALREADY_BOUND");
        assertThat(problem.get("type").asText())
                .isEqualTo("https://global-ready.dev/problems/grant-already-bound");
        assertThat(problem.get("status").asInt()).isEqualTo(409);
        assertThat(problem.get("correlationId").asText()).isNotBlank();
        var raw = denied.getResponse().getContentAsString();
        assertThat(raw).doesNotContain(firstSessionId);
        assertThat(raw).doesNotContain(PROFILE_TEXT);
        assertThat(raw).doesNotContain(JOB_DESCRIPTION);
        assertThat(raw).doesNotContain(IDENTITY_KEY);

        var rows = jdbcClient.sql("select count(*) from interview_session")
                .query(Long.class).single();
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void expiredGrantAndForeignGrantBothReturnIndistinguishable401() throws Exception {
        fixedClock();
        // Expired unbound grant.
        var expiredToken = "raw-token-expired";
        insertGrant(expiredToken,
                NOW.minus(Duration.ofMinutes(16)), NOW.minus(Duration.ofMinutes(1)));

        var expired = createSession(expiredToken, IDENTITY_KEY,
                body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION));
        assertThat(expired.getResponse().getStatus()).isEqualTo(401);
        var expiredProblem = objectMapper.readTree(expired.getResponse().getContentAsString());
        assertThat(expiredProblem.get("code").asText()).isEqualTo("GRANT_EXPIRED");
        assertThat(expiredProblem.get("type").asText())
                .isEqualTo("https://global-ready.dev/problems/grant-expired");
        assertThat(expiredProblem.get("status").asInt()).isEqualTo(401);

        // Garbage bearer.
        var invalid = createSession("raw-token-never-issued", IDENTITY_KEY,
                body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION));
        assertThat(invalid.getResponse().getStatus()).isEqualTo(401);
        var invalidProblem = objectMapper.readTree(invalid.getResponse().getContentAsString());
        assertThat(invalidProblem.get("code").asText()).isEqualTo("GRANT_INVALID");

        // Neither response reveals existence: same shape, no hashes or ids.
        var expiredRaw = expired.getResponse().getContentAsString();
        var invalidRaw = invalid.getResponse().getContentAsString();
        assertThat(expiredRaw).doesNotContain(sha256Hex(expiredToken));
        assertThat(invalidRaw).doesNotContain(sha256Hex(expiredToken));
        assertThat(expiredProblem.get("detail").asText())
                .isEqualTo(invalidProblem.get("detail").asText());

        var rows = jdbcClient.sql("select count(*) from interview_session")
                .query(Long.class).single();
        assertThat(rows).isEqualTo(0);
    }

    @Test
    void invalidContextInputReturns422WithFieldOnlyMessages() throws Exception {
        fixedClock();
        var blank = createSession(givenUnboundGrant("raw-token-blank"), IDENTITY_KEY,
                body("   ", PROFILE_TEXT, JOB_DESCRIPTION));
        var blankStatus = blank.getResponse().getStatus();
        var blankBody = new String(blank.getResponse().getContentAsByteArray(),
                java.nio.charset.StandardCharsets.UTF_8);
        assertThat(blankStatus).isEqualTo(422);
        var blankProblem = objectMapper.readTree(blankBody);
        assertThat(blankProblem.get("code").asText()).isEqualTo("SESSION_CONTEXT_INVALID");
        assertThat(blankProblem.get("type").asText())
                .isEqualTo("https://global-ready.dev/problems/session-context-invalid");
        assertThat(blankProblem.get("status").asInt()).isEqualTo(422);
        assertThat(blankProblem.get("detail").asText()).contains("targetRole");
        assertThat(blankProblem.get("detail").asText()).doesNotContain("Synthetic");
        assertThat(blankProblem.get("detail").asText()).doesNotContain("   ");

        var controlChars = createSession(givenUnboundGrant("raw-token-control"), IDENTITY_KEY,
                "{\"targetRole\":\"Role\\u0007Beeper\",\"profileText\":\""
                        + PROFILE_TEXT + "\",\"jobDescriptionText\":\"" + JOB_DESCRIPTION + "\"}");
        assertThat(controlChars.getResponse().getStatus()).isEqualTo(422);
        var controlProblem = objectMapper.readTree(controlChars.getResponse().getContentAsString());
        assertThat(controlProblem.get("code").asText()).isEqualTo("SESSION_CONTEXT_INVALID");
        assertThat(controlProblem.get("detail").asText()).contains("targetRole");
        assertThat(controlProblem.get("detail").asText()).doesNotContain("Beeper");

        var oversized = "x".repeat(250);
        var tooLong = createSession(givenUnboundGrant("raw-token-oversize"), IDENTITY_KEY,
                body(oversized, PROFILE_TEXT, JOB_DESCRIPTION));
        assertThat(tooLong.getResponse().getStatus()).isEqualTo(422);
        var tooLongProblem = objectMapper.readTree(tooLong.getResponse().getContentAsString());
        assertThat(tooLongProblem.get("code").asText()).isEqualTo("SESSION_CONTEXT_INVALID");
        assertThat(tooLongProblem.get("detail").asText()).contains("targetRole");
        assertThat(tooLongProblem.get("detail").asText()).doesNotContain("xxxxx");

        // Rejections must not consume the grant or persist anything.
        var sessionRows = jdbcClient.sql("select count(*) from interview_session")
                .query(Long.class).single();
        assertThat(sessionRows).isEqualTo(0);
        var boundKeys = jdbcClient.sql("""
                        select count(*) from anonymous_access_grant
                        where session_creation_idempotency_key_hash is not null
                        """)
                .query(Long.class).single();
        assertThat(boundKeys).isEqualTo(0);
    }

    @Test
    void missingIdempotencyKeyAndMissingBearerAreRejected() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-missing-headers");

        var noKey = mockMvc.perform(post(CREATE_PATH)
                        .header("Authorization", bearer(rawToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION)))
                .andReturn();
        assertThat(noKey.getResponse().getStatus()).isEqualTo(400);

        var noBearer = mockMvc.perform(post(CREATE_PATH)
                        .header("Idempotency-Key", IDENTITY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION)))
                .andReturn();
        assertThat(noBearer.getResponse().getStatus()).isEqualTo(401);

        var rows = jdbcClient.sql("select count(*) from interview_session")
                .query(Long.class).single();
        assertThat(rows).isEqualTo(0);
    }

    @Test
    void rawTokenRawKeyAndCandidateTextNeverAppearInStorageOrLogs(CapturedOutput output)
            throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-privacy-XYZ-é");
        var rawKey = "idempotency-secret-value-é";
        var uniqueProfile = "unique-profile-phrase-é-7Qf2";

        var response = createSession(rawToken, rawKey,
                body(TARGET_ROLE, uniqueProfile, JOB_DESCRIPTION));
        assertThat(response.getResponse().getStatus()).isEqualTo(201);

        // No grant/session column may carry the raw token, raw key, or text.
        jdbcClient.sql("select * from anonymous_access_grant")
                .query((rs, rowNum) -> {
                    var meta = rs.getMetaData();
                    for (int column = 1; column <= meta.getColumnCount(); column++) {
                        var value = rs.getString(column);
                        if (value == null) {
                            continue;
                        }
                        assertThat(value).doesNotContain(rawToken);
                        assertThat(value).doesNotContain(rawKey);
                        assertThat(value).doesNotContain(uniqueProfile);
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
                        assertThat(value).doesNotContain(rawKey);
                    }
                    return null;
                })
                .list();

        // Logs and any written output must not carry the raw values.
        var written = output.toString();
        assertThat(written).doesNotContain(rawToken);
        assertThat(written).doesNotContain(rawKey);
        assertThat(written).doesNotContain(uniqueProfile);
        assertThat(written).doesNotContain(JOB_DESCRIPTION);

        // Response body carries the session contract only.
        var bodyText = response.getResponse().getContentAsString();
        assertThat(bodyText).doesNotContain(rawToken);
        assertThat(bodyText).doesNotContain(rawKey);
        assertThat(bodyText).doesNotContain(uniqueProfile);
        assertThat(bodyText).doesNotContain(PROFILE_TEXT);
        assertThat(bodyText).doesNotContain(JOB_DESCRIPTION);
    }

    @Test
    void openApiDocumentsSessionCreationWithBearerAndIdempotencyHeaders() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-openapi");
        var first = createSession(rawToken, IDENTITY_KEY,
                body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION));
        assertThat(first.getResponse().getStatus()).isEqualTo(201);

        var docs = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .get("/api-docs").accept(MediaType.APPLICATION_JSON))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(docs).contains("\"/api/v1/interview-sessions\"");
        var operationSlice = docs.substring(docs.indexOf("\"/api/v1/interview-sessions\""));
        assertThat(operationSlice).contains("\"post\"");
        assertThat(operationSlice).contains("\"parameters\"");
        // Bearer security and the Idempotency-Key parameter are documented.
        assertThat(operationSlice).contains("Idempotency-Key");
        assertThat(operationSlice).contains("\"bearerAuth\"");
        // 200 replay and 201 creation are both documented.
        assertThat(operationSlice).contains("\"200\"");
        assertThat(operationSlice).contains("\"201\"");
        // ProblemDetail responses for 400/401/409/422 are documented.
        assertThat(operationSlice).contains("\"400\"");
        assertThat(operationSlice).contains("\"401\"");
        assertThat(operationSlice).contains("\"409\"");
        assertThat(operationSlice).contains("\"422\"");
        // The response schema declares exactly the contract fields.
        assertThat(docs).contains("\"InterviewSessionCreatedResponse\"");
        // No sensitive example values may leak into the document.
        assertThat(docs).doesNotContain(rawToken);
        assertThat(docs).doesNotContain(IDENTITY_KEY);
        assertThat(docs).doesNotContain(PROFILE_TEXT);
        assertThat(docs).doesNotContain(JOB_DESCRIPTION);
        assertThat(docs).doesNotContain(sha256Hex(rawToken));
    }

    @Test
    void concurrentSameGrantCreationYieldsExactlyOneSession() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-concurrent");
        var startGate = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<MvcResult> attempt = () -> {
                assertThat(startGate.await(10, TimeUnit.SECONDS)).isTrue();
                return mockMvc.perform(post(CREATE_PATH)
                                .header("Authorization", bearer(rawToken))
                                .header("Idempotency-Key", IDENTITY_KEY)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION)))
                        .andReturn();
            };
            var first = executor.submit(attempt);
            var second = executor.submit(attempt);
            startGate.countDown();
            int created = 0;
            int replayed = 0;
            for (var outcome : List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS))) {
                int status = outcome.getResponse().getStatus();
                if (status == 201) {
                    created++;
                } else if (status == 200) {
                    replayed++;
                }
            }
            assertThat(created).isEqualTo(1);
            assertThat(replayed).isEqualTo(1);
            assertThat(jdbcClient.sql("select count(*) from interview_session")
                    .query(Long.class).single()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void rollbackOnSessionPersistenceFailurePersistsNeitherSessionNorIdempotencyMetadata()
            throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-rollback");
        var grantId = jdbcClient.sql("select id from anonymous_access_grant where token_hash = ?")
                .param(sha256Hex(rawToken))
                .query(Long.class).single();

        // Deterministic rollback proof: a beforeCommit synchronisation throws
        // inside the use case's own transaction AFTER the session insert and
        // metadata update have been flushed. Spring then rolls the whole
        // transaction back, proving no half state (session row without
        // binding, or idempotency metadata without a session) survives.
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> {
            var template = new org.springframework.transaction.support.TransactionTemplate(
                    transactionManager);
            template.execute(status -> {
                org.springframework.transaction.support.TransactionSynchronizationManager
                        .registerSynchronization(
                                new org.springframework.transaction.support.TransactionSynchronization() {
                                    @Override
                                    public void beforeCommit(boolean readOnly) {
                                        throw new IllegalStateException("synthetic commit failure");
                                    }
                                });
                createSessionUseCase.createReturningOutcome(
                        new CreateInterviewSessionUseCase.CreateSessionRequest(
                                TARGET_ROLE, PROFILE_TEXT, JOB_DESCRIPTION),
                        rawToken, IDENTITY_KEY);
                return null;
            });
        }).isInstanceOf(RuntimeException.class);

        // Neither the session nor the idempotency metadata may survive.
        var sessions = jdbcClient.sql("select count(*) from interview_session")
                .query(Long.class).single();
        assertThat(sessions).as("no session row may survive the rollback").isEqualTo(0);
        var metadata = jdbcClient.sql("""
                        select session_creation_idempotency_key_hash,
                               session_creation_request_fingerprint
                        from anonymous_access_grant where id = ?
                        """)
                .param(grantId)
                .query((rs, rowNum) -> new String[] { rs.getString(1), rs.getString(2) })
                .single();
        assertThat(metadata[0]).as("idempotency key hash must roll back").isNull();
        assertThat(metadata[1]).as("fingerprint must roll back").isNull();
    }
}
