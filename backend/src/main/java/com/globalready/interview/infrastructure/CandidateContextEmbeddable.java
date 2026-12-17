package com.globalready.interview.infrastructure;

import com.globalready.interview.domain.CandidateContext;
import com.globalready.interview.domain.Language;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.time.Instant;

/**
 * Embedded persistence mapping of the owned {@link CandidateContext} value
 * object. It lives on the session row, never as a separate profile table.
 */
@Embeddable
public class CandidateContextEmbeddable {

    @Column(name = "target_role", nullable = false, length = 200)
    private String targetRole;

    @Column(name = "profile_text", nullable = false, length = 20000)
    private String profileText;

    @Column(name = "job_description_text", length = 20000)
    private String jobDescriptionText;

    @Enumerated(EnumType.STRING)
    @Column(name = "interview_language", nullable = false, length = 8)
    private Language interviewLanguage;

    @Enumerated(EnumType.STRING)
    @Column(name = "feedback_language", nullable = false, length = 8)
    private Language feedbackLanguage;

    @Column(name = "context_frozen_at")
    private Instant frozenAt;

    protected CandidateContextEmbeddable() {
    }

    static CandidateContextEmbeddable fromDomain(CandidateContext context) {
        var embeddable = new CandidateContextEmbeddable();
        embeddable.targetRole = context.targetRole();
        embeddable.profileText = context.profileText();
        embeddable.jobDescriptionText = context.jobDescriptionText();
        embeddable.interviewLanguage = context.interviewLanguage();
        embeddable.feedbackLanguage = context.feedbackLanguage();
        embeddable.frozenAt = context.frozenAt();
        return embeddable;
    }

    CandidateContext toDomain() {
        return CandidateContext.rehydrate(
                targetRole,
                profileText,
                jobDescriptionText,
                interviewLanguage,
                feedbackLanguage,
                frozenAt);
    }
}
