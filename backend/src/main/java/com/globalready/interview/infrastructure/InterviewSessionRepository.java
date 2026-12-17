package com.globalready.interview.infrastructure;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InterviewSessionRepository extends JpaRepository<InterviewSessionEntity, Long> {

    Optional<InterviewSessionEntity> findByGrantId(Long grantId);

    boolean existsByGrantId(Long grantId);
}
