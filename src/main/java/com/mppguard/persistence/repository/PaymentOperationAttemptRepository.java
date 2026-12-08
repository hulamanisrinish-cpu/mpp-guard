package com.mppguard.persistence.repository;

import com.mppguard.persistence.entity.PaymentOperationAttemptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PaymentOperationAttemptRepository extends JpaRepository<PaymentOperationAttemptEntity, UUID> {

    List<PaymentOperationAttemptEntity> findByOperationIdOrderByAttemptNumberAsc(UUID operationId);

    long countByOperationId(UUID operationId);
}
