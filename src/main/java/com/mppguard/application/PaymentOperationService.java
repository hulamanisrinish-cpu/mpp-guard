package com.mppguard.application;

import com.mppguard.config.MppGuardProperties;
import com.mppguard.domain.IdempotencyKey;
import com.mppguard.domain.OperationReference;
import com.mppguard.domain.OperationStatus;
import com.mppguard.domain.RequestFingerprint;
import com.mppguard.domain.TransitionActor;
import com.mppguard.domain.exception.IdempotencyKeyReusedException;
import com.mppguard.domain.exception.IdempotencyRequestInProgressException;
import com.mppguard.domain.exception.InvalidClientScopeException;
import com.mppguard.domain.exception.OperationNotFoundException;
import com.mppguard.observability.OperationMetrics;
import com.mppguard.persistence.entity.IdempotencyRecordEntity;
import com.mppguard.persistence.entity.PaymentOperationAttemptEntity;
import com.mppguard.persistence.entity.PaymentOperationEntity;
import com.mppguard.persistence.entity.PaymentOperationEventEntity;
import com.mppguard.persistence.repository.IdempotencyRecordRepository;
import com.mppguard.persistence.repository.PaymentOperationAttemptRepository;
import com.mppguard.persistence.repository.PaymentOperationEventRepository;
import com.mppguard.persistence.repository.PaymentOperationRepository;
import com.mppguard.persistence.PaymentOperationSpecifications;
import com.mppguard.port.ProviderAdapterRegistry;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Payment operation use cases.
 *
 * <p>The create path is where idempotency, transaction safety and execution meet,
 * so the transaction boundaries here are explicit rather than declarative:
 *
 * <ol>
 *   <li><strong>Claim</strong> — one transaction inserts the operation and its
 *       idempotency record. The unique constraint decides concurrent winners.</li>
 *   <li><strong>Recover</strong> — if the claim lost the race, the failed
 *       transaction is already aborted, so the recovery read runs in a brand-new
 *       transaction. Reading inside the aborted one would fail with
 *       {@code 25P02}.</li>
 *   <li><strong>Execute</strong> — outside the claim transaction, so a slow
 *       provider call never holds the row locks taken by the claim.</li>
 * </ol>
 */
@Service
public class PaymentOperationService {

    private static final Pattern SCOPE_PATTERN = Pattern.compile("^[A-Za-z0-9._:-]{1,100}$");
    private static final String DEFAULT_SCOPE = "default";

    private final PaymentOperationRepository operations;
    private final IdempotencyRecordRepository idempotencyRecords;
    private final PaymentOperationEventRepository events;
    private final PaymentOperationAttemptRepository attempts;
    private final OperationExecutionService executionService;
    private final TransactionTemplate transactionTemplate;
    private final ProviderAdapterRegistry adapters;
    private final OperationMetrics metrics;
    private final MppGuardProperties properties;
    private final Clock clock;

    public PaymentOperationService(
            PaymentOperationRepository operations,
            IdempotencyRecordRepository idempotencyRecords,
            PaymentOperationEventRepository events,
            PaymentOperationAttemptRepository attempts,
            OperationExecutionService executionService,
            TransactionTemplate transactionTemplate,
            ProviderAdapterRegistry adapters,
            OperationMetrics metrics,
            MppGuardProperties properties,
            Clock clock) {
        this.operations = operations;
        this.idempotencyRecords = idempotencyRecords;
        this.events = events;
        this.attempts = attempts;
        this.executionService = executionService;
        this.transactionTemplate = transactionTemplate;
        this.adapters = adapters;
        this.metrics = metrics;
        this.properties = properties;
        this.clock = clock;
    }

    public CreateOperationResult create(CreatePaymentOperationCommand command) {
        String scope = normaliseScope(command.clientScope());
        IdempotencyKey key = command.idempotencyKey();
        RequestFingerprint fingerprint = RequestFingerprint.compute(
                command.amount(), command.currency(), command.protocol());

        // Reject an unknown protocol before claiming the key, so a typo neither
        // burns the key nor creates an operation that can never execute.
        adapters.require(command.protocol());

        UUID operationId;
        try {
            operationId = transactionTemplate.execute(status -> claim(command, scope, fingerprint));
        } catch (DataIntegrityViolationException duplicateKey) {
            return resolveDuplicate(key, scope, fingerprint, duplicateKey);
        }

        if (operationId == null) {
            throw new IllegalStateException("Idempotency claim did not produce an operation");
        }

        metrics.operationCreated(command.protocol());
        metrics.idempotencyRequest("miss");

        executionService.execute(operationId);

        PaymentOperationEntity operation = operations.findById(operationId)
                .orElseThrow(() -> new OperationNotFoundException(operationId));
        return new CreateOperationResult(operation, false);
    }

    @Transactional(readOnly = true)
    public PaymentOperationEntity find(UUID operationId) {
        return operations.findById(operationId)
                .orElseThrow(() -> new OperationNotFoundException(operationId));
    }

    @Transactional(readOnly = true)
    public Page<PaymentOperationEntity> search(OperationFilter filter, Pageable pageable) {
        return operations.findAll(PaymentOperationSpecifications.matching(filter), pageable);
    }

    @Transactional(readOnly = true)
    public List<PaymentOperationEventEntity> eventsOf(UUID operationId) {
        requireExists(operationId);
        return events.findByOperationIdOrderByOccurredAtAscIdAsc(operationId);
    }

    @Transactional(readOnly = true)
    public List<PaymentOperationAttemptEntity> attemptsOf(UUID operationId) {
        requireExists(operationId);
        return attempts.findByOperationIdOrderByAttemptNumberAsc(operationId);
    }

    private void requireExists(UUID operationId) {
        if (!operations.existsById(operationId)) {
            throw new OperationNotFoundException(operationId);
        }
    }

    /**
     * Inserts the operation and the idempotency claim atomically.
     *
     * <p>{@code saveAndFlush} on the claim forces the unique violation to surface
     * here, inside this transaction, rather than at commit time where it could
     * not be attributed to a specific record.
     */
    private UUID claim(CreatePaymentOperationCommand command, String scope, RequestFingerprint fingerprint) {
        Instant now = clock.instant();

        PaymentOperationEntity operation = operations.saveAndFlush(PaymentOperationEntity.newPending(
                OperationReference.generate(now),
                command.protocol(),
                command.amount(),
                command.currency(),
                fingerprint.value(),
                now));

        // Stored so a retry worker replays the same injected fault rather than
        // silently turning a simulated failure into a success.
        operation.setSimulationScenario(command.simulationScenario());
        operations.saveAndFlush(operation);

        events.save(PaymentOperationEventEntity.record(
                operation.getId(), null, OperationStatus.PENDING,
                TransitionActor.CLIENT, "OPERATION_CREATED", now));

        idempotencyRecords.saveAndFlush(IdempotencyRecordEntity.claim(
                scope,
                command.idempotencyKey().value(),
                fingerprint.value(),
                operation.getId(),
                now,
                now.plus(properties.idempotency().retention())));

        return operation.getId();
    }

    /**
     * Handles a lost claim race.
     *
     * <p>Called only after the claim transaction has been rolled back by the
     * unique constraint, so every read here happens in a fresh transaction.
     */
    private CreateOperationResult resolveDuplicate(
            IdempotencyKey key,
            String scope,
            RequestFingerprint fingerprint,
            DataIntegrityViolationException duplicateKey) {

        Optional<IdempotencyRecordEntity> existing = transactionTemplate.execute(
                status -> idempotencyRecords.findByScopeAndIdempotencyKey(scope, key.value()));

        if (existing == null || existing.isEmpty()) {
            // Some other constraint failed (for example a reference collision).
            // That is not an idempotency situation, so surface the real cause.
            throw duplicateKey;
        }

        IdempotencyRecordEntity record = existing.get();

        if (!record.getRequestFingerprint().equals(fingerprint.value())) {
            metrics.idempotencyRequest("conflict");
            throw new IdempotencyKeyReusedException(key.value(), record.getRequestFingerprint());
        }

        PaymentOperationEntity operation = operations.findById(record.getOperationId())
                .orElseThrow(() -> new IllegalStateException(
                        "Idempotency record " + record.getId() + " references a missing operation"));

        if (operation.getStatus().isTerminal()) {
            metrics.idempotencyRequest("replay");
            return new CreateOperationResult(operation, true);
        }

        metrics.idempotencyRequest("in_progress");
        throw new IdempotencyRequestInProgressException(operation.getId());
    }

    private String normaliseScope(String clientScope) {
        if (clientScope == null || clientScope.isBlank()) {
            return DEFAULT_SCOPE;
        }
        String candidate = clientScope.strip();
        if (!SCOPE_PATTERN.matcher(candidate).matches()) {
            throw new InvalidClientScopeException(candidate);
        }
        return candidate;
    }
}
