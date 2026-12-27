package com.growfin.stockpilot.movement;

import com.growfin.stockpilot.error.DatabaseConstraint;
import com.growfin.stockpilot.error.IdempotencyConflictException;
import com.growfin.stockpilot.error.InvalidMovementRequestException;
import com.growfin.stockpilot.error.ItemNotFoundException;
import com.growfin.stockpilot.error.MovementNotFoundException;
import com.growfin.stockpilot.item.Item;
import com.growfin.stockpilot.events.StockEvent;
import org.springframework.context.ApplicationEventPublisher;
import com.growfin.stockpilot.item.ItemRepository;
import com.growfin.stockpilot.job.BackgroundJob;
import com.growfin.stockpilot.job.BackgroundJobRepository;
import com.growfin.stockpilot.job.JobType;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;

@Service
public class MovementService {

    static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private final StockMovementRepository movementRepository;
    private final ItemRepository itemRepository;
    private final BackgroundJobRepository jobRepository;
    private final TransactionTemplate creationTransaction;
    private final ApplicationEventPublisher events;

    public MovementService(StockMovementRepository movementRepository, ItemRepository itemRepository,
                           BackgroundJobRepository jobRepository, PlatformTransactionManager transactionManager,
                           ApplicationEventPublisher events) {
        this.movementRepository = movementRepository;
        this.itemRepository = itemRepository;
        this.jobRepository = jobRepository;
        this.events = events;
        this.creationTransaction = new TransactionTemplate(transactionManager);
    }

    // Suspend any caller transaction. The template commits or rolls back before this method
    // returns or checks for the winning request, so we never read through a failed transaction.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public CreationResult create(MovementRequest request, String key, String createdBy) {
        validateKey(key);
        validateDetails(request);
        String fingerprint = MovementFingerprint.of(request);
        try {
            return creationTransaction.execute(transaction -> createOrReplay(request, key, fingerprint, createdBy));
        } catch (DataIntegrityViolationException exception) {
            if (DatabaseConstraint.matches(exception, "23503", StockMovement.ITEM_FOREIGN_KEY)) {
                // The item was deleted after the lookup but before the movement could be inserted.
                throw new ItemNotFoundException(request.itemId());
            }
            if (!DatabaseConstraint.matches(exception, "23505", StockMovement.IDEMPOTENCY_CONSTRAINT)) {
                throw exception;
            }
            // PostgreSQL waited for the competing insert to commit before reporting its unique violation.
            StockMovement winner = movementRepository.findByIdempotencyKey(key).orElseThrow(() -> exception);
            return replay(winner, fingerprint);
        }
    }

    private CreationResult createOrReplay(MovementRequest request, String key, String fingerprint, String createdBy) {
        var existing = movementRepository.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            return replay(existing.get(), fingerprint);
        }

        Item item = itemRepository.findById(request.itemId())
                .orElseThrow(() -> new ItemNotFoundException(request.itemId()));
        StockMovement movement = new StockMovement(item, request.type(), request.quantity(), request.direction(),
                request.reason(), request.reference(), createdBy, key, fingerprint);
        movementRepository.saveAndFlush(movement);

        // The job needs the generated movement ID. Both inserts share the template transaction,
        // so a failed job insert also rolls back the movement. The worker changes onHand in a later transaction.
        jobRepository.saveAndFlush(new BackgroundJob(JobType.PROCESS_MOVEMENT, movement.getId()));
        events.publishEvent(new StockEvent(StockEvent.Type.MOVEMENT_UPDATED, movement.getId(), movement.getStatus()));
        return new CreationResult(toResponse(movement), true);
    }

    private CreationResult replay(StockMovement movement, String fingerprint) {
        if (!movement.getRequestFingerprint().equals(fingerprint)) {
            throw new IdempotencyConflictException();
        }
        return new CreationResult(toResponse(movement), false);
    }

    @Transactional(readOnly = true)
    public MovementResponse get(Long id) {
        return movementRepository.findById(id).map(this::toResponse)
                .orElseThrow(() -> new MovementNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public Page<MovementResponse> list(MovementFilter filters, int page, int size) {
        filters.validateDates();
        if ((long) page * size > Integer.MAX_VALUE) {
            throw new InvalidMovementRequestException("page", "Page is too far into the result set");
        }
        // Use ID to break timestamp ties and Page.map to keep the result totals.
        PageRequest paging = PageRequest.of(page, size, NEWEST_FIRST);
        return movementRepository.findAll(filters.matches(), paging).map(this::toResponse);
    }

    private void validateKey(String key) {
        if (key == null || key.isBlank()) {
            throw new InvalidMovementRequestException("Idempotency-Key", "Idempotency-Key is required");
        }
        if (key.length() > 255 || !key.matches("[!-~]+") || key.contains(",")) {
            throw new InvalidMovementRequestException("Idempotency-Key",
                    "Use up to 255 visible ASCII characters without spaces or commas");
        }
    }

    private void validateDetails(MovementRequest request) {
        validateText("reason", request.reason());
        validateText("reference", request.reference());
        if (request.type() == MovementType.ADJUSTMENT) {
            if (request.direction() == null) {
                throw new InvalidMovementRequestException("direction", "Adjustment direction is required");
            }
            if (request.reason() == null || request.reason().isBlank()) {
                throw new InvalidMovementRequestException("reason", "Adjustment reason is required");
            }
        } else if (request.direction() != null) {
            throw new InvalidMovementRequestException("direction", "Direction is only allowed for ADJUSTMENT");
        }
    }

    private void validateText(String field, String value) {
        // PostgreSQL text cannot store a zero byte. Reject invalid Unicode rather than replacing it before hashing.
        if (value != null && (value.indexOf(0) >= 0 || !StandardCharsets.UTF_8.newEncoder().canEncode(value))) {
            throw new InvalidMovementRequestException(field, "Must contain valid text without null characters");
        }
    }

    private MovementResponse toResponse(StockMovement movement) {
        Item item = movement.getItem();
        return new MovementResponse(movement.getId(), item.getId(), item.getSku(), movement.getType(),
                movement.getQuantity(), movement.getDirection(), movement.getReason(), movement.getReference(),
                movement.getStatus(), movement.getBalanceAfter(), movement.getFailureReason(), movement.getCreatedBy(),
                movement.getCreatedAt(), movement.getProcessedAt());
    }

    public record CreationResult(MovementResponse movement, boolean created) {
    }
}
