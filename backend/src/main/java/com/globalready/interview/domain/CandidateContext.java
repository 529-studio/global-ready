package com.globalready.interview.domain;

import java.time.Instant;

/**
 * Owned value object of {@link InterviewSession}, mutated only through the
 * aggregate. Immutable: every mutation validates completely and returns a new
 * instance, so a rejected edit never partially changes stored context.
 * Freeze happens exactly once at session prepare and stamps the supplied
 * instant.
 *
 * <p>Validation is fail-closed and runs before any value is stored: blank
 * required text, configured length limits (FR-013), control characters
 * (C0 and C1, permitting tab, newline, and carriage return), and languages
 * outside the canonical EN/VI slots are rejected. Control characters are
 * checked before whitespace stripping. Exception messages name fields only
 * and never echo candidate text.</p>
 */
public final class CandidateContext {

    /** Owner-approved maximum length of targetRole (FR-013). */
    public static final int MAX_TARGET_ROLE_LENGTH = 200;

    /** Owner-approved maximum length of profileText (FR-013). */
    public static final int MAX_PROFILE_TEXT_LENGTH = 20_000;

    /** Owner-approved maximum length of jobDescriptionText (FR-013). */
    public static final int MAX_JOB_DESCRIPTION_TEXT_LENGTH = 20_000;

    private final String targetRole;
    private final String profileText;
    private final String jobDescriptionText;
    private final Language interviewLanguage;
    private final Language feedbackLanguage;
    private final Instant frozenAt;

    CandidateContext(
            String targetRole,
            String profileText,
            String jobDescriptionText,
            Language interviewLanguage,
            Language feedbackLanguage,
            Instant frozenAt) {
        this.targetRole = targetRole;
        this.profileText = profileText;
        this.jobDescriptionText = jobDescriptionText;
        this.interviewLanguage = interviewLanguage;
        this.feedbackLanguage = feedbackLanguage;
        this.frozenAt = frozenAt;
    }

    /**
     * Validates and normalises candidate input into an unfrozen context.
     * Whitespace-only JD text is normalised to null.
     */
    public static CandidateContext create(
            String targetRole,
            String profileText,
            String jobDescriptionText,
            Language interviewLanguage,
            Language feedbackLanguage) {
        var validatedInterviewLanguage = requireInterviewLanguage(interviewLanguage);
        var validatedFeedbackLanguage = requireFeedbackLanguage(feedbackLanguage);
        var validatedTargetRole = requireText(targetRole, "targetRole", MAX_TARGET_ROLE_LENGTH);
        var validatedProfileText = requireText(profileText, "profileText", MAX_PROFILE_TEXT_LENGTH);
        var validatedJobDescriptionText = normalizeJobDescriptionText(jobDescriptionText);
        return new CandidateContext(
                validatedTargetRole,
                validatedProfileText,
                validatedJobDescriptionText,
                validatedInterviewLanguage,
                validatedFeedbackLanguage,
                null);
    }

    /**
     * Creates an empty, editable context for a new DRAFT session. The session
     * must not be prepared until the candidate supplies real context.
     */
    public static CandidateContext emptyDraft() {
        return new CandidateContext("", "", null, Language.EN, Language.VI, null);
    }

    /**
     * Rehydrates a persisted context, enforcing every invariant before the
     * instance exists. An unfrozen context may still be the empty draft, so
     * this factory only validates it once it carries a freeze stamp; the
     * owning aggregate then enforces that an unfrozen DRAFT context is either
     * the canonical empty draft or fully valid. Frozen context is fully
     * validated here. This is the single path that keeps stored rows honest.
     *
     * @throws InvalidCandidateContextException on invalid frozen values
     */
    public static CandidateContext rehydrate(
            String targetRole,
            String profileText,
            String jobDescriptionText,
            Language interviewLanguage,
            Language feedbackLanguage,
            Instant frozenAt) {
        if (interviewLanguage == null) {
            throw new InvalidCandidateContextException("interviewLanguage must not be null");
        }
        if (feedbackLanguage == null) {
            throw new InvalidCandidateContextException("feedbackLanguage must not be null");
        }
        var context = new CandidateContext(
                targetRole,
                profileText,
                jobDescriptionText,
                interviewLanguage,
                feedbackLanguage,
                frozenAt);
        if (frozenAt != null) {
            context.validate();
        }
        return context;
    }

    /**
     * Returns a new context with the supplied complete text while this
     * context is still editable; rejects the edit once frozen. All values are
     * validated before the new instance is built, so a rejection leaves this
     * context unchanged.
     */
    CandidateContext withText(String targetRole, String profileText, String jobDescriptionText) {
        if (isFrozen()) {
            throw new InvalidCandidateContextException("context is frozen");
        }
        return create(targetRole, profileText, jobDescriptionText, interviewLanguage, feedbackLanguage);
    }

    /**
     * Returns a frozen copy stamped with the supplied instant after the
     * current values pass the same fail-closed validation as
     * {@link #create}. Freezing twice, or freezing invalid (for example
     * blank) context, is rejected so prepare can never stamp unusable
     * context.
     */
    CandidateContext frozenValidatedAt(Instant instant) {
        if (isFrozen()) {
            throw new InvalidCandidateContextException("context is frozen");
        }
        validate();
        return new CandidateContext(
                targetRole, profileText, jobDescriptionText, interviewLanguage, feedbackLanguage, instant);
    }

    /**
     * Runs the same fail-closed validation as {@link #create} against the
     * stored values, plus a bound on the raw stored values themselves: text
     * that is only within the FR-013 limit after whitespace stripping is
     * still rejected, because the persisted row must fit the physical columns.
     * Used by prepare, by aggregate rehydration, and for frozen contexts.
     */
    void validate() {
        requireStoredText(targetRole, "targetRole", MAX_TARGET_ROLE_LENGTH);
        requireStoredText(profileText, "profileText", MAX_PROFILE_TEXT_LENGTH);
        if (jobDescriptionText != null) {
            requireNoControlCharacters(jobDescriptionText, "jobDescriptionText");
            requireLength(jobDescriptionText, "jobDescriptionText", MAX_JOB_DESCRIPTION_TEXT_LENGTH);
        }
        requireInterviewLanguage(interviewLanguage);
        requireFeedbackLanguage(feedbackLanguage);
    }

    /**
     * True only for the exact canonical {@link #emptyDraft()} shape. Any other
     * unfrozen context must pass full validation, so a persisted DRAFT row can
     * never carry partial or corrupted context.
     */
    boolean isEmptyDraft() {
        return "".equals(targetRole)
                && "".equals(profileText)
                && jobDescriptionText == null
                && interviewLanguage == Language.EN
                && feedbackLanguage == Language.VI
                && frozenAt == null;
    }

    private static void requireStoredText(String value, String fieldName, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new InvalidCandidateContextException(fieldName + " must not be blank");
        }
        requireNoControlCharacters(value, fieldName);
        requireLength(value, fieldName, maxLength);
    }

    /**
     * Input-path validation: strips surrounding whitespace before applying the
     * limit because {@link #create} stores the trimmed value. Stored values
     * use {@link #requireStoredText}, which bounds the raw value as persisted.
     */
    private static String requireText(String value, String fieldName, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new InvalidCandidateContextException(fieldName + " must not be blank");
        }
        requireNoControlCharacters(value, fieldName);
        var trimmed = value.strip();
        requireLength(trimmed, fieldName, maxLength);
        return trimmed;
    }

    private static void requireNoControlCharacters(String value, String fieldName) {
        for (var character : value.toCharArray()) {
            var isControl = Character.isISOControl(character);
            var isPermittedWhitespace = character == '\t' || character == '\n' || character == '\r';
            if (isControl && !isPermittedWhitespace) {
                throw new InvalidCandidateContextException(
                        fieldName + " must not contain control characters");
            }
        }
    }

    private static void requireLength(String value, String fieldName, int maxLength) {
        if (value.length() > maxLength) {
            throw new InvalidCandidateContextException(
                    fieldName + " exceeds maximum length of " + maxLength);
        }
    }

    private static String normalizeJobDescriptionText(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        requireNoControlCharacters(value, "jobDescriptionText");
        var trimmed = value.strip();
        requireLength(trimmed, "jobDescriptionText", MAX_JOB_DESCRIPTION_TEXT_LENGTH);
        return trimmed;
    }

    private static Language requireInterviewLanguage(Language language) {
        if (language == null) {
            throw new InvalidCandidateContextException("interviewLanguage must not be null");
        }
        if (language != Language.EN) {
            throw new InvalidCandidateContextException("interviewLanguage must be EN");
        }
        return language;
    }

    private static Language requireFeedbackLanguage(Language language) {
        if (language == null) {
            throw new InvalidCandidateContextException("feedbackLanguage must not be null");
        }
        if (language != Language.VI) {
            throw new InvalidCandidateContextException("feedbackLanguage must be VI");
        }
        return language;
    }

    public boolean isFrozen() {
        return frozenAt != null;
    }

    public String targetRole() {
        return targetRole;
    }

    public String profileText() {
        return profileText;
    }

    public String jobDescriptionText() {
        return jobDescriptionText;
    }

    public Language interviewLanguage() {
        return interviewLanguage;
    }

    public Language feedbackLanguage() {
        return feedbackLanguage;
    }

    public Instant frozenAt() {
        return frozenAt;
    }
}
