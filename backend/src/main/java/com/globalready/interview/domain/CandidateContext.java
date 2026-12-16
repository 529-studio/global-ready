package com.globalready.interview.domain;

import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Owned value object of {@link InterviewSession}, mutated only through the
 * aggregate. Editable only while not frozen; freeze happens exactly once at
 * session prepare and stamps the supplied instant.
 *
 * <p>Validation is fail-closed: blank required text, control characters, and
 * languages outside the canonical EN/VI slots are rejected. Exception messages
 * name fields only and never echo candidate text.</p>
 */
public final class CandidateContext {

    private static final Pattern CONTROL_CHARACTERS = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]");

    private String targetRole;
    private String profileText;
    private String jobDescriptionText;
    private final Language interviewLanguage;
    private final Language feedbackLanguage;
    private Instant frozenAt;

    private CandidateContext(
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
        var context = new CandidateContext(
                "", "", null,
                requireInterviewLanguage(interviewLanguage),
                requireFeedbackLanguage(feedbackLanguage),
                null);
        context.setText(targetRole, profileText, jobDescriptionText);
        return context;
    }

    /**
     * Creates an empty, editable context for a new DRAFT session. The session
     * must not be prepared until the candidate supplies real context.
     */
    public static CandidateContext emptyDraft() {
        return new CandidateContext("", "", null, Language.EN, Language.VI, null);
    }

    /**
     * Replaces the complete text while this context is still editable;
     * rejects the edit once frozen. Values are validated and normalised with
     * the same rules as {@link #create}.
     */
    void setText(String targetRole, String profileText, String jobDescriptionText) {
        if (isFrozen()) {
            throw new InvalidCandidateContextException("context is frozen");
        }
        this.targetRole = requireText(targetRole, "targetRole");
        this.profileText = requireText(profileText, "profileText");
        this.jobDescriptionText = normalizeJobDescriptionText(jobDescriptionText);
    }

    /**
     * Validates the current values against the prepare rules (non-blank
     * targetRole/profileText, no control characters, canonical languages) and
     * freezes this context stamped with the supplied instant. Freezing twice,
     * or freezing invalid (for example blank) context, is rejected so prepare
     * can never stamp unusable context.
     */
    void requireValidForPrepareAndFreeze(Instant instant) {
        if (isFrozen()) {
            throw new InvalidCandidateContextException("context is frozen");
        }
        validate();
        this.frozenAt = instant;
    }

    /**
     * Runs the same fail-closed validation as {@link #create} against the
     * current values.
     */
    void validate() {
        requireText(targetRole, "targetRole");
        requireText(profileText, "profileText");
        if (jobDescriptionText != null
                && CONTROL_CHARACTERS.matcher(jobDescriptionText).find()) {
            throw new InvalidCandidateContextException(
                    "jobDescriptionText must not contain control characters");
        }
    }

    private static String requireText(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new InvalidCandidateContextException(fieldName + " must not be blank");
        }
        var trimmed = value.strip();
        if (CONTROL_CHARACTERS.matcher(trimmed).find()) {
            throw new InvalidCandidateContextException(fieldName + " must not contain control characters");
        }
        return trimmed;
    }

    private static String normalizeJobDescriptionText(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        var trimmed = value.strip();
        if (CONTROL_CHARACTERS.matcher(trimmed).find()) {
            throw new InvalidCandidateContextException("jobDescriptionText must not contain control characters");
        }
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
