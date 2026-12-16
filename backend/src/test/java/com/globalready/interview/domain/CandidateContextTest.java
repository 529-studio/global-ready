package com.globalready.interview.domain;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CandidateContextTest {

    private static final Instant FROZEN_AT = Instant.parse("2026-01-15T09:30:00Z");
    private static final String ROLE_TEXT = "Java Backend Engineer";
    private static final String PROFILE_TEXT = "Project deep-dive practice profile";

    private static CandidateContext validContext() {
        return CandidateContext.create(ROLE_TEXT, PROFILE_TEXT, null, Language.EN, Language.VI);
    }

    @Test
    void create_normalisesTextAndStaysEditableUntilFrozen() {
        var context = CandidateContext.create(
                "  Java Backend Engineer  ", PROFILE_TEXT, "   ", Language.EN, Language.VI);

        assertEquals(ROLE_TEXT, context.targetRole());
        assertEquals(PROFILE_TEXT, context.profileText());
        assertNull(context.jobDescriptionText());
        assertEquals(Language.EN, context.interviewLanguage());
        assertEquals(Language.VI, context.feedbackLanguage());
        assertNull(context.frozenAt());
        assertFalse(context.isFrozen());
    }

    @Test
    void create_allowsTabNewlineAndCarriageReturnInTextFields() {
        var context = CandidateContext.create(
                ROLE_TEXT, "Line one\nLine two\tindented\rsame line", "JD\nline", Language.EN, Language.VI);

        assertEquals("Line one\nLine two\tindented\rsame line", context.profileText());
        assertEquals("JD\nline", context.jobDescriptionText());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void create_rejectsBlankTargetRole(String targetRole) {
        var exception = assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(targetRole, PROFILE_TEXT, null, Language.EN, Language.VI));

        assertEquals("targetRole must not be blank", exception.getMessage());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void create_rejectsBlankProfileText(String profileText) {
        var exception = assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(ROLE_TEXT, profileText, null, Language.EN, Language.VI));

        assertEquals("profileText must not be blank", exception.getMessage());
    }

    @Test
    void create_rejectsControlCharactersInEachField() {
        assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create("Java\u0001Backend", PROFILE_TEXT, null, Language.EN, Language.VI));
        assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(ROLE_TEXT, "Profile\u0007text", null, Language.EN, Language.VI));
        assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(ROLE_TEXT, PROFILE_TEXT, "JD\u001Btext", Language.EN, Language.VI));
    }

    @Test
    void create_rejectsLanguagesOutsideCanonicalSlots() {
        var interviewNotEnglish = assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(ROLE_TEXT, PROFILE_TEXT, null, Language.VI, Language.VI));
        assertEquals("interviewLanguage must be EN", interviewNotEnglish.getMessage());

        var feedbackNotVietnamese = assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(ROLE_TEXT, PROFILE_TEXT, null, Language.EN, Language.EN));
        assertEquals("feedbackLanguage must be VI", feedbackNotVietnamese.getMessage());

        var nullInterviewLanguage = assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(ROLE_TEXT, PROFILE_TEXT, null, null, Language.VI));
        assertEquals("interviewLanguage must not be null", nullInterviewLanguage.getMessage());

        var nullFeedbackLanguage = assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(ROLE_TEXT, PROFILE_TEXT, null, Language.EN, null));
        assertEquals("feedbackLanguage must not be null", nullFeedbackLanguage.getMessage());
    }

    @Test
    void setText_whileUnfrozenReplacesTheCompleteText() {
        var context = validContext();

        context.setText("Data Engineer", "Updated profile", "Pasted description");

        assertEquals("Data Engineer", context.targetRole());
        assertEquals("Updated profile", context.profileText());
        assertEquals("Pasted description", context.jobDescriptionText());
        assertEquals(Language.EN, context.interviewLanguage());
        assertEquals(Language.VI, context.feedbackLanguage());
        assertFalse(context.isFrozen());
    }

    @Test
    void setText_rejectsBlankOrControlCharacterInputAndKeepsPreviousValues() {
        var context = validContext();

        assertThrows(InvalidCandidateContextException.class,
                () -> context.setText("   ", "Updated profile", null));
        assertEquals(ROLE_TEXT, context.targetRole());

        assertThrows(InvalidCandidateContextException.class,
                () -> context.setText("Data Engineer", "Updated\u0007profile", null));
        assertEquals(PROFILE_TEXT, context.profileText());
        assertFalse(context.isFrozen());
    }

    @Test
    void requireValidForPrepareAndFreeze_recordsSuppliedInstantExactlyOnce() {
        var context = validContext();

        context.requireValidForPrepareAndFreeze(FROZEN_AT);

        assertTrue(context.isFrozen());
        assertEquals(FROZEN_AT, context.frozenAt());
        assertEquals(ROLE_TEXT, context.targetRole());

        assertThrows(InvalidCandidateContextException.class,
                () -> context.requireValidForPrepareAndFreeze(FROZEN_AT.plusSeconds(1)));
        assertEquals(FROZEN_AT, context.frozenAt());
    }

    @Test
    void requireValidForPrepareAndFreeze_rejectsBlankContextWithoutFreezing() {
        var context = CandidateContext.emptyDraft();

        var exception = assertThrows(InvalidCandidateContextException.class,
                () -> context.requireValidForPrepareAndFreeze(FROZEN_AT));
        assertEquals("targetRole must not be blank", exception.getMessage());

        assertFalse(context.isFrozen());
        assertNull(context.frozenAt());
    }

    @Test
    void setText_afterFreezeIsRejectedAndValuesRemainFrozen() {
        var frozen = validContext();
        frozen.requireValidForPrepareAndFreeze(FROZEN_AT);

        var exception = assertThrows(InvalidCandidateContextException.class,
                () -> frozen.setText("Data Engineer", "Updated profile", null));
        assertEquals("context is frozen", exception.getMessage());

        assertEquals(ROLE_TEXT, frozen.targetRole());
        assertEquals(PROFILE_TEXT, frozen.profileText());
        assertEquals(FROZEN_AT, frozen.frozenAt());
        assertTrue(frozen.isFrozen());
    }

    @Test
    void emptyDraft_isEditableAndInvalidForPrepare() {
        var context = CandidateContext.emptyDraft();

        assertFalse(context.isFrozen());
        assertTrue(context.targetRole().isEmpty());
        assertTrue(context.profileText().isEmpty());
        assertEquals(Language.EN, context.interviewLanguage());
        assertEquals(Language.VI, context.feedbackLanguage());

        assertThrows(InvalidCandidateContextException.class,
                () -> context.requireValidForPrepareAndFreeze(FROZEN_AT));
    }

    @Test
    void domainRejections_nameFieldsWithoutEchoingCandidateInput() {
        var marker = "MUST-NOT-ECHO-MARKER";

        var blankException = assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create("  ", marker, null, Language.EN, Language.VI));
        assertEquals("targetRole must not be blank", blankException.getMessage());
        assertFalse(blankException.getMessage().contains(marker));

        var controlException = assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(marker + "\u0000", marker, null, Language.EN, Language.VI));
        assertEquals("targetRole must not contain control characters", controlException.getMessage());
        assertFalse(controlException.getMessage().contains(marker));
    }
}
