package com.mppguard.persistence.repository;

import com.mppguard.persistence.entity.PaymentOperationAttemptEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface PaymentOperationAttemptRepository extends JpaRepository<PaymentOperationAttemptEntity, UUID> {

    List<PaymentOperationAttemptEntity> findByOperationIdOrderByAttemptNumberAsc(UUID operationId);

    List<PaymentOperationAttemptEntity> findByOperationIdAndFinishedAtIsNullOrderByAttemptNumberAsc(UUID operationId);

    long countByOperationId(UUID operationId);

    @Query("select coalesce(max(a.attemptNumber), 0) from PaymentOperationAttemptEntity a where a.operationId = :operationId")
    int maxAttemptNumber(@Param("operationId") UUID operationId);
}
