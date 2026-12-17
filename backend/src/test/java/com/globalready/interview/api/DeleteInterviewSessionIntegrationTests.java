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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.ObjectMapper;

/**
 * API/persistence slice for owned, safe session deletion (Issue #8): proves
 * the documented DELETE contract against PostgreSQL Testcontainers:
 *
 * <ul>
 *   <li>one successful owner DELETE returns 204 with no body and removes the
 *       session row, the bound grant row, and the creation-idempotency
 *       metadata (stored on the grant) in one transaction — nothing
 *       orphaned;</li>
 *   <li>the deleted token can no longer authorise any request: GET, create,
 *       and a repeated DELETE all return 401 {@code GRANT_INVALID},
 *       byte-identical to the response for a never-issued token (recorded
 *       replay decision: the grant — the authorisation — is deleted
 *       atomically with the session, so a replayed DELETE is an
 *       authentication failure that reveals nothing about past sessions,
 *       satisfying the canonical non-enumeration requirement);</li>
 *   <li>a foreign token, an unbound grant, a nonexistent id, and an
 *       effectively expired session all return the same stable 404
 *       {@code SESSION_NOT_FOUND} and leave the target rows intact —
 *       logical expiry is never bypassed by deletion;</li>
 *   <li>a synthetic commit failure rolls the whole transaction back and
 *       leaves both rows intact (atomicity);</li>
 *   <li>after deletion no token material, hash, or candidate text remains in
 *       either table or in the captured logs;</li>
 *   <li>OpenAPI documents DELETE with bearerAuth, the sessionId parameter,
 *       204/401/404, no Idempotency-Key, and the recorded repeated-delete
 *       outcome.</li>
 * </ul>
 *
 * The persistence-level cascade direction (grant delete cascades the
 * session; session delete leaves the grant) stays covered by the Issue #3
 * tests in {@code InterviewPersistenceIntegrationTests}, which now also
 * serve this delete contract, plus a new service-level test there proving
 * the delete removes session, grant, and bound idempotency metadata
 * together. Only the Clock is a deterministic test double; hashing,
 * persistence and the endpoints are production code. Correlation IDs are
 * pinned to one safe value so ProblemDetail bodies can be compared byte for
 * byte.
 */
@ExtendWith(OutputCaptureExtension.class)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class DeleteInterviewSessionIntegrationTests {

    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");
    private static final Instant UNBOUND_EXPIRY = NOW.plus(Duration.ofMinutes(15));
    private static final Instant SESSION_EXPIRY = NOW.plus(Duration.ofHours(24));
    private static final String CREATE_PATH = "/api/v1/interview-sessions";
    private static final String SESSION_PATH_PREFIX = "/api/v1/interview-sessions/";
    private static final String CORRELATION_PIN = "issue8-delete";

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

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private com.globalready.interview.application.DeleteInterviewSessionUseCase deleteInterviewSession;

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

    private MvcResult createSession(String rawToken) throws Exception {
        return createSession(rawToken, IDENTITY_KEY);
    }

    private MvcResult createSession(String rawToken, String idempotencyKey) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post(CREATE_PATH)
                        .header("X-Correlation-Id", CORRELATION_PIN)
                        .header("Authorization", bearer(rawToken))
                        .header("Idempotency-Key", idempotencyKey)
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

    /** DELETE with a pinned correlation id; a null raw token sends no bearer. */
    private MvcResult deleteSession(String rawToken, long sessionId) throws Exception {
        var request = MockMvcRequestBuilders
                .delete(SESSION_PATH_PREFIX + sessionId)
                .header("X-Correlation-Id", CORRELATION_PIN);
        if (rawToken != null) {
            request = request.header("Authorization", bearer(rawToken));
        }
        return mockMvc.perform(request).andReturn();
    }

    private MvcResult getSession(String rawToken, long sessionId) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders
                        .get(SESSION_PATH_PREFIX + sessionId)
                        .header("X-Correlation-Id", CORRELATION_PIN)
                        .header("Authorization", bearer(rawToken)))
                .andReturn();
    }

    private static String responseBody(MvcResult result) {
        return new String(result.getResponse().getContentAsByteArray(),
                StandardCharsets.UTF_8);
    }

    private long grantRowCount() {
        return jdbcClient.sql("select count(*) from anonymous_access_grant")
                .query(Long.class).single();
    }

    private long sessionRowCount() {
        return jdbcClient.sql("select count(*) from interview_session")
                .query(Long.class).single();
    }

    private Long grantIdFor(String rawToken) {
        return jdbcClient.sql("select id from anonymous_access_grant where token_hash = ?")
                .param(sha256Hex(rawToken))
                .query(Long.class).single();
    }

    @Test
    void ownerDeleteReturns204WithNoBodyAndRemovesSessionGrantAndIdempotencyMetadata()
            throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-delete-owner");
        long sessionId = givenOwnedSession(rawToken);
        var grantId = grantIdFor(rawToken);
        assertThat(sessionRowCount()).isEqualTo(1);
        assertThat(grantRowCount()).isEqualTo(1);
        // The bound grant carries the creation-idempotency metadata (V2).
        var metadataBefore = jdbcClient.sql("""
                        select session_creation_idempotency_key_hash,
                               session_creation_request_fingerprint
                        from anonymous_access_grant where id = ?
                        """)
                .param(grantId)
                .query((rs, rowNum) -> new String[] { rs.getString(1), rs.getString(2) })
                .single();
        assertThat(metadataBefore[0]).isNotNull();
        assertThat(metadataBefore[1]).isNotNull();

        var deleted = deleteSession(rawToken, sessionId);

        assertThat(deleted.getResponse().getStatus()).isEqualTo(204);
        assertThat(responseBody(deleted)).as("204 must carry no body").isEmpty();

        // Session row, bound grant row, and the idempotency metadata stored
        // on that grant are all gone: no orphaned access/idempotency data.
        assertThat(sessionRowCount()).as("session row must be gone").isZero();
        assertThat(grantRowCount()).as("bound grant row must be gone").isZero();
        assertThat(jdbcClient.sql(
                        "select count(*) from anonymous_access_grant where id = ?")
                .param(grantId).query(Long.class).single()).isZero();
        assertThat(jdbcClient.sql("select count(*) from interview_session where id = ?")
                .param(sessionId).query(Long.class).single()).isZero();
    }

    @Test
    void postDeleteDeletedTokenAuthorisesNothingAndMatchesUnknownTokenResponses()
            throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-delete-reuse");
        long sessionId = givenOwnedSession(rawToken);
        assertThat(deleteSession(rawToken, sessionId).getResponse().getStatus())
                .isEqualTo(204);

        // The deleted token cannot read anything any more, and its 401 is
        // byte-identical to the 401 for a never-issued token (same path and
        // pinned correlation): no existence information about past sessions.
        var deletedTokenRead = getSession(rawToken, sessionId);
        var unknownRead = getSession("raw-token-never-issued", sessionId);
        assertThat(deletedTokenRead.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknownRead.getResponse().getStatus()).isEqualTo(401);
        assertThat(responseBody(deletedTokenRead)).isEqualTo(responseBody(unknownRead));
        assertThat(objectMapper.readTree(responseBody(deletedTokenRead))
                .get("code").asText()).isEqualTo("GRANT_INVALID");

        // The deleted token cannot create a session either, and again the
        // 401 matches a never-issued token byte for byte.
        var deletedTokenCreate = createSession(rawToken, IDENTITY_KEY);
        var unknownCreate = createSession("raw-token-never-issued-create", IDENTITY_KEY);
        assertThat(deletedTokenCreate.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknownCreate.getResponse().getStatus()).isEqualTo(401);
        assertThat(responseBody(deletedTokenCreate)).isEqualTo(responseBody(unknownCreate));
        assertThat(objectMapper.readTree(responseBody(deletedTokenCreate))
                .get("code").asText()).isEqualTo("GRANT_INVALID");

        // Nothing came back: both tables stay empty.
        assertThat(sessionRowCount()).isZero();
        assertThat(grantRowCount()).isZero();
    }

    @Test
    void foreignTokenDeleteIsTheUnified404AndLeavesTargetAndGrantIntact() throws Exception {
        fixedClock();
        var ownerToken = givenUnboundGrant("raw-token-delete-foreign-owner");
        var foreignToken = givenUnboundGrant("raw-token-delete-foreign");
        long sessionId = givenOwnedSession(ownerToken);

        var foreign = deleteSession(foreignToken, sessionId);
        var unbound = deleteSession(givenUnboundGrant("raw-token-delete-unbound"), sessionId);
        var nonexistent = deleteSession(ownerToken, sessionId + 999_000);

        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(unbound.getResponse().getStatus()).isEqualTo(404);
        assertThat(nonexistent.getResponse().getStatus()).isEqualTo(404);

        // Same requested path and pinned correlation: the foreign token and
        // the unbound grant receive byte-identical 404s.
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
        assertThat(responseBody(foreign)).doesNotContain(ownerToken);
        assertThat(responseBody(foreign)).doesNotContain(sha256Hex(ownerToken));

        // The rejected deletions left the target session AND its bound grant
        // (with idempotency metadata) fully intact.
        assertThat(sessionRowCount()).isEqualTo(1);
        assertThat(grantRowCount()).isEqualTo(3);
        var row = jdbcClient.sql("""
                        select state, target_role, version from interview_session where id = ?
                        """)
                .param(sessionId)
                .query((rs, rowNum) -> new Object[] {
                        rs.getString(1), rs.getString(2), rs.getLong(3) })
                .single();
        assertThat(row[0]).isEqualTo("DRAFT");
        assertThat(row[1]).isEqualTo(TARGET_ROLE);
        assertThat(row[2]).isEqualTo(0L);
        var metadata = jdbcClient.sql("""
                        select session_creation_idempotency_key_hash,
                               session_creation_request_fingerprint
                        from anonymous_access_grant where token_hash = ?
                        """)
                .param(sha256Hex(ownerToken))
                .query((rs, rowNum) -> new String[] { rs.getString(1), rs.getString(2) })
                .single();
        assertThat(metadata[0]).isNotNull();
        assertThat(metadata[1]).isNotNull();

        // The owner can still read the untouched session afterwards.
        assertThat(getSession(ownerToken, sessionId).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void repeatedDeleteWithDeletedTokenIsGrantInvalid401IdenticalToUnknownToken()
            throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-delete-repeat");
        long sessionId = givenOwnedSession(rawToken);
        assertThat(deleteSession(rawToken, sessionId).getResponse().getStatus())
                .isEqualTo(204);

        // Recorded replay decision: the grant is the authorisation and is
        // deleted atomically with the session, so a repeated DELETE with the
        // deleted token is an authentication failure whose response is
        // byte-identical to the response for a never-issued token on the
        // same path — it reveals nothing about past sessions.
        var repeated = deleteSession(rawToken, sessionId);
        var unknown = deleteSession("raw-token-never-issued-repeat", sessionId);
        var missing = deleteSession(null, sessionId);
        assertThat(repeated.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknown.getResponse().getStatus()).isEqualTo(401);
        assertThat(missing.getResponse().getStatus()).isEqualTo(401);
        assertThat(responseBody(repeated)).isEqualTo(responseBody(unknown));
        assertThat(responseBody(repeated)).isEqualTo(responseBody(missing));
        assertThat(objectMapper.readTree(responseBody(repeated)).get("code").asText())
                .isEqualTo("GRANT_INVALID");

        // The failed replay did not resurrect anything.
        assertThat(sessionRowCount()).isZero();
        assertThat(grantRowCount()).isZero();

        // A fresh second grant that never owned the (now deleted) session id
        // gets the same stable non-enumerating 404 as any other caller.
        var freshToken = givenUnboundGrant("raw-token-delete-fresh-second");
        var freshOnDeletedId = deleteSession(freshToken, sessionId);
        var freshOnNeverExistent = deleteSession(freshToken, sessionId + 999_000);
        assertThat(freshOnDeletedId.getResponse().getStatus()).isEqualTo(404);
        assertThat(freshOnNeverExistent.getResponse().getStatus()).isEqualTo(404);
        assertThat(objectMapper.readTree(responseBody(freshOnDeletedId))
                .get("code").asText()).isEqualTo("SESSION_NOT_FOUND");
    }

    @Test
    void expiredSessionDeleteReturnsTheUnified404AndKeepsBothRows() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-delete-expired");
        var foreignToken = givenUnboundGrant("raw-token-delete-expired-foreign");
        long sessionId = givenOwnedSession(rawToken);

        when(clock.instant()).thenReturn(SESSION_EXPIRY);
        var expired = deleteSession(rawToken, sessionId);
        assertThat(expired.getResponse().getStatus()).isEqualTo(404);

        // Same path and correlation: expiry is indistinguishable from a
        // foreign token's 404 (recorded #6 non-enumeration decision).
        when(clock.instant()).thenReturn(NOW);
        var foreign = deleteSession(foreignToken, sessionId);
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(responseBody(expired)).isEqualTo(responseBody(foreign));
        var problem = objectMapper.readTree(responseBody(expired));
        assertThat(problem.get("code").asText()).isEqualTo("SESSION_NOT_FOUND");
        assertThat(problem.get("status").asInt()).isEqualTo(404);

        // Logical expiry is not bypassed by deletion: both rows survive.
        assertThat(sessionRowCount()).isEqualTo(1);
        assertThat(grantRowCount()).isEqualTo(2);
        assertThat(jdbcClient.sql("select state from interview_session where id = ?")
                .param(sessionId).query(String.class).single()).isEqualTo("DRAFT");

        // The retained session stays usable (read works again at NOW) and
        // can then still be deleted by its owner. The foreign grant remains
        // throughout; only the owner's session and grant disappear.
        assertThat(getSession(rawToken, sessionId).getResponse().getStatus()).isEqualTo(200);
        var afterExpiry = deleteSession(rawToken, sessionId);
        assertThat(afterExpiry.getResponse().getStatus()).isEqualTo(204);
        assertThat(sessionRowCount()).isZero();
        assertThat(grantRowCount()).as("only the foreign grant remains").isEqualTo(1);
    }

    @Test
    void rollbackOnSyntheticCommitFailureLeavesSessionAndGrantIntact() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-delete-rollback");
        long sessionId = givenOwnedSession(rawToken);
        var grantId = grantIdFor(rawToken);
        assertThat(sessionRowCount()).isEqualTo(1);
        assertThat(grantRowCount()).isEqualTo(1);

        // Deterministic rollback proof: a beforeCommit synchronisation
        // throws inside the use case's own transaction AFTER both DELETE
        // statements have been flushed. Spring then rolls the whole
        // transaction back, proving the session and its bound grant (and
        // the idempotency metadata on it) survive together.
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
                deleteInterviewSession.deleteOwnedSession(rawToken, sessionId);
                return null;
            });
        }).isInstanceOf(RuntimeException.class);

        // Both rows survived the failed transaction.
        assertThat(sessionRowCount()).as("session row must survive the rollback")
                .isEqualTo(1);
        assertThat(grantRowCount()).as("bound grant row must survive the rollback")
                .isEqualTo(1);
        assertThat(jdbcClient.sql("select count(*) from anonymous_access_grant where id = ?")
                .param(grantId).query(Long.class).single()).isEqualTo(1);
        // And the session is still readable with its token.
        assertThat(getSession(rawToken, sessionId).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void noTokenOrCandidateTextRemainsInStorageOrLogsAfterDelete(CapturedOutput output)
            throws Exception {
        fixedClock();
        var rawToken = "raw-token-delete-privacy-é-Z9";
        var uniqueProfile = "unique-delete-profile-phrase-é-7Qf2";
        var uniqueJd = "unique-delete-jd-phrase-é-K4x";
        givenUnboundGrant(rawToken);
        var created = mockMvc.perform(MockMvcRequestBuilders.post(CREATE_PATH)
                        .header("Authorization", bearer(rawToken))
                        .header("Idempotency-Key", IDENTITY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(TARGET_ROLE, uniqueProfile, uniqueJd)))
                .andReturn();
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        long sessionId = objectMapper.readTree(created.getResponse().getContentAsString())
                .get("id").asLong();

        // Rejected foreign delete (404), successful owner delete (204), and
        // the replayed delete (401) all leak nothing in their bodies.
        givenUnboundGrant("raw-token-delete-privacy-foreign");
        var foreign = deleteSession("raw-token-delete-privacy-foreign", sessionId);
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        var ownerDelete = deleteSession(rawToken, sessionId);
        assertThat(ownerDelete.getResponse().getStatus()).isEqualTo(204);
        var replayed = deleteSession(rawToken, sessionId);
        assertThat(replayed.getResponse().getStatus()).isEqualTo(401);
        for (var result : List.of(foreign, ownerDelete, replayed)) {
            var bodyText = responseBody(result);
            assertThat(bodyText).doesNotContain(rawToken);
            assertThat(bodyText).doesNotContain(uniqueProfile);
            assertThat(bodyText).doesNotContain(uniqueJd);
            assertThat(bodyText).doesNotContain(sha256Hex(rawToken));
        }

        // After the committed deletion the session is gone and only the
        // never-owning foreign grant remains; neither can carry this test's
        // token material, hashes, or context text.
        assertThat(sessionRowCount()).as("no session row may remain").isZero();
        assertThat(grantRowCount()).as("only the foreign grant remains").isEqualTo(1);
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
    }

    @Test
    void openApiDocumentsDeleteWithBearerStableErrorsAndReplayOutcome() throws Exception {
        fixedClock();
        var rawToken = givenUnboundGrant("raw-token-openapi-delete");
        long sessionId = givenOwnedSession(rawToken);
        assertThat(deleteSession(rawToken, sessionId).getResponse().getStatus())
                .isEqualTo(204);

        var docs = mockMvc.perform(MockMvcRequestBuilders.get("/api-docs")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(docs).contains("\"/api/v1/interview-sessions/{sessionId}\"");
        var docTree = objectMapper.readTree(docs);
        var operation = docTree.at("/paths/~1api~1v1~1interview-sessions~1{sessionId}/delete");
        assertThat(operation.isMissingNode()).isFalse();
        var operationSlice = operation.toString();
        assertThat(operationSlice).contains("\"sessionId\"");
        assertThat(operationSlice).contains("bearerAuth");
        // DELETE requires no idempotency parameter.
        assertThat(operationSlice).doesNotContain("Idempotency-Key");
        // Success and the stable error statuses are documented.
        assertThat(operation.has("responses")).isTrue();
        var responses = operation.get("responses");
        assertThat(responses.has("204")).isTrue();
        assertThat(responses.has("401")).isTrue();
        assertThat(responses.has("404")).isTrue();
        // The recorded repeated-delete outcome is documented: a replayed
        // DELETE with the deleted token is the same 401 as any unknown
        // token, because the bound grant is deleted atomically.
        assertThat(operationSlice).contains("Repeated deletion");
        // No sensitive example values may leak into the document.
        assertThat(docs).doesNotContain(rawToken);
        assertThat(docs).doesNotContain(sha256Hex(rawToken));
        assertThat(docs).doesNotContain(TARGET_ROLE);
        assertThat(docs).doesNotContain(PROFILE_TEXT);
        assertThat(docs).doesNotContain(JOB_DESCRIPTION);
    }
}
