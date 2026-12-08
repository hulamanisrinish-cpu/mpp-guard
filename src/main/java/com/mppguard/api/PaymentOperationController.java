package com.mppguard.api;

import com.mppguard.api.dto.CreatePaymentOperationRequest;
import com.mppguard.api.dto.OperationAttemptResponse;
import com.mppguard.api.dto.OperationEventResponse;
import com.mppguard.api.dto.PageResponse;
import com.mppguard.api.dto.PaymentOperationResponse;
import com.mppguard.application.CreateOperationResult;
import com.mppguard.application.CreatePaymentOperationCommand;
import com.mppguard.application.OperationFilter;
import com.mppguard.application.PaymentOperationService;
import com.mppguard.domain.IdempotencyKey;
import com.mppguard.domain.OperationStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payment-operations")
@Tag(name = "Payment operations", description = "Idempotent creation, retrieval and history")
public class PaymentOperationController {

    private static final int MAX_PAGE_SIZE = 100;

    private final PaymentOperationService service;

    public PaymentOperationController(PaymentOperationService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Create a payment operation",
            description = """
                    Requires an Idempotency-Key header. The same key with the same payload replays
                    the original operation (200, Idempotency-Replayed: true); the same key with a
                    different payload is rejected with 422.
                    """)
    public ResponseEntity<PaymentOperationResponse> create(
            @Parameter(description = "Client-supplied key that makes this request safe to retry")
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Parameter(description = "Optional caller scope for idempotency key partitioning")
            @RequestHeader(name = "X-Client-Id", required = false) String clientId,
            @Valid @RequestBody CreatePaymentOperationRequest request) {

        IdempotencyKey key = IdempotencyKey.parse(idempotencyKey);

        CreateOperationResult result = service.create(new CreatePaymentOperationCommand(
                request.amount(),
                request.currency(),
                request.protocol(),
                key,
                clientId));

        PaymentOperationResponse body = PaymentOperationResponse.from(result.operation(), result.replayed());

        if (result.replayed()) {
            return ResponseEntity.ok()
                    .header("Idempotency-Replayed", "true")
                    .body(body);
        }

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(result.operation().getId())
                .toUri();

        return ResponseEntity.created(location)
                .header("Idempotency-Replayed", "false")
                .body(body);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Retrieve a payment operation")
    public PaymentOperationResponse find(@PathVariable UUID id) {
        return PaymentOperationResponse.from(service.find(id), false);
    }

    @GetMapping
    @Operation(summary = "List payment operations with filtering and pagination")
    public PageResponse<PaymentOperationResponse> list(
            @RequestParam(required = false) OperationStatus status,
            @RequestParam(required = false) String protocol,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        Pageable pageable = PageRequest.of(
                Math.max(page, 0),
                Math.clamp(size, 1, MAX_PAGE_SIZE),
                Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<com.mppguard.persistence.entity.PaymentOperationEntity> result =
                service.search(new OperationFilter(status, protocol, from, to), pageable);

        return PageResponse.from(result, operation -> PaymentOperationResponse.from(operation, false));
    }

    @GetMapping("/{id}/events")
    @Operation(summary = "List the immutable state-transition history of an operation")
    public List<OperationEventResponse> events(@PathVariable UUID id) {
        return service.eventsOf(id).stream().map(OperationEventResponse::from).toList();
    }

    @GetMapping("/{id}/attempts")
    @Operation(summary = "List every provider attempt made for an operation")
    public List<OperationAttemptResponse> attempts(@PathVariable UUID id) {
        return service.attemptsOf(id).stream().map(OperationAttemptResponse::from).toList();
    }
}
