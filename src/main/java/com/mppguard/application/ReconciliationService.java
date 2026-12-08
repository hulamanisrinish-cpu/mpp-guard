package com.mppguard.application;

import com.mppguard.config.MppGuardProperties;
import com.mppguard.domain.OperationStatus;
import com.mppguard.domain.ReconciliationOutcome;
import com.mppguard.domain.ReconciliationTrigger;
import com.mppguard.domain.TransitionActor;
import com.mppguard.domain.exception.InvalidReconciliationStateException;
import com.mppguard.domain.exception.OperationNotFoundException;
import com.mppguard.domain.exception.UnsupportedReconciliationException;
import com.mppguard.observability.OperationMetrics;
import com.mppguard.observability.WorkerStatus;
import com.mppguard.persistence.entity.PaymentOperationEntity;
import com.mppguard.persistence.entity.PaymentOperationEventEntity;
import com.mppguard.persistence.entity.PaymentOperationReconciliationEntity;
import com.mppguard.persistence.repository.PaymentOperationEventRepository;
import com.mppguard.persistence.repository.PaymentOperationReconciliationRepository;
import com.mppguard.persistence.repository.PaymentOperationRepository;
import com.mppguard.port.PaymentProviderAdapter;
import com.mppguard.port.ProviderAdapterRegistry;
import com.mppguard.port.ProviderReconciliation;
import com.mppguard.port.ProviderRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Resolves ambiguous operations by asking the provider what happened.
 *
 * <p>Reconciliation never moves money. It answers one question and applies one of
 * three honest outcomes:
 *
 * <ul>
 *   <li><strong>confirmed success</strong> — the payment settled; the operation
 *       becomes {@code SUCCEEDED}.</li>
 *   <li><strong>confirmed failure</strong> — the provider proves nothing
 *       settled; the operation becomes {@code FAILED}.</li>
 *   <li><strong>still unknown</strong> — the provider cannot say. The operation
 *       stays {@code UNKNOWN} until the automated attempt budget is spent, then
 *       escalates to {@code REQUIRES_RECONCILIATION} for a human.</li>
 * </ul>
 *
 * <p>Every lookup is persisted, including the ones that learned nothing.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);
    public static final String WORKER = "reconciliation";

    private final PaymentOperationRepository operations;
    private final PaymentOperationReconciliationRepository reconciliations;
    private final PaymentOperationEventRepository events;
    private final ProviderAdapterRegistry adapters;
    private final TransactionTemplate transactionTemplate;
    private final OperationMetrics metrics;
    private final WorkerStatus workerStatus;
    private final MppGuardProperties properties;
    private final java.time.Clock clock;

    public ReconciliationService(
            PaymentOperationRepository operations,
            PaymentOperationReconciliationRepository reconciliations,
            PaymentOperationEventRepository events,
            ProviderAdapterRegistry adapters,
            TransactionTemplate transactionTemplate,
            OperationMetrics metrics,
            WorkerStatus workerStatus,
            MppGuardProperties properties,
            java.time.Clock clock) {
        this.operations = operations;
        this.reconciliations = reconciliations;
        this.events = events;
        this.adapters = adapters;
        this.transactionTemplate = transactionTemplate;
        this.metrics = metrics;
        this.workerStatus = workerStatus;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Runs one automated reconciliation sweep.
     *
     * @param now the instant from which the retry interval is measured
     * @return number of operations reconciled
     */
    public int reconcileDue(Instant now) {
        int batchSize = properties.reconciliation().batchSize();
        Instant since = now.minus(properties.reconciliation().interval());

        List<UUID> candidates = transactionTemplate.execute(status -> operations.lockReconciliationCandidates(
                since, properties.reconciliation().maxAttempts(), batchSize));

        if (candidates == null || candidates.isEmpty()) {
            workerStatus.recordRun(WORKER, 0);
            return 0;
        }

        int reconciled = 0;
        for (UUID operationId : candidates) {
            try {
                reconcile(operationId, ReconciliationTrigger.AUTOMATED);
                reconciled++;
            } catch (RuntimeException failure) {
                log.error("Automated reconciliation failed for operation {}", operationId, failure);
                metrics.workerFailure(WORKER);
                workerStatus.recordFailure(WORKER, failure.getClass().getSimpleName());
            }
        }

        workerStatus.recordRun(WORKER, reconciled);
        return reconciled;
    }

    /**
     * Performs one reconciliation lookup, synchronously.
     *
     * @throws InvalidReconciliationStateException when the operation is not ambiguous
     * @throws UnsupportedReconciliationException  when the protocol cannot answer lookups
     */
    public PaymentOperationEntity reconcile(UUID operationId, ReconciliationTrigger trigger) {
        ReconciliationStart start;
        try {
            start = transactionTemplate.execute(status -> begin(operationId, trigger));
        } catch (RuntimeException failure) {
            throw failure;
        }

        ProviderReconciliation result;
        try {
            result = start.adapter().reconcile(new ProviderRequest(
                    start.providerIdempotencyKey(), operationId,
                    start.amount(), start.currency(), start.protocol(),
                    start.simulationScenario()));
        } catch (RuntimeException failure) {
            // A lookup that throws tells us nothing. Staying unknown is correct.
            log.warn("Reconciliation lookup threw for operation {}; staying unknown", operationId, failure);
            result = new ProviderReconciliation.StillUnknown(
                    "reconciliation_lookup_exception:" + failure.getClass().getSimpleName());
        }

        ProviderReconciliation finalResult = result;
        PaymentOperationEntity updated = transactionTemplate.execute(
                status -> complete(start, finalResult, trigger));
        if (updated == null) {
            throw new IllegalStateException("Reconciliation did not produce an operation");
        }

        ReconciliationOutcome outcome = toOutcome(result);
        metrics.reconciliation(outcome);
        log.info("Reconciliation for operation {} -> {}", operationId, outcome);
        return updated;
    }

    public List<PaymentOperationReconciliationEntity> historyOf(UUID operationId) {
        if (!operations.existsById(operationId)) {
            throw new OperationNotFoundException(operationId);
        }
        return reconciliations.findByOperationIdOrderByReconciliationNumberAsc(operationId);
    }

    private ReconciliationStart begin(UUID operationId, ReconciliationTrigger trigger) {
        PaymentOperationEntity operation = operations.findById(operationId)
                .orElseThrow(() -> new OperationNotFoundException(operationId));

        if (!properties.reconciliation().enabled() && trigger == ReconciliationTrigger.AUTOMATED) {
            throw new IllegalStateException("Automated reconciliation is disabled");
        }
        if (operation.getStatus() != OperationStatus.UNKNOWN
                && operation.getStatus() != OperationStatus.REQUIRES_RECONCILIATION) {
            throw new InvalidReconciliationStateException(operationId, operation.getStatus());
        }

        PaymentProviderAdapter adapter = adapters.require(operation.getProtocol());
        if (!adapter.capabilities().reconciliationLookup()) {
            throw new UnsupportedReconciliationException(operation.getProtocol());
        }

        int number = (int) reconciliations.countByOperationId(operationId) + 1;
        PaymentOperationReconciliationEntity attempt = reconciliations.save(
                PaymentOperationReconciliationEntity.started(operationId, number, trigger, clock.instant()));

        return new ReconciliationStart(
                operationId,
                attempt.getId(),
                number,
                operation.getProtocol(),
                operation.getAmount(),
                operation.getCurrency(),
                operation.getProviderIdempotencyKey(),
                operation.getSimulationScenario(),
                adapter);
    }

    private PaymentOperationEntity complete(
            ReconciliationStart start, ProviderReconciliation result, ReconciliationTrigger trigger) {
        Instant now = clock.instant();

        PaymentOperationEntity operation = operations.findById(start.operationId())
                .orElseThrow(() -> new OperationNotFoundException(start.operationId()));
        PaymentOperationReconciliationEntity attempt = reconciliations.findById(start.reconciliationId())
                .orElseThrow(() -> new IllegalStateException(
                        "Reconciliation " + start.reconciliationId() + " disappeared"));

        ReconciliationOutcome outcome = toOutcome(result);
        String providerReference = result instanceof ProviderReconciliation.ConfirmedSuccess success
                ? success.providerReference() : null;
        String detail = switch (result) {
            case ProviderReconciliation.ConfirmedSuccess success -> "Provider confirmed the payment settled";
            case ProviderReconciliation.ConfirmedFailure failure -> failure.reason();
            case ProviderReconciliation.StillUnknown unknown -> unknown.reason();
        };

        attempt.complete(outcome, providerReference, detail, now);
        reconciliations.saveAndFlush(attempt);

        TransitionActor actor = trigger.actor();
        switch (outcome) {
            case CONFIRMED_SUCCESS -> {
                operation.transitionTo(OperationStatus.SUCCEEDED, now);
                operation.setProviderReference(providerReference);
                operation.setFailureCategory(null);
                operation.setFailureReason(null);
                operation.setNextAttemptAt(null);
                operations.saveAndFlush(operation);
                events.save(PaymentOperationEventEntity.record(
                        start.operationId(), OperationStatus.UNKNOWN, OperationStatus.SUCCEEDED,
                        actor, "RECONCILIATION_CONFIRMED_SUCCESS", now));
            }
            case CONFIRMED_FAILURE -> {
                operation.transitionTo(OperationStatus.FAILED, now);
                operation.setFailureCategory(com.mppguard.domain.FailureCategory.CONFIRMED_NOT_SETTLED);
                operation.setFailureReason(detail);
                operation.setNextAttemptAt(null);
                operations.saveAndFlush(operation);
                events.save(PaymentOperationEventEntity.record(
                        start.operationId(), OperationStatus.UNKNOWN, OperationStatus.FAILED,
                        actor, "RECONCILIATION_CONFIRMED_FAILURE", now));
            }
            case STILL_UNKNOWN -> {
                boolean budgetSpent = start.reconciliationNumber()
                        >= properties.reconciliation().maxAttempts();

                if (budgetSpent && operation.getStatus() == OperationStatus.UNKNOWN) {
                    operation.transitionTo(OperationStatus.REQUIRES_RECONCILIATION, now);
                    operations.saveAndFlush(operation);
                    events.save(PaymentOperationEventEntity.record(
                            start.operationId(), OperationStatus.UNKNOWN,
                            OperationStatus.REQUIRES_RECONCILIATION, actor,
                            "RECONCILIATION_BUDGET_EXHAUSTED", now));
                } else {
                    // No legal self-transition exists, so record the lookup as an
                    // event without moving the operation: it is still unknown.
                    events.save(PaymentOperationEventEntity.record(
                            start.operationId(), OperationStatus.UNKNOWN, OperationStatus.UNKNOWN,
                            actor, "RECONCILIATION_STILL_UNKNOWN", now));
                }
            }
        }

        return operation;
    }

    private ReconciliationOutcome toOutcome(ProviderReconciliation result) {
        return switch (result) {
            case ProviderReconciliation.ConfirmedSuccess ignored -> ReconciliationOutcome.CONFIRMED_SUCCESS;
            case ProviderReconciliation.ConfirmedFailure ignored -> ReconciliationOutcome.CONFIRMED_FAILURE;
            case ProviderReconciliation.StillUnknown ignored -> ReconciliationOutcome.STILL_UNKNOWN;
        };
    }

    private record ReconciliationStart(
            UUID operationId,
            UUID reconciliationId,
            int reconciliationNumber,
            String protocol,
            long amount,
            String currency,
            String providerIdempotencyKey,
            String simulationScenario,
            PaymentProviderAdapter adapter) {
    }
}
