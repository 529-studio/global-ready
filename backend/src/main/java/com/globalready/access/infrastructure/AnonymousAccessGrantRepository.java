package com.globalready.access.infrastructure;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AnonymousAccessGrantRepository extends JpaRepository<AnonymousAccessGrantEntity, Long> {

    Optional<AnonymousAccessGrantEntity> findByTokenHash(String tokenHash);

    boolean existsByTokenHash(String tokenHash);

    /**
     * Resolves a grant by token hash while taking a row-level
     * {@code SELECT ... FOR UPDATE} lock, so two concurrent creations with the
     * same grant serialise before the unbound/bound check. The lock is held
     * until the enclosing transaction commits or rolls back.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from AnonymousAccessGrantEntity g where g.tokenHash = :tokenHash")
    Optional<AnonymousAccessGrantEntity> findByTokenHashForUpdate(
            @Param("tokenHash") String tokenHash);
}
