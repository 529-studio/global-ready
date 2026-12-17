package com.globalready.interview.infrastructure;

import com.globalready.interview.domain.InterviewMode;
import com.globalready.interview.domain.InterviewSession;
import com.globalready.interview.domain.InterviewSessionState;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Persistence mapping of the {@link InterviewSession} aggregate root. The
 * owned {@link CandidateContextEmbeddable} is stored on the same row and the
 * session binds one-to-one to a grant. The entity never logs profile or job
 * description text.
 *
 * <p>Mapping directions (recorded Issue #7 update-path decision, closing the
 * PR #39 review finding): {@link #fromDomain} is insert-only — it builds a
 * detached instance with a null {@code @Version} for the first persist. Every
 * later domain-to-persistence write must instead load the managed entity
 * inside the transaction and call {@link #applyDomainUpdate(InterviewSession)},
 * which copies mutable aggregate state onto the managed instance while
 * preserving the identity and the loaded {@code @Version} so JPA issues an
 * UPDATE and the optimistic-lock backstop stays effective.</p>
 */
@Entity
@Table(name = "interview_session")
public class InterviewSessionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "grant_id", nullable = false, unique = true)
    private Long grantId;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 32)
    private InterviewSessionState state;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = 32)
    private InterviewMode mode;

    @Column(name = "max_turns", nullable = false)
    private int maxTurns;

    @Column(name = "answered_turn_count", nullable = false)
    private int answeredTurnCount;

    @Embedded
    private CandidateContextEmbeddable context;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected InterviewSessionEntity() {
    }

    /** Insert-only mapping: builds a new detached entity for the first persist. */
    public static InterviewSessionEntity fromDomain(long grantId, InterviewSession session) {
        var entity = new InterviewSessionEntity();
        entity.id = session.id();
        entity.grantId = grantId;
        entity.state = session.state();
        entity.mode = session.mode();
        entity.maxTurns = session.maxTurns();
        entity.answeredTurnCount = session.answeredTurnCount();
        entity.context = CandidateContextEmbeddable.fromDomain(session.context());
        entity.startedAt = session.startedAt();
        entity.endedAt = session.endedAt();
        entity.createdAt = session.createdAt();
        entity.expiresAt = session.expiresAt();
        return entity;
    }

    public InterviewSession toDomain() {
        if (mode != InterviewMode.PROJECT_DEEP_DIVE) {
            throw new IllegalStateException("stored mode must be PROJECT_DEEP_DIVE");
        }
        if (maxTurns != 6) {
            throw new IllegalStateException("stored maxTurns must be 6");
        }
        return InterviewSession.rehydrate(
                id,
                state,
                answeredTurnCount,
                context.toDomain(),
                startedAt,
                endedAt,
                createdAt,
                expiresAt);
    }

    void setAnsweredTurnCount(int answeredTurnCount) {
        this.answeredTurnCount = answeredTurnCount;
    }

    /**
     * Update mapping (Issue #7): copies the mutable aggregate state of the
     * validated domain result onto this managed entity so dirty checking
     * issues one UPDATE guarded by this instance's loaded {@code @Version}.
     * Identity, grant binding, mode, maxTurns, and the immutable timestamps
     * (createdAt/expiresAt) are never touched; an attempt to apply a result
     * of a different aggregate is a programming error and fails fast.
     * Public like the other cross-layer mapping methods ({@link #fromDomain},
     * {@link #toDomain()}).
     */
    public void applyDomainUpdate(InterviewSession session) {
        if (!java.util.Objects.equals(this.id, session.id())) {
            throw new IllegalStateException(
                    "applyDomainUpdate requires the domain result of the same aggregate");
        }
        this.state = session.state();
        this.answeredTurnCount = session.answeredTurnCount();
        this.context = CandidateContextEmbeddable.fromDomain(session.context());
        this.startedAt = session.startedAt();
        this.endedAt = session.endedAt();
    }

    public Long getId() {
        return id;
    }

    public Long getGrantId() {
        return grantId;
    }

    public InterviewSessionState getState() {
        return state;
    }

    public InterviewMode getMode() {
        return mode;
    }

    public int getMaxTurns() {
        return maxTurns;
    }

    public int getAnsweredTurnCount() {
        return answeredTurnCount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Long getVersion() {
        return version;
    }
}
