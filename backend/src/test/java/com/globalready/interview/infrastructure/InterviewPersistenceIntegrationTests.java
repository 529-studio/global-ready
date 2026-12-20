package com.globalready.interview.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.globalready.TestcontainersConfiguration;
import com.globalready.access.infrastructure.AnonymousAccessGrantEntity;
import com.globalready.access.infrastructure.AnonymousAccessGrantRepository;
import com.globalready.interview.domain.InterviewMode;
import com.globalready.interview.domain.InterviewSession;
import com.globalready.interview.domain.InterviewSessionState;
import com.globalready.interview.domain.InvalidSessionTransitionException;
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

    @Autowired
    private com.globalready.interview.application.DeleteInterviewSessionUseCase deleteInterviewSession;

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
        assertEquals(2, applied.length, "exactly two migrations should be applied");
        assertEquals("1", applied[0].getVersion().getVersion());
        assertEquals("2", applied[1].getVersion().getVersion());
    }

    @Test
    void onlyTheTwoApplicationTablesExist() {
        var tables = jdbcClient.sql("""
                        select table_name from information_schema.tables
                        where table_schema = 'public'
                          and table_name <> 'flyway_schema_history'
                        order by table_name
                        """)
                .query(String.class)
                .list();
        assertEquals(List.of("anonymous_access_grant", "interview_session"), tables);
    }

    @Test
    void grantSchemaHasExactAllowListedColumns() {
        var columns = jdbcClient.sql("""
                        select column_name from information_schema.columns
                        where table_schema = 'public' and table_name = 'anonymous_access_grant'
                        order by column_name
                        """)
                .query(String.class)
                .list();
        assertEquals(List.of("created_at", "expires_at", "id",
                "session_creation_idempotency_key_hash",
                "session_creation_request_fingerprint", "token_hash"), columns);
    }

    @Test
    void sessionSchemaHasExactAllowListedColumns() {
        var columns = jdbcClient.sql("""
                        select column_name from information_schema.columns
                        where table_schema = 'public' and table_name = 'interview_session'
                        order by column_name
                        """)
                .query(String.class)
                .list();
        var expected = List.of(
                "answered_turn_count", "context_frozen_at", "created_at", "ended_at",
                "expires_at", "feedback_language", "grant_id", "id",
                "interview_language", "job_description_text", "max_turns", "mode",
                "profile_text", "started_at", "state", "target_role", "version");
        assertEquals(expected, columns);
        assertFalse(columns.contains("token"), "raw token column must not exist");
    }

    @Test
    void namedExpiresAtIndexesExistPerTable() {
        var indexes = jdbcClient.sql("""
                        select tablename || ':' || indexname || ':' || lower(indexdef)
                        from pg_indexes
                        where schemaname = 'public'
                          and indexname in
                          ('idx_anonymous_access_grant_expires_at', 'idx_interview_session_expires_at')
                        order by indexname
                        """)
                .query(String.class)
                .list();
        assertEquals(2, indexes.size(), "both named expires_at indexes must exist: " + indexes);
        assertTrue(indexes.stream().anyMatch(index ->
                        index.startsWith("anonymous_access_grant:idx_anonymous_access_grant_expires_at:")
                                && index.contains("(expires_at)")),
                "grant expires_at index must be on (expires_at): " + indexes);
        assertTrue(indexes.stream().anyMatch(index ->
                        index.startsWith("interview_session:idx_interview_session_expires_at:")
                                && index.contains("(expires_at)")),
                "session expires_at index must be on (expires_at): " + indexes);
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

    /**
     * Issue #7 update path (PR #39 review finding): the domain-driven update
     * mapping {@code applyDomainUpdate} must produce an UPDATE on the managed
     * row (never an INSERT), advance the optimistic version exactly once,
     * and a stale writer applying a domain result onto a detached instance is
     * rejected with {@link OptimisticLockingFailureException}.
     */
    @Test
    void domainUpdatePathIssuesVersionedUpdateAndStaleDomainWriteIsRejected() {
        var grantId = persistGrant(nextTokenHash());
        var sessionId = tx().execute(status -> sessionRepository
                .saveAndFlush(InterviewSessionEntity.fromDomain(
                        grantId, InterviewSession.create(CLOCK)))
                .getId());

        // A detached snapshot taken before the write (the concurrent reader's
        // view, version 0).
        var detached = tx().execute(status -> sessionRepository.findById(sessionId).orElseThrow());
        assertEquals(0L, detached.getVersion());

        // First writer: load managed, run the domain transition, apply the
        // domain result to the MANAGED entity, flush.
        tx().execute(status -> {
            var managed = sessionRepository.findById(sessionId).orElseThrow();
            var domain = managed.toDomain();
            domain.editContext(CLOCK, "Patched Role", "Patched profile.", null);
            managed.applyDomainUpdate(domain);
            sessionRepository.saveAndFlush(managed);
            return null;
        });

        var afterFirstWrite = tx().execute(status -> sessionRepository.findById(sessionId).orElseThrow());
        assertEquals("Patched Role", afterFirstWrite.toDomain().context().targetRole());
        assertEquals(1L, afterFirstWrite.getVersion());
        assertEquals(1, jdbcClient.sql("select count(*) from interview_session where id = ?")
                .param(sessionId).query(Long.class).single(),
                "the update path must UPDATE the row, never INSERT a second one");

        // Second writer on the stale detached snapshot: applying a domain
        // result built from the stale view must be rejected by the version
        // backstop, not silently overwrite the newer row.
        var staleDomain = tx().execute(status -> detached.toDomain());
        staleDomain.editContext(CLOCK, "Stale Role", "Stale profile.", null);
        assertThrows(OptimisticLockingFailureException.class, () -> tx().execute(status -> {
            detached.applyDomainUpdate(staleDomain);
            return sessionRepository.saveAndFlush(detached);
        }));

        // The committed row still carries the first writer's values.
        tx().executeWithoutResult(status -> {
            var managed = sessionRepository.findById(sessionId).orElseThrow();
            assertEquals("Patched Role", managed.toDomain().context().targetRole());
            assertEquals(1L, managed.getVersion());
        });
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
    void draftSessionRoundTripsThroughEntityMapping() {
        var grantId = persistGrant(nextTokenHash());
        var original = InterviewSession.create(CLOCK);
        var sessionId = tx().execute(status -> sessionRepository
                .saveAndFlush(InterviewSessionEntity.fromDomain(grantId, original))
                .getId());

        var entity = tx().execute(status -> sessionRepository.findById(sessionId).orElseThrow());
        assertEquals(grantId, entity.getGrantId());
        assertEquals(0L, entity.getVersion());

        var rehydrated = entity.toDomain();
        assertEquals(sessionId, rehydrated.id());
        assertEquals(InterviewSessionState.DRAFT, rehydrated.state());
        assertEquals(InterviewMode.PROJECT_DEEP_DIVE, rehydrated.mode());
        assertEquals(6, rehydrated.maxTurns());
        assertEquals(0, rehydrated.answeredTurnCount());
        assertEquals("", rehydrated.context().targetRole());
        assertEquals("", rehydrated.context().profileText());
        assertNull(rehydrated.context().jobDescriptionText());
        assertEquals(Language.EN, rehydrated.context().interviewLanguage());
        assertEquals(Language.VI, rehydrated.context().feedbackLanguage());
        assertNull(rehydrated.context().frozenAt());
        assertNull(rehydrated.startedAt());
        assertNull(rehydrated.endedAt());
        assertEquals(CREATED_AT, rehydrated.createdAt());
        assertEquals(CREATED_AT.plusSeconds(24 * 60 * 60), rehydrated.expiresAt());
    }

    @Test
    void corruptedDraftContextIsRejectedWhenEntityIsReloaded() {
        var grantId = persistGrant(nextTokenHash());
        var sessionId = tx().execute(status -> sessionRepository
                .saveAndFlush(InterviewSessionEntity.fromDomain(
                        grantId, InterviewSession.create(CLOCK)))
                .getId());

        // Out-of-band corruption: partial context that is neither the
        // canonical empty draft shape nor a fully valid context.
        jdbcClient.sql("""
                        update interview_session
                        set target_role = '', profile_text = '', job_description_text = 'orphaned JD'
                        where id = ?
                        """)
                .param(sessionId)
                .update();

        var entity = tx().execute(status -> sessionRepository.findById(sessionId).orElseThrow());
        var exception = assertThrows(InvalidSessionTransitionException.class, entity::toDomain);
        assertEquals("targetRole must not be blank", exception.getMessage());
    }

    @Test
    void repositoriesFindGrantsAndSessionsByHashAndGrantId() {
        var tokenHash = nextTokenHash();
        var grantId = persistGrant(tokenHash);
        var sessionId = persistSession(grantId);

        assertTrue(grantRepository.findByTokenHash(tokenHash).isPresent());
        assertEquals(grantId, grantRepository.findByTokenHash(tokenHash).orElseThrow().getId());
        assertTrue(grantRepository.findByTokenHash(nextTokenHash()).isEmpty());
        assertTrue(grantRepository.existsByTokenHash(tokenHash));
        assertFalse(grantRepository.existsByTokenHash(nextTokenHash()));

        assertTrue(sessionRepository.findByGrantId(grantId).isPresent());
        assertEquals(sessionId, sessionRepository.findByGrantId(grantId).orElseThrow().getId());
        assertTrue(sessionRepository.existsByGrantId(grantId));
        var missingGrantId = grantId + 1_000_000L;
        assertTrue(sessionRepository.findByGrantId(missingGrantId).isEmpty());
        assertFalse(sessionRepository.existsByGrantId(missingGrantId));
    }

    @Test
    void answeredTurnCountCheckConstraintRejectsOutOfBounds() {
        var grantId = persistGrant(nextTokenHash());
        var sessionId = persistSession(grantId);

        var constraints = jdbcClient.sql("""
                        select conname from pg_constraint
                        where conrelid = 'interview_session'::regclass
                        """)
                .query(String.class)
                .list();
        assertTrue(constraints.contains("ck_interview_session_answered_turns"),
                "answered_turns check constraint must exist: " + constraints);

        assertThrows(DataIntegrityViolationException.class, () -> tx().executeWithoutResult(status -> {
            var entity = sessionRepository.findById(sessionId).orElseThrow();
            entity.setAnsweredTurnCount(-1);
            sessionRepository.saveAndFlush(entity);
        }));
        assertThrows(DataIntegrityViolationException.class, () -> tx().executeWithoutResult(status -> {
            var entity = sessionRepository.findById(sessionId).orElseThrow();
            entity.setAnsweredTurnCount(7);
            sessionRepository.saveAndFlush(entity);
        }));
        tx().executeWithoutResult(status -> {
            var entity = sessionRepository.findById(sessionId).orElseThrow();
            entity.setAnsweredTurnCount(6);
            sessionRepository.saveAndFlush(entity);
        });
        int persistedCount = tx().execute(status -> sessionRepository.findById(sessionId)
                .orElseThrow().getAnsweredTurnCount());
        assertEquals(6, persistedCount);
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

    /**
     * Issue #8 delete contract: the owned delete use case removes the
     * session row, the bound grant row, and the creation-idempotency
     * metadata stored on that grant in one transaction. Before the
     * implementation exists the use case does not resolve yet, so this test
     * fails to compile (RED) and, once wired, proves the atomic removal
     * against real PostgreSQL.
     */
    @Test
    void ownedDeleteUseCaseRemovesSessionGrantAndIdempotencyMetadataTogether() {
        var rawBearer = "raw-bearer-delete-persistence-test";
        var grantId = persistGrant(com.globalready.shared.security.Sha256Hasher.sha256Hex(rawBearer));
        // The session must be unexpired for discovery's assertAccessible
        // guard, so its lifetime starts now (the real injected UTC clock);
        // the test's fixed CLOCK only governs the persisted grant row.
        var now = java.time.Instant.now();
        var nowClock = java.time.Clock.fixed(now, java.time.ZoneOffset.UTC);
        var session = InterviewSession.create(nowClock);
        session.editContext(nowClock, "Delete Target Role", "Short synthetic profile.", null);
        var sessionId = tx().execute(status -> sessionRepository
                .saveAndFlush(InterviewSessionEntity.fromDomain(grantId, session))
                .getId());

        // Bind the creation-idempotency metadata on the grant as the create
        // use case would (V2 columns live on the grant row).
        tx().executeWithoutResult(status -> grantRepository.findById(grantId)
                .orElseThrow()
                .bindSessionCreation("a".repeat(64), "b".repeat(64)));
        assertEquals(1, sessionRepository.count());
        assertEquals(1, grantRepository.count());

        deleteInterviewSession.deleteOwnedSession(rawBearer, sessionId);

        assertEquals(0L, sessionRepository.count(), "session row must be gone");
        assertEquals(0L, grantRepository.count(), "bound grant row must be gone");
        assertTrue(sessionRepository.findById(sessionId).isEmpty());
        assertTrue(grantRepository.findById(grantId).isEmpty());
    }
}
