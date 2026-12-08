package com.mppguard.persistence.repository;

import com.mppguard.persistence.entity.PaymentOperationReconciliationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PaymentOperationReconciliationRepository
        extends JpaRepository<PaymentOperationReconciliationEntity, UUID> {

    List<PaymentOperationReconciliationEntity> findByOperationIdOrderByReconciliationNumberAsc(UUID operationId);

    long countByOperationId(UUID operationId);
}
