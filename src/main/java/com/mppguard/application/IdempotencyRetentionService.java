package com.mppguard.application;

import com.mppguard.config.MppGuardProperties;
import com.mppguard.domain.OperationStatus;
import com.mppguard.persistence.entity.IdempotencyRecordEntity;
import com.mppguard.persistence.entity.PaymentOperationEntity;
import com.mppguard.persistence.repository.IdempotencyRecordRepository;
import com.mppguard.persistence.repository.PaymentOperationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Deletes expired idempotency records — but only when the operation they protect
 * has reached a terminal state.
 *
 * <p>This is a safety rule, not housekeeping. If protection expired for an
 * {@code UNKNOWN} or {@code REQUIRES_RECONCILIATION} operation, a client
 * retrying after the retention window would create a second operation for a
 * payment that may already have settled. Retention must never outrun certainty.
 */
@Service
public class IdempotencyRetentionService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyRetentionService.class);

    private final IdempotencyRecordRepository idempotencyRecords;
    private final PaymentOperationRepository operations;
    private final TransactionTemplate transactionTemplate;
    private final MppGuardProperties properties;
    private final Clock clock;

    public IdempotencyRetentionService(
            IdempotencyRecordRepository idempotencyRecords,
            PaymentOperationRepository operations,
            TransactionTemplate transactionTemplate,
            MppGuardProperties properties,
            Clock clock) {
        this.idempotencyRecords = idempotencyRecords;
        this.operations = operations;
        this.transactionTemplate = transactionTemplate;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Runs one bounded purge pass.
     *
     * @return the number of records deleted
     */
    public int purgeExpired() {
        int batchSize = properties.idempotency().purgeBatchSize();
        Instant now = clock.instant();
        int deletedTotal = 0;

        while (true) {
            List<IdempotencyRecordEntity> expired = transactionTemplate.execute(
                    status -> idempotencyRecords.findExpired(now, PageRequest.of(0, batchSize)));
            if (expired == null || expired.isEmpty()) {
                break;
            }

            Map<UUID, OperationStatus> operationStatuses = loadOperationStatuses(expired);
            List<UUID> deletable = expired.stream()
                    .filter(record -> {
                        OperationStatus status = operationStatuses.get(record.getOperationId());
                        return status != null && status.isTerminal();
                    })
                    .map(IdempotencyRecordEntity::getId)
                    .toList();

            if (deletable.isEmpty()) {
                // Nothing in this batch is eligible. Stop rather than re-reading
                // the same rows forever.
                break;
            }

            transactionTemplate.executeWithoutResult(status -> idempotencyRecords.deleteAllByIdInBatch(deletable));
            deletedTotal += deletable.size();

            if (expired.size() < batchSize) {
                break;
            }
        }

        if (deletedTotal > 0) {
            log.info("Retention purge removed {} expired idempotency record(s)", deletedTotal);
        }
        return deletedTotal;
    }

    private Map<UUID, OperationStatus> loadOperationStatuses(List<IdempotencyRecordEntity> records) {
        List<UUID> operationIds = records.stream()
                .map(IdempotencyRecordEntity::getOperationId)
                .distinct()
                .toList();
        return operations.findAllById(operationIds).stream()
                .collect(Collectors.toMap(PaymentOperationEntity::getId, PaymentOperationEntity::getStatus));
    }
}
