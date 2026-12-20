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

        var updated = context.withText("Data Engineer", "Updated profile", "Pasted description");

        assertEquals("Data Engineer", updated.targetRole());
        assertEquals("Updated profile", updated.profileText());
        assertEquals("Pasted description", updated.jobDescriptionText());
        assertEquals(Language.EN, updated.interviewLanguage());
        assertEquals(Language.VI, updated.feedbackLanguage());
        assertFalse(updated.isFrozen());

        assertEquals(ROLE_TEXT, context.targetRole());
        assertEquals(PROFILE_TEXT, context.profileText());
        assertNull(context.jobDescriptionText());
    }

    @Test
    void setText_rejectsBlankOrControlCharacterInputAndKeepsPreviousValues() {
        var context = validContext();

        assertThrows(InvalidCandidateContextException.class,
                () -> context.withText("   ", "Updated profile", null));
        assertEquals(ROLE_TEXT, context.targetRole());

        assertThrows(InvalidCandidateContextException.class,
                () -> context.withText("Data Engineer", "Updated\u0007profile", null));
        assertEquals(PROFILE_TEXT, context.profileText());
        assertFalse(context.isFrozen());
    }

    @Test
    void setText_rejectsValuesOverOwnerApprovedLengthLimits() {
        var context = validContext();

        var roleOverLimit = "R".repeat(CandidateContext.MAX_TARGET_ROLE_LENGTH + 1);
        var exception = assertThrows(InvalidCandidateContextException.class,
                () -> context.withText(roleOverLimit, PROFILE_TEXT, null));
        assertEquals("targetRole exceeds maximum length of 200", exception.getMessage());
        assertEquals(ROLE_TEXT, context.targetRole());

        var profileOverLimit = "P".repeat(CandidateContext.MAX_PROFILE_TEXT_LENGTH + 1);
        var profileException = assertThrows(InvalidCandidateContextException.class,
                () -> context.withText("Data Engineer", profileOverLimit, null));
        assertEquals("profileText exceeds maximum length of 20000", profileException.getMessage());
        assertEquals(PROFILE_TEXT, context.profileText());

        var jdOverLimit = "J".repeat(CandidateContext.MAX_JOB_DESCRIPTION_TEXT_LENGTH + 1);
        var jdException = assertThrows(InvalidCandidateContextException.class,
                () -> context.withText("Data Engineer", "Updated profile", jdOverLimit));
        assertEquals("jobDescriptionText exceeds maximum length of 20000", jdException.getMessage());
        assertNull(context.jobDescriptionText());
    }

    @Test
    void create_acceptsValuesAtExactLengthLimits() {
        var roleAtLimit = "R".repeat(CandidateContext.MAX_TARGET_ROLE_LENGTH);
        var profileAtLimit = "P".repeat(CandidateContext.MAX_PROFILE_TEXT_LENGTH);
        var jdAtLimit = "J".repeat(CandidateContext.MAX_JOB_DESCRIPTION_TEXT_LENGTH);

        var context = CandidateContext.create(roleAtLimit, profileAtLimit, jdAtLimit,
                Language.EN, Language.VI);

        assertEquals(CandidateContext.MAX_TARGET_ROLE_LENGTH, context.targetRole().length());
        assertEquals(CandidateContext.MAX_PROFILE_TEXT_LENGTH, context.profileText().length());
        assertEquals(CandidateContext.MAX_JOB_DESCRIPTION_TEXT_LENGTH,
                context.jobDescriptionText().length());
    }

    @Test
    void create_rejectsC0AndC1ControlCharactersButPermitsTabNewlineCarriageReturn() {
        assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create("Java\u000BVerticalTab", PROFILE_TEXT, null,
                        Language.EN, Language.VI));
        assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create("Java\u000CFormFeed", PROFILE_TEXT, null,
                        Language.EN, Language.VI));
        assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(ROLE_TEXT, "Next\u0085Line", null,
                        Language.EN, Language.VI));
        assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(ROLE_TEXT, PROFILE_TEXT, "JD\u009FApplication",
                        Language.EN, Language.VI));
        assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create(ROLE_TEXT, "Trailing\u007FDelete", null,
                        Language.EN, Language.VI));
    }

    @Test
    void create_checksControlCharactersBeforeWhitespaceStripping() {
        var exception = assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.create("  \u0001  ", PROFILE_TEXT, null,
                        Language.EN, Language.VI));
        assertEquals("targetRole must not contain control characters", exception.getMessage());
    }

    @Test
    void frozenValidatedAt_recordsSuppliedInstantExactlyOnce() {
        var context = validContext();

        var frozen = context.frozenValidatedAt(FROZEN_AT);

        assertTrue(frozen.isFrozen());
        assertEquals(FROZEN_AT, frozen.frozenAt());
        assertEquals(ROLE_TEXT, frozen.targetRole());

        assertThrows(InvalidCandidateContextException.class,
                () -> frozen.frozenValidatedAt(FROZEN_AT.plusSeconds(1)));
        assertEquals(FROZEN_AT, frozen.frozenAt());
    }

    @Test
    void frozenValidatedAt_rejectsBlankContextWithoutFreezing() {
        var context = CandidateContext.emptyDraft();

        var exception = assertThrows(InvalidCandidateContextException.class,
                () -> context.frozenValidatedAt(FROZEN_AT));
        assertEquals("targetRole must not be blank", exception.getMessage());

        assertFalse(context.isFrozen());
        assertNull(context.frozenAt());
    }

    @Test
    void withText_afterFreezeIsRejectedAndValuesRemainFrozen() {
        var frozen = validContext().frozenValidatedAt(FROZEN_AT);

        var exception = assertThrows(InvalidCandidateContextException.class,
                () -> frozen.withText("Data Engineer", "Updated profile", null));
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
                () -> context.frozenValidatedAt(FROZEN_AT));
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

    @Test
    void rehydrate_roundTripsFrozenContextAndValidatesIt() {
        var context = CandidateContext.rehydrate(
                ROLE_TEXT, PROFILE_TEXT, "Short JD", Language.EN, Language.VI, FROZEN_AT);

        assertEquals(ROLE_TEXT, context.targetRole());
        assertEquals(PROFILE_TEXT, context.profileText());
        assertEquals("Short JD", context.jobDescriptionText());
        assertEquals(Language.EN, context.interviewLanguage());
        assertEquals(Language.VI, context.feedbackLanguage());
        assertEquals(FROZEN_AT, context.frozenAt());
        assertTrue(context.isFrozen());

        assertThrows(InvalidCandidateContextException.class, () -> CandidateContext.rehydrate(
                "  ", PROFILE_TEXT, null, Language.EN, Language.VI, FROZEN_AT));
    }

    @Test
    void rehydrate_rejectsFrozenValuesWhoseRawStoredLengthExceedsLimits() {
        var paddedRole = "  " + "R".repeat(CandidateContext.MAX_TARGET_ROLE_LENGTH);
        var paddedProfile = "  " + "P".repeat(CandidateContext.MAX_PROFILE_TEXT_LENGTH);

        var roleException = assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.rehydrate(
                        paddedRole, PROFILE_TEXT, null, Language.EN, Language.VI, FROZEN_AT));
        assertEquals("targetRole exceeds maximum length of 200", roleException.getMessage());

        var profileException = assertThrows(InvalidCandidateContextException.class,
                () -> CandidateContext.rehydrate(
                        ROLE_TEXT, paddedProfile, null, Language.EN, Language.VI, FROZEN_AT));
        assertEquals("profileText exceeds maximum length of 20000", profileException.getMessage());
    }

    @Test
    void rehydrate_allowsEmptyUnfrozenDraftAndRejectsNullLanguages() {
        var emptyDraft = CandidateContext.rehydrate("", "", null, Language.EN, Language.VI, null);

        assertFalse(emptyDraft.isFrozen());
        assertTrue(emptyDraft.targetRole().isEmpty());
        assertTrue(emptyDraft.profileText().isEmpty());

        assertThrows(InvalidCandidateContextException.class, () -> CandidateContext.rehydrate(
                ROLE_TEXT, PROFILE_TEXT, null, null, Language.VI, null));
        assertThrows(InvalidCandidateContextException.class, () -> CandidateContext.rehydrate(
                ROLE_TEXT, PROFILE_TEXT, null, Language.EN, null, null));
    }
}
