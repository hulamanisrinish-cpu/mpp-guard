package com.mppguard.api.error;

import com.mppguard.domain.InvalidOperationTransitionException;
import com.mppguard.domain.exception.IdempotencyKeyReusedException;
import com.mppguard.domain.exception.IdempotencyRequestInProgressException;
import com.mppguard.domain.exception.InvalidClientScopeException;
import com.mppguard.domain.exception.InvalidIdempotencyKeyException;
import com.mppguard.domain.exception.MissingIdempotencyKeyException;
import com.mppguard.domain.exception.OperationNotFoundException;
import com.mppguard.domain.exception.UnsupportedProtocolException;
import com.mppguard.domain.exception.InvalidReconciliationStateException;
import com.mppguard.domain.exception.InvalidSimulationScenarioException;
import com.mppguard.domain.exception.UnsupportedReconciliationException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.List;

/**
 * Translates exceptions into one predictable error envelope.
 *
 * <p>Unexpected failures are logged in full and reported generically: leaking a
 * stack trace or a database message to a payment client is an information
 * disclosure bug, not a debugging convenience.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MissingIdempotencyKeyException.class)
    ResponseEntity<ApiErrorResponse> handleMissingKey(MissingIdempotencyKeyException exception,
                                                      HttpServletRequest request) {
        return build(ErrorCode.MISSING_IDEMPOTENCY_KEY, exception.getMessage(), request);
    }

    @ExceptionHandler(InvalidIdempotencyKeyException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidKey(InvalidIdempotencyKeyException exception,
                                                      HttpServletRequest request) {
        return build(ErrorCode.INVALID_IDEMPOTENCY_KEY, exception.getMessage(), request);
    }

    @ExceptionHandler(InvalidClientScopeException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidScope(InvalidClientScopeException exception,
                                                        HttpServletRequest request) {
        return build(ErrorCode.INVALID_CLIENT_SCOPE, exception.getMessage(), request);
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    ResponseEntity<ApiErrorResponse> handleKeyReused(IdempotencyKeyReusedException exception,
                                                    HttpServletRequest request) {
        return build(ErrorCode.IDEMPOTENCY_KEY_REUSED, exception.getMessage(), request);
    }

    @ExceptionHandler(IdempotencyRequestInProgressException.class)
    ResponseEntity<ApiErrorResponse> handleInProgress(IdempotencyRequestInProgressException exception,
                                                      HttpServletRequest request) {
        // 409 is truthful here: the same key is mid-flight, so the outcome of the
        // original request is not yet knowable. The client should retry shortly.
        return ResponseEntity.status(ErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS.status())
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(body(ErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS, exception.getMessage(), request, List.of()));
    }

    @ExceptionHandler(OperationNotFoundException.class)
    ResponseEntity<ApiErrorResponse> handleNotFound(OperationNotFoundException exception,
                                                    HttpServletRequest request) {
        return build(ErrorCode.OPERATION_NOT_FOUND, exception.getMessage(), request);
    }

    @ExceptionHandler(UnsupportedProtocolException.class)
    ResponseEntity<ApiErrorResponse> handleUnsupportedProtocol(UnsupportedProtocolException exception,
                                                               HttpServletRequest request) {
        return build(ErrorCode.UNSUPPORTED_PROTOCOL, exception.getMessage(), request);
    }

    @ExceptionHandler(InvalidSimulationScenarioException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidScenario(InvalidSimulationScenarioException exception,
                                                          HttpServletRequest request) {
        return build(ErrorCode.INVALID_SIMULATION_SCENARIO, exception.getMessage(), request);
    }

    @ExceptionHandler(InvalidReconciliationStateException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidReconciliationState(
            InvalidReconciliationStateException exception, HttpServletRequest request) {
        return build(ErrorCode.RECONCILIATION_NOT_ALLOWED, exception.getMessage(), request);
    }

    @ExceptionHandler(UnsupportedReconciliationException.class)
    ResponseEntity<ApiErrorResponse> handleUnsupportedReconciliation(
            UnsupportedReconciliationException exception, HttpServletRequest request) {
        return build(ErrorCode.RECONCILIATION_UNSUPPORTED, exception.getMessage(), request);
    }

    @ExceptionHandler(InvalidOperationTransitionException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidTransition(InvalidOperationTransitionException exception,
                                                             HttpServletRequest request) {
        return build(ErrorCode.INVALID_STATE_TRANSITION, exception.getMessage(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException exception,
                                                      HttpServletRequest request) {
        List<ApiErrorResponse.FieldDetail> details = exception.getBindingResult().getFieldErrors().stream()
                .map(this::fieldDetail)
                .toList();
        return ResponseEntity.status(ErrorCode.VALIDATION_FAILED.status())
                .body(body(ErrorCode.VALIDATION_FAILED, "Request validation failed", request, details));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiErrorResponse> handleMalformed(Exception exception, HttpServletRequest request) {
        return build(ErrorCode.MALFORMED_REQUEST, "The request could not be parsed.", request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiErrorResponse> handleUnexpected(Exception exception, HttpServletRequest request) {
        log.error("Unhandled failure for {} {}", request.getMethod(), request.getRequestURI(), exception);
        return build(ErrorCode.INTERNAL_ERROR, "An unexpected error occurred.", request);
    }

    private ApiErrorResponse.FieldDetail fieldDetail(FieldError error) {
        return new ApiErrorResponse.FieldDetail(error.getField(), error.getDefaultMessage());
    }

    private ResponseEntity<ApiErrorResponse> build(ErrorCode code, String message, HttpServletRequest request) {
        return ResponseEntity.status(code.status())
                .body(body(code, message, request, List.of()));
    }

    private ApiErrorResponse body(ErrorCode code, String message, HttpServletRequest request,
                                  List<ApiErrorResponse.FieldDetail> details) {
        return new ApiErrorResponse(Instant.now(), code.status().value(), code, message,
                request.getRequestURI(), details);
    }
}
