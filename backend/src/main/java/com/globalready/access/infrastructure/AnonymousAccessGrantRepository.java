package com.globalready.access.infrastructure;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AnonymousAccessGrantRepository extends JpaRepository<AnonymousAccessGrantEntity, Long> {

    Optional<AnonymousAccessGrantEntity> findByTokenHash(String tokenHash);

    boolean existsByTokenHash(String tokenHash);
}
