package com.globalready.interview.domain;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InterviewSessionTest {

    private static final Instant CREATED_AT = Instant.parse("2026-01-15T09:00:00Z");
    private static final Instant EXPIRES_AT = Instant.parse("2026-01-16T09:00:00Z");
    private static final Instant FREEZE_AT = Instant.parse("2026-01-15T10:00:00Z");
    private static final Clock CREATED_CLOCK = Clock.fixed(CREATED_AT, ZoneOffset.UTC);
    private static final Clock FREEZE_CLOCK = Clock.fixed(FREEZE_AT, ZoneOffset.UTC);
    private static final String ROLE_TEXT = "Java Backend Engineer";
    private static final String PROFILE_TEXT = "Project deep-dive practice profile";

    private static InterviewSession newDraftSession() {
        return InterviewSession.create(CREATED_CLOCK);
    }

    private static InterviewSession readySession() {
        var session = newDraftSession();
        session.editContext(CREATED_CLOCK, ROLE_TEXT, PROFILE_TEXT, null);
        session.prepare(FREEZE_CLOCK);
        return session;
    }

    @Test
    void create_returnsDraftSessionWithCanonicalFixedBoundaries() {
        var session = newDraftSession();

        assertEquals(InterviewSessionState.DRAFT, session.state());
        assertEquals(InterviewMode.PROJECT_DEEP_DIVE, session.mode());
        assertEquals(6, session.maxTurns());
        assertEquals(0, session.answeredTurnCount());
        assertEquals(CREATED_AT, session.createdAt());
        assertEquals(EXPIRES_AT, session.expiresAt());
        assertFalse(session.context().isFrozen());
        assertTrue(session.context().targetRole().isBlank());
        assertTrue(session.context().profileText().isBlank());
    }

    @Test
    void create_usesSuppliedClockSoDomainNeverReadsWallTime() {
        var customInstant = Instant.parse("2030-06-01T12:00:00Z");

        var session = InterviewSession.create(Clock.fixed(customInstant, ZoneOffset.UTC));

        assertEquals(customInstant, session.createdAt());
        assertEquals(customInstant.plus(Duration.ofHours(24)), session.expiresAt());
    }

    @Test
    void prepare_fromDraftWithValidContextTransitionsToReadyAndFreezesContext() {
        var session = newDraftSession();
        session.editContext(CREATED_CLOCK, ROLE_TEXT, PROFILE_TEXT, null);

        session.prepare(FREEZE_CLOCK);

        assertEquals(InterviewSessionState.READY, session.state());
        assertEquals(FREEZE_AT, session.context().frozenAt());
        assertTrue(session.context().isFrozen());
        assertEquals(ROLE_TEXT, session.context().targetRole());
        assertEquals(PROFILE_TEXT, session.context().profileText());
    }

    @Test
    void prepare_afterReadyIsRejectedWithoutStateOrContextChange() {
        var readySession = readySession();

        var exception = assertThrows(InvalidSessionTransitionException.class,
                () -> readySession.prepare(FREEZE_CLOCK));
        assertEquals("prepare requires state DRAFT", exception.getMessage());
        assertEquals(InterviewSessionState.READY, readySession.state());
        assertEquals(FREEZE_AT, readySession.context().frozenAt());
        assertEquals(ROLE_TEXT, readySession.context().targetRole());
    }

    @Test
    void prepare_onExpiredDraftIsRejectedAndStateStaysDraft() {
        var draft = newDraftSession();
        draft.editContext(CREATED_CLOCK, ROLE_TEXT, PROFILE_TEXT, null);
        var afterExpiry = Clock.fixed(EXPIRES_AT, ZoneOffset.UTC);

        assertThrows(ExpiredSessionAccessException.class, () -> draft.prepare(afterExpiry));

        assertEquals(InterviewSessionState.DRAFT, draft.state());
        assertFalse(draft.context().isFrozen());
    }

    @Test
    void prepare_rejectsBlankContextWithoutLeavingDraft() {
        var draft = newDraftSession();

        var exception = assertThrows(InvalidCandidateContextException.class,
                () -> draft.prepare(FREEZE_CLOCK));
        assertEquals("targetRole must not be blank", exception.getMessage());

        assertEquals(InterviewSessionState.DRAFT, draft.state());
        assertFalse(draft.context().isFrozen());
    }

    @Test
    void editContext_afterReadyIsRejectedWithoutStateChange() {
        var readySession = readySession();

        var exception = assertThrows(InvalidSessionTransitionException.class,
                () -> readySession.editContext(CREATED_CLOCK, "New role", "New profile", null));
        assertEquals("context is editable only in state DRAFT", exception.getMessage());

        assertEquals(InterviewSessionState.READY, readySession.state());
        assertEquals(ROLE_TEXT, readySession.context().targetRole());
        assertTrue(readySession.context().isFrozen());
    }

    @Test
    void editContext_onExpiredDraftIsRejected() {
        var draft = newDraftSession();
        var afterExpiry = Clock.fixed(EXPIRES_AT, ZoneOffset.UTC);

        assertThrows(ExpiredSessionAccessException.class,
                () -> draft.editContext(afterExpiry, "New role", "New profile", null));

        assertEquals(InterviewSessionState.DRAFT, draft.state());
    }

    @Test
    void editContext_replacesCompleteContextWhileDraft() {
        var draft = newDraftSession();
        draft.editContext(CREATED_CLOCK, ROLE_TEXT, PROFILE_TEXT, "Pasted description");

        draft.editContext(CREATED_CLOCK, "Data Engineer", "Updated profile", null);

        assertEquals("Data Engineer", draft.context().targetRole());
        assertEquals("Updated profile", draft.context().profileText());
        assertEquals(null, draft.context().jobDescriptionText());
    }

    @Test
    void isExpired_boundaryIsInclusiveAtExpiresAt() {
        var session = newDraftSession();

        assertFalse(session.isExpired(Clock.fixed(EXPIRES_AT.minusNanos(1), ZoneOffset.UTC)));
        assertTrue(session.isExpired(Clock.fixed(EXPIRES_AT, ZoneOffset.UTC)));
        assertTrue(session.isExpired(Clock.fixed(EXPIRES_AT.plusSeconds(1), ZoneOffset.UTC)));
    }

    @Test
    void expiredSessions_keepStoredStateAndNeverPersistExpired() {
        var session = newDraftSession();

        var afterExpiry = Clock.fixed(EXPIRES_AT.plusSeconds(1), ZoneOffset.UTC);
        assertTrue(session.isExpired(afterExpiry));
        assertEquals(InterviewSessionState.DRAFT, session.state());
    }

    @Test
    void sessionStates_areTheCanonicalEnumWithoutAFailedState() {
        assertEquals(
                Set.of(
                        InterviewSessionState.DRAFT,
                        InterviewSessionState.READY,
                        InterviewSessionState.ACTIVE,
                        InterviewSessionState.ENDED,
                        InterviewSessionState.ABANDONED),
                Set.of(InterviewSessionState.values()));
    }
}
