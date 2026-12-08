package com.mppguard.persistence.repository;

import com.mppguard.persistence.entity.PaymentOperationEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PaymentOperationEventRepository extends JpaRepository<PaymentOperationEventEntity, Long> {

    List<PaymentOperationEventEntity> findByOperationIdOrderByOccurredAtAscIdAsc(UUID operationId);
}
