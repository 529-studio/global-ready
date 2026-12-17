package com.globalready.access.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.globalready.TestcontainersConfiguration;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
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

import static org.mockito.Mockito.when;

/**
 * API/persistence slice for anonymous access grant issuance (Issue #4):
 * proves the exact 201 contract, the 15-minute unbound expiry, distinct
 * issuance, hash-only persistence, safe OpenAPI documentation and token-free
 * observable output. Only the Clock is a deterministic test double; the token
 * generator, hashing, persistence and the endpoint are production code.
 */
@ExtendWith(OutputCaptureExtension.class)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class AccessGrantIssuanceIntegrationTests {

    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");
    private static final Duration UNBOUND_LIFETIME = Duration.ofMinutes(15);
    private static final Pattern TOKEN_LIKE = Pattern.compile("[A-Za-z0-9_-]{43}");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @MockitoBean
    private Clock clock;

    @AfterEach
    void cleanPersistedGrants() {
        jdbcClient.sql("delete from anonymous_access_grant").update();
    }

    private void fixedClock() {
        when(clock.instant()).thenReturn(NOW);
    }

    private String sha256Hex(String rawToken) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().withLowerCase()
                    .formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private String issuedAccessToken() throws Exception {
        var result = mockMvc.perform(post("/api/v1/access-grants"))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        return readAccessToken(result);
    }

    private String readAccessToken(MvcResult result) throws Exception {
        var body = result.getResponse().getContentAsString();
        return accessTokenField(body, "accessToken");
    }

    /**
     * Minimal JSON field extraction without adding a JSON dependency to the
     * test classpath: matches "field" : "value" string pairs.
     */
    private static String accessTokenField(String json, String field) {
        var matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        assertTrue(matcher.find(), () -> field + " must be present in: " + json);
        return matcher.group(1);
    }

    @Test
    void issuesBearerTokenWithUnboundExpiryExactlyFifteenMinutesAfterIssuance() throws Exception {
        fixedClock();

        var issued = issuedAccessToken();

        assertNotNull(issued);
        assertTrue(issued.length() >= 40, "the token must be high entropy");

        var expiry = jdbcClient.sql("select expires_at from anonymous_access_grant")
                .query((rs, rowNum) -> rs.getTimestamp(1).toInstant())
                .single();
        assertEquals(NOW.plus(UNBOUND_LIFETIME), expiry,
                "unboundExpiresAt must equal issuedAt + PT15M exactly");
    }

    @Test
    void responseCarriesExactlyAccessTokenAndUnboundExpiresAt() throws Exception {
        fixedClock();

        var issued = issuedAccessToken();
        var tokenHash = sha256Hex(issued);

        var issuedAt = jdbcClient.sql("select created_at from anonymous_access_grant")
                .query((rs, rowNum) -> rs.getTimestamp(1).toInstant())
                .single();
        var storedHash = jdbcClient.sql("select token_hash from anonymous_access_grant")
                .query(String.class)
                .single();

        var response = mockMvc.perform(post("/api/v1/access-grants"))
                .andExpect(status().isCreated())
                .andReturn();
        var body = response.getResponse().getContentAsString();

        var fieldNames = new HashSet<String>();
        var fieldMatcher = Pattern.compile("\"([A-Za-z]+)\"\\s*:").matcher(body);
        while (fieldMatcher.find()) {
            fieldNames.add(fieldMatcher.group(1));
        }
        assertEquals(Set.of("accessToken", "unboundExpiresAt"), fieldNames,
                "the response must expose only the contract fields");

        var returnedExpiry = Instant.parse(accessTokenField(body, "unboundExpiresAt"));
        assertEquals(issuedAt.plus(UNBOUND_LIFETIME), returnedExpiry,
                "the response expiry must match the persisted unbound expiry");
        assertFalse(body.contains(storedHash), "the token hash must never be exposed");
        assertFalse(body.contains(tokenHash), "the derived token hash must never be exposed");
    }

    @Test
    void repeatedIssuanceProducesDistinctTokensAndDistinctStoredHashes() throws Exception {
        fixedClock();

        var firstToken = issuedAccessToken();
        var secondToken = issuedAccessToken();

        assertNotEquals(firstToken, secondToken, "each issuance must yield an independent token");

        var hashes = jdbcClient.sql("select token_hash from anonymous_access_grant order by id")
                .query(String.class)
                .list();
        assertEquals(2, hashes.size());
        assertNotEquals(hashes.get(0), hashes.get(1), "stored hashes must differ");
        assertTrue(hashes.get(0).matches("[0-9a-f]{64}"), "hashes must be 64 lowercase hex characters");
        assertTrue(hashes.get(1).matches("[0-9a-f]{64}"), "hashes must be 64 lowercase hex characters");
    }

    @Test
    void persistedGrantRowStoresOnlyTheHashAndNeverTheRawToken() throws Exception {
        fixedClock();

        var issued = issuedAccessToken();
        var expectedHash = sha256Hex(issued);

        var row = jdbcClient.sql("select token_hash, created_at, expires_at from anonymous_access_grant")
                .query((rs, rowNum) -> new String[] {
                        rs.getString(1),
                        rs.getTimestamp(2).toInstant().toString(),
                        rs.getTimestamp(3).toInstant().toString() })
                .single();

        assertEquals(expectedHash, row[0], "only the SHA-256 hex hash may be persisted");
        assertEquals(NOW.toString(), row[1], "issuedAt must be the injected clock instant");
        assertEquals(NOW.plus(UNBOUND_LIFETIME).toString(), row[2]);

        jdbcClient.sql("select * from anonymous_access_grant")
                .query((rs, rowNum) -> {
                    var metaData = rs.getMetaData();
                    for (int column = 1; column <= metaData.getColumnCount(); column++) {
                        var name = metaData.getColumnName(column);
                        if (name.startsWith("session_creation_")) {
                            // Idempotency metadata is set only when a session
                            // is created, not at issuance.
                            continue;
                        }
                        var value = rs.getString(column);
                        assertNotNull(value,
                                "column " + name + " must be populated");
                        assertNotEquals(issued, value,
                                "column " + name + " must not hold the raw token");
                        assertFalse(value.contains(issued),
                                "column " + name + " must not embed the raw token");
                    }
                    return null;
                })
                .list();
    }

    @Test
    void openApiDocumentsPostAccessGrantsWithoutAnyTokenExample(CapturedOutput output) throws Exception {
        fixedClock();

        var issued = issuedAccessToken();

        var docsResult = mockMvc.perform(get("/api-docs").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andReturn();
        var docs = docsResult.getResponse().getContentAsString();

        assertTrue(docs.contains("\"paths\""), "the OpenAPI document must describe paths");
        assertTrue(docs.contains("\"/api/v1/access-grants\""),
                "the OpenAPI document must contain /api/v1/access-grants");

        var operationSlice = docs.substring(docs.indexOf("\"/api/v1/access-grants\""));
        // Bound the slice at the next documented path so assertions describe
        // THIS operation only (Issue #7 added later operations to the
        // document after this one; the previous end-of-document slice would
        // otherwise read their requestBody).
        var marker = docs.indexOf("\"/api/v1/access-grants\"");
        var nextPathIndex = docs.indexOf("\"/api/v1/", marker + 1);
        operationSlice = nextPathIndex < 0
                ? operationSlice
                : operationSlice.substring(0, nextPathIndex - marker);
        assertTrue(operationSlice.contains("\"post\""), "POST must be documented for /api/v1/access-grants");
        assertFalse(operationSlice.contains("\"requestBody\""), "issuance takes no request body");
        assertTrue(operationSlice.contains("\"201\""), "the 201 response must be documented");
        assertTrue(operationSlice.contains("\"application/json\""),
                "the 201 response must document a JSON body");
        assertTrue(operationSlice.contains("\"$ref\"") || operationSlice.contains("\"schema\""),
                "the 201 response schema must be documented");

        assertTrue(docs.contains("\"accessToken\""), "the schema must declare accessToken");
        assertTrue(docs.contains("\"unboundExpiresAt\""), "the schema must declare unboundExpiresAt");
        assertFalse(docs.contains(issued), "the OpenAPI document must not embed the issued token");
        assertFalse(TOKEN_LIKE.matcher(docs).find(),
                "the OpenAPI document must not contain a token-like example string");
        assertFalse(output.toString().contains(issued), "no output may carry the token");
    }

    @Test
    void successfulIssuanceNeverWritesTheTokenToCapturedOutput(CapturedOutput output) throws Exception {
        fixedClock();

        var issued = issuedAccessToken();

        assertFalse(output.toString().contains(issued),
                "logs and captured output must never contain the raw bearer token");
    }
}
