package com.growfin.stockpilot.error;

import com.growfin.stockpilot.alert.LowStockAlert;
import com.growfin.stockpilot.auth.LoginRequest;
import com.growfin.stockpilot.item.ItemRequest;
import com.growfin.stockpilot.movement.MovementRequest;
import com.growfin.stockpilot.movement.StockMovement;
import com.growfin.stockpilot.user.AppUser;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.LinkedHashMap;
import java.util.Map;

// Spring MVC sends exceptions from controller requests here. The advice builds a consistent
// JSON error body, and the base class supplies hooks for standard MVC errors.
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // Invalid JSON field values that fail DTO validation return 400. Keep the first message for each field.
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors()
                .forEach(error -> fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        Class<?> bodyType = exception.getParameter().getParameterType();
        String message = "Invalid user request";
        if (bodyType == MovementRequest.class) {
            message = "Invalid movement request";
        } else if (bodyType == ItemRequest.class) {
            message = "Invalid item request";
        } else if (bodyType == LoginRequest.class) {
            message = "Invalid login request";
        }
        return ResponseEntity.status(status).headers(headers)
                .body(new ApiError(status.value(), "VALIDATION_ERROR", message, fieldErrors));
    }

    // Method validation covers parameters such as page and size. Name each invalid parameter in the response.
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            return handleUnexpectedError(exception);
        }
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        exception.getParameterValidationResults().forEach(result -> result.getResolvableErrors().forEach(error ->
                fieldErrors.putIfAbsent(result.getMethodParameter().getParameterName(), error.getDefaultMessage())));
        return ResponseEntity.status(status).headers(headers)
                .body(new ApiError(status.value(), "VALIDATION_ERROR", "Invalid request parameters", fieldErrors));
    }

    // Keep MVC's status and headers for errors such as an unreadable body, and use the shared JSON format.
    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        HttpStatus httpStatus = HttpStatus.valueOf(status.value());
        return ResponseEntity.status(status).headers(headers)
                .body(new ApiError(status.value(), httpStatus.name(), httpStatus.getReasonPhrase(), Map.of()));
    }

    // Spring selects this handler when the service reports a missing item, which becomes HTTP 404.
    @ExceptionHandler(ItemNotFoundException.class)
    ResponseEntity<Object> handleItemNotFound(ItemNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "ITEM_NOT_FOUND", exception.getMessage());
    }

    @ExceptionHandler(MovementNotFoundException.class)
    ResponseEntity<Object> handleMovementNotFound(MovementNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "MOVEMENT_NOT_FOUND", exception.getMessage());
    }

    @ExceptionHandler(InvalidMovementRequestException.class)
    ResponseEntity<Object> handleInvalidMovement(InvalidMovementRequestException exception) {
        return ResponseEntity.badRequest().body(new ApiError(400, "VALIDATION_ERROR",
                "Invalid movement request", Map.of(exception.getField(), exception.getMessage())));
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    ResponseEntity<Object> handleIdempotencyConflict(IdempotencyConflictException exception) {
        return error(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", exception.getMessage());
    }

    @ExceptionHandler(ItemHasMovementsException.class)
    ResponseEntity<Object> handleItemHasMovements(ItemHasMovementsException exception) {
        return error(HttpStatus.CONFLICT, "ITEM_HAS_MOVEMENTS", exception.getMessage());
    }

    @ExceptionHandler(ItemHasAlertsException.class)
    ResponseEntity<Object> handleItemHasAlerts(ItemHasAlertsException exception) {
        return error(HttpStatus.CONFLICT, "ITEM_HAS_ALERTS", exception.getMessage());
    }

    @ExceptionHandler({BadCredentialsException.class, DisabledException.class})
    ResponseEntity<Object> handleInvalidCredentials() {
        return error(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> handleAccessDenied() {
        return error(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not have permission to perform this action");
    }

    @ExceptionHandler(UserNotFoundException.class)
    ResponseEntity<Object> handleUserNotFound(UserNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", exception.getMessage());
    }

    @ExceptionHandler(InvalidUserRequestException.class)
    ResponseEntity<Object> handleInvalidUserRequest(InvalidUserRequestException exception) {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", exception.getMessage());
    }

    @ExceptionHandler(DuplicateEmailException.class)
    ResponseEntity<Object> handleDuplicateEmail(DuplicateEmailException exception) {
        return error(HttpStatus.CONFLICT, "DUPLICATE_EMAIL", exception.getMessage());
    }

    // A SKU that is already in use conflicts with stored data, so return HTTP 409.
    @ExceptionHandler(DuplicateSkuException.class)
    ResponseEntity<Object> handleDuplicateSku() {
        return error(HttpStatus.CONFLICT, "DUPLICATE_SKU", "SKU already exists");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Object> handleDatabaseConstraint(DataIntegrityViolationException exception) {
        if (DatabaseConstraint.matches(exception, "23505", AppUser.EMAIL_CONSTRAINT)) {
            return handleDuplicateEmail(new DuplicateEmailException());
        }
        if (DatabaseConstraint.matches(exception, "23503", LowStockAlert.ITEM_FOREIGN_KEY)) {
            return handleItemHasAlerts(new ItemHasAlertsException());
        }
        // If history appeared after the delete check, report the foreign-key rejection as the same conflict.
        if (DatabaseConstraint.matches(exception, "23503", StockMovement.ITEM_FOREIGN_KEY)) {
            return handleItemHasMovements(new ItemHasMovementsException());
        }
        // Spring wraps database failures. Walk the causes to find Hibernate's PostgreSQL unique violation (23505).
        // The named SKU constraint lets this path return the same 409 as the service check.
        for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation && "23505".equals(violation.getSQLState())) {
                if ("uk_items_sku".equals(violation.getConstraintName())) {
                    return handleDuplicateSku();
                }
                return error(HttpStatus.CONFLICT, "UNIQUE_CONFLICT", "A unique value already exists");
            }
        }
        return handleUnexpectedError(exception);
    }

    // Unexpected failures return 500. Keep exception details in server logs so clients see only a safe message.
    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpectedError(Exception exception) {
        log.error("Unexpected error handling stockpilot request", exception);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An unexpected error occurred");
    }

    private ResponseEntity<Object> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ApiError(status.value(), code, message, Map.of()));
    }

}
