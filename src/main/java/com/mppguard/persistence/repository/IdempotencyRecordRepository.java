package com.mppguard.persistence.repository;

import com.mppguard.persistence.entity.IdempotencyRecordEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecordEntity, UUID> {

    Optional<IdempotencyRecordEntity> findByScopeAndIdempotencyKey(String scope, String idempotencyKey);

    @Query("select claim from IdempotencyRecordEntity claim "
            + "where claim.expiresAt is not null and claim.expiresAt < :now "
            + "order by claim.expiresAt asc")
    List<IdempotencyRecordEntity> findExpired(@Param("now") Instant now, Pageable pageable);
}
