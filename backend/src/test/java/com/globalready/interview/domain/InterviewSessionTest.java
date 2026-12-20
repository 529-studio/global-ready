package com.globalready.interview.domain;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InterviewSessionTest {

    private static final Instant CREATED_AT = Instant.parse("2026-01-15T09:00:00Z");
    private static final Instant EXPIRES_AT = Instant.parse("2026-01-16T09:00:00Z");
    private static final Instant FREEZE_AT = Instant.parse("2026-01-15T10:00:00Z");
    private static final Instant ACTIVE_AT = Instant.parse("2026-01-15T11:00:00Z");
    private static final Instant ENDED_AT = Instant.parse("2026-01-15T12:00:00Z");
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

    private static CandidateContext frozenContext() {
        var context = CandidateContext.create(ROLE_TEXT, PROFILE_TEXT, null, Language.EN, Language.VI);
        return context.frozenValidatedAt(FREEZE_AT);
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
    void editContext_rejectedEditLeavesEveryStoredFieldUnchanged() {
        var draft = newDraftSession();
        draft.editContext(CREATED_CLOCK, ROLE_TEXT, PROFILE_TEXT, "Pasted description");

        assertThrows(InvalidCandidateContextException.class,
                () -> draft.editContext(CREATED_CLOCK, "New role", "New profile", "JD\u0085text"));

        assertEquals(ROLE_TEXT, draft.context().targetRole());
        assertEquals(PROFILE_TEXT, draft.context().profileText());
        assertEquals("Pasted description", draft.context().jobDescriptionText());
        assertEquals(Language.EN, draft.context().interviewLanguage());
        assertEquals(Language.VI, draft.context().feedbackLanguage());
        assertNull(draft.context().frozenAt());
        assertFalse(draft.context().isFrozen());
        assertEquals(InterviewSessionState.DRAFT, draft.state());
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

    @Test
    void prepare_readsTheClockExactlyOnceSoExpiryAndFreezeShareOneInstant() {
        var session = newDraftSession();
        session.editContext(CREATED_CLOCK, ROLE_TEXT, PROFILE_TEXT, null);
        // A second read would return expiresAt, so a double-reading
        // implementation would reject this prepare as expired.
        var steppingClock = new SteppingClock(EXPIRES_AT.minusSeconds(1), Duration.ofSeconds(1));

        session.prepare(steppingClock);

        assertEquals(1, steppingClock.readCount());
        assertEquals(EXPIRES_AT.minusSeconds(1), session.context().frozenAt());
    }

    @Test
    void editContext_readsTheClockExactlyOnceSoASecondReadWouldExpire() {
        var draft = newDraftSession();
        // A second read would return expiresAt, so a double-reading
        // implementation would reject this edit as expired.
        var steppingClock = new SteppingClock(CREATED_AT, Duration.ofHours(24));

        draft.editContext(steppingClock, ROLE_TEXT, PROFILE_TEXT, null);

        assertEquals(1, steppingClock.readCount());
        assertEquals(ROLE_TEXT, draft.context().targetRole());
        assertEquals(PROFILE_TEXT, draft.context().profileText());
    }

    @Test
    void prepare_rejectsAClockBeforeCreatedAtWithoutFreezing() {
        var draft = newDraftSession();
        draft.editContext(CREATED_CLOCK, ROLE_TEXT, PROFILE_TEXT, null);
        var skewedClock = Clock.fixed(CREATED_AT.minusSeconds(1), ZoneOffset.UTC);

        var exception = assertThrows(InvalidSessionTransitionException.class,
                () -> draft.prepare(skewedClock));

        assertEquals("now must not be before createdAt", exception.getMessage());
        assertEquals(InterviewSessionState.DRAFT, draft.state());
        assertFalse(draft.context().isFrozen());
        assertNull(draft.context().frozenAt());
    }

    @Test
    void editContext_rejectsAClockBeforeCreatedAtWithoutChangingContext() {
        var draft = newDraftSession();
        var skewedClock = Clock.fixed(CREATED_AT.minusSeconds(1), ZoneOffset.UTC);

        var exception = assertThrows(InvalidSessionTransitionException.class,
                () -> draft.editContext(skewedClock, ROLE_TEXT, PROFILE_TEXT, null));

        assertEquals("now must not be before createdAt", exception.getMessage());
        assertEquals(InterviewSessionState.DRAFT, draft.state());
        assertEquals("", draft.context().targetRole());
        assertEquals("", draft.context().profileText());
        assertNull(draft.context().jobDescriptionText());
    }

    @Test
    void assertAccessible_allowsReadsBeforeExpiryAndKeepsState() {
        var session = readySession();

        session.assertAccessible(Clock.fixed(EXPIRES_AT.minusNanos(1), ZoneOffset.UTC));

        assertEquals(InterviewSessionState.READY, session.state());
        assertEquals(ROLE_TEXT, session.context().targetRole());
    }

    @Test
    void assertAccessible_throwsAtAndAfterExpiryWithoutStateChange() {
        var session = readySession();

        assertThrows(ExpiredSessionAccessException.class,
                () -> session.assertAccessible(Clock.fixed(EXPIRES_AT, ZoneOffset.UTC)));
        assertThrows(ExpiredSessionAccessException.class,
                () -> session.assertAccessible(Clock.fixed(EXPIRES_AT.plusSeconds(1), ZoneOffset.UTC)));

        assertEquals(InterviewSessionState.READY, session.state());
        assertTrue(session.context().isFrozen());
    }

    private static InterviewSession rehydrateValid(
            InterviewSessionState state,
            int answeredTurnCount,
            CandidateContext context,
            Instant startedAt,
            Instant endedAt) {
        return InterviewSession.rehydrate(
                1L, state, answeredTurnCount, context, startedAt, endedAt, CREATED_AT, EXPIRES_AT);
    }

    @Test
    void rehydrate_acceptsAValidSessionInEachReachableState() {
        var draft = rehydrateValid(
                InterviewSessionState.DRAFT, 0, CandidateContext.emptyDraft(), null, null);
        assertEquals(InterviewSessionState.DRAFT, draft.state());
        assertFalse(draft.context().isFrozen());
        assertNull(draft.startedAt());

        var ready = rehydrateValid(
                InterviewSessionState.READY, 0, frozenContext(), null, null);
        assertEquals(InterviewSessionState.READY, ready.state());
        assertTrue(ready.context().isFrozen());
        assertEquals(FREEZE_AT, ready.context().frozenAt());
        assertNull(ready.startedAt());

        var active = rehydrateValid(
                InterviewSessionState.ACTIVE, 2, frozenContext(), ACTIVE_AT, null);
        assertEquals(InterviewSessionState.ACTIVE, active.state());
        assertEquals(2, active.answeredTurnCount());
        assertEquals(ACTIVE_AT, active.startedAt());
        assertNull(active.endedAt());

        var ended = rehydrateValid(
                InterviewSessionState.ENDED, 6, frozenContext(), ACTIVE_AT, ENDED_AT);
        assertEquals(InterviewSessionState.ENDED, ended.state());
        assertEquals(ENDED_AT, ended.endedAt());

        var abandoned = rehydrateValid(
                InterviewSessionState.ABANDONED, 1, frozenContext(), ACTIVE_AT, ENDED_AT);
        assertEquals(InterviewSessionState.ABANDONED, abandoned.state());
        assertEquals(ENDED_AT, abandoned.endedAt());
    }

    @Test
    void rehydrate_rejectsNullId() {
        assertThrows(IllegalArgumentException.class,
                () -> InterviewSession.rehydrate(
                        null, InterviewSessionState.DRAFT, 0,
                        CandidateContext.emptyDraft(), null, null, CREATED_AT, EXPIRES_AT));
    }

    @Test
    void rehydrate_rejectsExpiresAtThatDriftsFromCreatedAtPlus24h() {
        var drifted = EXPIRES_AT.plusSeconds(1);
        var exception = assertThrows(IllegalArgumentException.class,
                () -> InterviewSession.rehydrate(
                        1L, InterviewSessionState.DRAFT, 0,
                        CandidateContext.emptyDraft(), null, null, CREATED_AT, drifted));
        assertEquals("expiresAt must equal createdAt plus 24 hours", exception.getMessage());
    }

    @Test
    void rehydrate_rejectsAnsweredTurnCountOutsideZeroToMaxTurns() {
        var negative = assertThrows(IllegalArgumentException.class,
                () -> rehydrateValid(InterviewSessionState.DRAFT, -1,
                        CandidateContext.emptyDraft(), null, null));
        assertEquals("answeredTurnCount must be between 0 and 6", negative.getMessage());

        var overMax = assertThrows(IllegalArgumentException.class,
                () -> rehydrateValid(InterviewSessionState.ENDED, 7,
                        frozenContext(), ACTIVE_AT, ENDED_AT));
        assertEquals("answeredTurnCount must be between 0 and 6", overMax.getMessage());
    }

    @Test
    void rehydrate_rejectsFrozenContextInDraftState() {
        var exception = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.DRAFT, 0, frozenContext(), null, null));
        assertEquals("context must not be frozen in state DRAFT", exception.getMessage());
    }

    @Test
    void rehydrate_acceptsDraftContextWithValidatedEditedText() {
        var edited = CandidateContext.create(
                ROLE_TEXT, PROFILE_TEXT, "Pasted description", Language.EN, Language.VI);

        var draft = rehydrateValid(InterviewSessionState.DRAFT, 0, edited, null, null);

        assertEquals(InterviewSessionState.DRAFT, draft.state());
        assertEquals(ROLE_TEXT, draft.context().targetRole());
        assertEquals(PROFILE_TEXT, draft.context().profileText());
        assertEquals("Pasted description", draft.context().jobDescriptionText());
        assertFalse(draft.context().isFrozen());
    }

    @Test
    void rehydrate_rejectsHalfPopulatedDraftContext() {
        var missingProfile = new CandidateContext(
                ROLE_TEXT, "", null, Language.EN, Language.VI, null);
        var missingRole = new CandidateContext(
                "", PROFILE_TEXT, null, Language.EN, Language.VI, null);

        var profileException = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.DRAFT, 0, missingProfile, null, null));
        assertEquals("profileText must not be blank", profileException.getMessage());

        var roleException = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.DRAFT, 0, missingRole, null, null));
        assertEquals("targetRole must not be blank", roleException.getMessage());
    }

    @Test
    void rehydrate_rejectsDraftContextWithControlCharacters() {
        var corruptedProfile = new CandidateContext(
                ROLE_TEXT, "Profile\u0007text", null, Language.EN, Language.VI, null);

        var exception = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.DRAFT, 0, corruptedProfile, null, null));

        assertEquals("profileText must not contain control characters", exception.getMessage());
    }

    @Test
    void rehydrate_rejectsDraftContextWithWrongLanguageSlots() {
        var wrongInterviewLanguage = new CandidateContext(
                ROLE_TEXT, PROFILE_TEXT, null, Language.VI, Language.VI, null);
        var wrongFeedbackLanguage = new CandidateContext(
                ROLE_TEXT, PROFILE_TEXT, null, Language.EN, Language.EN, null);

        var interviewException = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.DRAFT, 0, wrongInterviewLanguage, null, null));
        assertEquals("interviewLanguage must be EN", interviewException.getMessage());

        var feedbackException = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.DRAFT, 0, wrongFeedbackLanguage, null, null));
        assertEquals("feedbackLanguage must be VI", feedbackException.getMessage());
    }

    @Test
    void rehydrate_rejectsDraftContextWhoseRawStoredLengthExceedsLimits() {
        var paddedRole = "  " + "R".repeat(CandidateContext.MAX_TARGET_ROLE_LENGTH);
        var paddedProfile = "  " + "P".repeat(CandidateContext.MAX_PROFILE_TEXT_LENGTH);
        var paddedRoleContext = new CandidateContext(
                paddedRole, PROFILE_TEXT, null, Language.EN, Language.VI, null);
        var paddedProfileContext = new CandidateContext(
                ROLE_TEXT, paddedProfile, null, Language.EN, Language.VI, null);

        var roleException = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.DRAFT, 0, paddedRoleContext, null, null));
        assertEquals("targetRole exceeds maximum length of 200", roleException.getMessage());

        var profileException = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.DRAFT, 0, paddedProfileContext, null, null));
        assertEquals("profileText exceeds maximum length of 20000", profileException.getMessage());
    }

    @Test
    void rehydrate_rejectsUnfrozenContextFromReadyOnwards() {
        var unfrozen = CandidateContext.create(ROLE_TEXT, PROFILE_TEXT, null, Language.EN, Language.VI);
        var exception = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.READY, 0, unfrozen, null, null));
        assertEquals("context must be frozen from state READY onwards", exception.getMessage());
    }

    @Test
    void rehydrate_rejectsInvalidFrozenContextFromReadyOnwards() {
        var blankFrozen = new CandidateContext(
                "", "", null, Language.EN, Language.VI, FREEZE_AT);
        var exception = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.READY, 0, blankFrozen, null, null));
        assertEquals("targetRole must not be blank", exception.getMessage());
    }

    @Test
    void rehydrate_rejectsFrozenAtInconsistencies() {
        var frozenTooEarly = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(InterviewSessionState.READY, 0,
                        new CandidateContext(
                                ROLE_TEXT, PROFILE_TEXT, null, Language.EN, Language.VI,
                                CREATED_AT.minusNanos(1)),
                        null, null));
        assertEquals("frozenAt must not be before createdAt", frozenTooEarly.getMessage());

        var draftStamped = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(InterviewSessionState.DRAFT, 0,
                        new CandidateContext(
                                "", "", null, Language.EN, Language.VI, FREEZE_AT),
                        null, null));
        assertEquals("context must not be frozen in state DRAFT", draftStamped.getMessage());
    }

    @Test
    void rehydrate_rejectsStartedAtInconsistencies() {
        var activeWithoutStart = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.ACTIVE, 1, frozenContext(), null, null));
        assertEquals("startedAt must not be null from state ACTIVE onwards",
                activeWithoutStart.getMessage());

        var draftWithStart = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.DRAFT, 0, CandidateContext.emptyDraft(),
                        ACTIVE_AT, null));
        assertEquals("startedAt must be null before the session is ACTIVE",
                draftWithStart.getMessage());

        var readyWithEnd = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.READY, 0, frozenContext(), null, ENDED_AT));
        assertEquals("endedAt must be null before the session is ENDED or ABANDONED",
                readyWithEnd.getMessage());
    }

    @Test
    void rehydrate_rejectsEndedAtInconsistencies() {
        var endedWithoutEnd = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.ENDED, 3, frozenContext(), ACTIVE_AT, null));
        assertEquals("endedAt must not be null in state ENDED", endedWithoutEnd.getMessage());

        var abandonedWithoutEnd = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.ABANDONED, 3, frozenContext(), ACTIVE_AT, null));
        assertEquals("endedAt must not be null in state ABANDONED",
                abandonedWithoutEnd.getMessage());

        var startAfterEnd = assertThrows(InvalidSessionTransitionException.class,
                () -> rehydrateValid(
                        InterviewSessionState.ENDED, 3, frozenContext(),
                        ENDED_AT.plusSeconds(1), ENDED_AT));
        assertEquals("startedAt must not be after endedAt", startAfterEnd.getMessage());
    }

    @Test
    void unsupportedStateMessage_namesTheUnsupportedState() {
        var exception = InterviewSession.unsupportedState(InterviewSessionState.ACTIVE);

        assertEquals("unsupported session state ACTIVE", exception.getMessage());
    }

    /**
     * Clock whose every read advances by a fixed step, so a second read
     * returns a different instant. A single-read implementation observes only
     * the first instant; a double-read implementation observes both.
     */
    private static final class SteppingClock extends Clock {

        private final Instant firstInstant;
        private final Duration step;
        private int readCount;

        private SteppingClock(Instant firstInstant, Duration step) {
            this.firstInstant = firstInstant;
            this.step = step;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            var instant = firstInstant.plus(step.multipliedBy(readCount));
            readCount++;
            return instant;
        }

        private int readCount() {
            return readCount;
        }
    }
}
