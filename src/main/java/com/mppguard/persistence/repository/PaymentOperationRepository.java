package com.mppguard.persistence.repository;

import com.mppguard.persistence.entity.PaymentOperationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface PaymentOperationRepository
        extends JpaRepository<PaymentOperationEntity, UUID>, JpaSpecificationExecutor<PaymentOperationEntity> {
}
