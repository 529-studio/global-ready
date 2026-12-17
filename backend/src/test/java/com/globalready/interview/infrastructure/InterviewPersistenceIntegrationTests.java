package com.globalready.interview.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.globalready.TestcontainersConfiguration;
import com.globalready.access.infrastructure.AnonymousAccessGrantEntity;
import com.globalready.access.infrastructure.AnonymousAccessGrantRepository;
import com.globalready.interview.domain.InterviewMode;
import com.globalready.interview.domain.InterviewSession;
import com.globalready.interview.domain.InterviewSessionState;
import com.globalready.interview.domain.Language;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class InterviewPersistenceIntegrationTests {

    private static final Instant CREATED_AT = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant EXPIRES_AT = CREATED_AT.plusSeconds(15 * 60);
    private static final Clock CLOCK = Clock.fixed(CREATED_AT, ZoneOffset.UTC);
    private static final AtomicLong TOKEN_SEQUENCE = new AtomicLong(1);

    @Autowired
    private AnonymousAccessGrantRepository grantRepository;

    @Autowired
    private InterviewSessionRepository sessionRepository;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private Flyway flyway;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanPersistedRows() {
        jdbcClient.sql("delete from anonymous_access_grant").update();
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }

    private static String nextTokenHash() {
        return "%064x".formatted(TOKEN_SEQUENCE.getAndIncrement());
    }

    private Long persistGrant(String tokenHash) {
        return tx().execute(status -> grantRepository
                .saveAndFlush(AnonymousAccessGrantEntity.create(tokenHash, CREATED_AT, EXPIRES_AT))
                .getId());
    }

    private static InterviewSession readySession() {
        var session = InterviewSession.create(CLOCK);
        session.editContext(CLOCK, "Backend Developer", "Short synthetic profile.", "Short synthetic JD.");
        session.prepare(CLOCK);
        return session;
    }

    private Long persistSession(Long grantId) {
        return tx().execute(status -> sessionRepository
                .saveAndFlush(InterviewSessionEntity.fromDomain(grantId, readySession()))
                .getId());
    }

    @Test
    void cleanMigrationAppliesOnceAndHibernateValidates() {
        var applied = flyway.info().applied();
        assertEquals(1, applied.length, "exactly one M2 migration should be applied");
        assertEquals("1", applied[0].getVersion().getVersion());

        var tables = jdbcClient.sql("""
                        select table_name from information_schema.tables
                        where table_schema = 'public' and table_name in
                        ('anonymous_access_grant', 'interview_session')
                        order by table_name
                        """)
                .query(String.class)
                .list();
        assertEquals(List.of("anonymous_access_grant", "interview_session"), tables);
    }

    @Test
    void grantSchemaHasOnlyTokenHashAndNoRawTokenColumn() {
        var columns = jdbcClient.sql("""
                        select column_name from information_schema.columns
                        where table_schema = 'public' and table_name = 'anonymous_access_grant'
                        order by column_name
                        """)
                .query(String.class)
                .list();
        assertEquals(List.of("created_at", "expires_at", "id", "token_hash"), columns);
    }

    @Test
    void sessionSchemaHasNoForbiddenPayloadColumns() {
        var forbidden = List.of(
                "raw_token", "token", "audio", "audio_bytes", "provider_payload",
                "report_id", "question_text", "candidate_final_text", "transcript");
        var columns = jdbcClient.sql("""
                        select column_name from information_schema.columns
                        where table_schema = 'public' and table_name = 'interview_session'
                        """)
                .query(String.class)
                .list();
        for (var column : columns) {
            assertTrue(!forbidden.contains(column), "forbidden column present: " + column);
        }
    }

    @Test
    void expiresAtIndexesExist() {
        var indexes = jdbcClient.sql("""
                        select indexname from pg_indexes
                        where schemaname = 'public'
                          and tablename in ('anonymous_access_grant', 'interview_session')
                          and indexdef ilike '%(expires_at)%'
                        """)
                .query(String.class)
                .list();
        assertTrue(indexes.size() >= 2, "both expires_at indexes must exist: " + indexes);
    }

    @Test
    void duplicateTokenHashIsRejected() {
        var tokenHash = nextTokenHash();
        persistGrant(tokenHash);

        assertThrows(DataIntegrityViolationException.class, () -> tx().execute(status -> grantRepository
                .saveAndFlush(AnonymousAccessGrantEntity.create(tokenHash, CREATED_AT, EXPIRES_AT))));
    }

    @Test
    void secondSessionForOneGrantIsRejected() {
        var grantId = persistGrant(nextTokenHash());
        persistSession(grantId);

        assertThrows(DataIntegrityViolationException.class, () -> persistSession(grantId));
    }

    @Test
    void optimisticVersionIncrementsAndStaleUpdateIsRejected() {
        var grantId = persistGrant(nextTokenHash());
        var sessionId = persistSession(grantId);

        var detached = tx().execute(status -> sessionRepository.findById(sessionId).orElseThrow());
        assertEquals(0L, detached.getVersion());

        var updatedVersion = tx().execute(status -> {
            var managed = sessionRepository.findById(sessionId).orElseThrow();
            managed.setAnsweredTurnCount(1);
            sessionRepository.saveAndFlush(managed);
            return managed.getVersion();
        });
        assertEquals(1L, updatedVersion);

        assertThrows(OptimisticLockingFailureException.class, () -> tx().execute(status -> {
            detached.setAnsweredTurnCount(2);
            return sessionRepository.saveAndFlush(detached);
        }));
    }

    @Test
    void sessionRoundTripsThroughEntityMapping() {
        var grantId = persistGrant(nextTokenHash());
        var original = readySession();
        var sessionId = tx().execute(status -> sessionRepository
                .saveAndFlush(InterviewSessionEntity.fromDomain(grantId, original))
                .getId());

        var rehydrated = tx().execute(status -> sessionRepository.findById(sessionId).orElseThrow().toDomain());

        assertEquals(sessionId, rehydrated.id());
        assertEquals(InterviewSessionState.READY, rehydrated.state());
        assertEquals(InterviewMode.PROJECT_DEEP_DIVE, rehydrated.mode());
        assertEquals(6, rehydrated.maxTurns());
        assertEquals(0, rehydrated.answeredTurnCount());
        assertEquals("Backend Developer", rehydrated.context().targetRole());
        assertEquals("Short synthetic profile.", rehydrated.context().profileText());
        assertEquals("Short synthetic JD.", rehydrated.context().jobDescriptionText());
        assertEquals(Language.EN, rehydrated.context().interviewLanguage());
        assertEquals(Language.VI, rehydrated.context().feedbackLanguage());
        assertEquals(CREATED_AT, rehydrated.context().frozenAt());
        assertNull(rehydrated.startedAt());
        assertNull(rehydrated.endedAt());
        assertEquals(CREATED_AT, rehydrated.createdAt());
        assertEquals(EXPIRES_AT.plusSeconds(24 * 60 * 60 - 15 * 60), rehydrated.expiresAt());
    }

    @Test
    void deletingGrantCascadesBoundSession() {
        var grantId = persistGrant(nextTokenHash());
        persistSession(grantId);

        tx().executeWithoutResult(status -> grantRepository.deleteById(grantId));

        assertEquals(0, sessionRepository.count());
        assertEquals(0, grantRepository.count());
    }

    @Test
    void deletingSessionLeavesGrant() {
        var grantId = persistGrant(nextTokenHash());
        var sessionId = persistSession(grantId);

        tx().executeWithoutResult(status -> sessionRepository.deleteById(sessionId));

        assertEquals(0, sessionRepository.count());
        assertEquals(1, grantRepository.count());
        assertTrue(grantRepository.findById(grantId).isPresent());
    }
}
