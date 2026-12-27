package com.growfin.stockpilot.movement;

import com.growfin.stockpilot.item.Item;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.Check;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "stock_movements",
        uniqueConstraints = @UniqueConstraint(name = StockMovement.IDEMPOTENCY_CONSTRAINT, columnNames = "idempotency_key"),
        indexes = {
                @Index(name = "idx_movement_item_created", columnList = "item_id, created_at"),
                @Index(name = "idx_movement_status", columnList = "status"),
                @Index(name = "idx_movement_created", columnList = "created_at, id"),
                @Index(name = "idx_movement_employee_created", columnList = "created_by, created_at, id")
        })
@Check(name = "ck_movement_quantity", constraints = "quantity > 0")
@Check(name = "ck_movement_adjustment", constraints = """
        (type = 'ADJUSTMENT' and direction is not null and reason is not null and reason ~ '[^[:space:]]')
        or (type <> 'ADJUSTMENT' and direction is null)
        """)
public class StockMovement {

    // The database is the final authority when simultaneous requests use the same key.
    static final String IDEMPOTENCY_CONSTRAINT = "uk_movement_idempotency_key";
    public static final String ITEM_FOREIGN_KEY = "fk_movement_item";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Many movements can reference one item. LAZY loads it when needed, and the foreign key
    // protects movement history even if item deletion and movement creation happen together.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_id", nullable = false, foreignKey = @ForeignKey(name = ITEM_FOREIGN_KEY))
    private Item item;

    // Store enum names so database values stay readable if someone reorders the Java constants.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MovementType type;

    @Column(nullable = false)
    private Long quantity;

    @Enumerated(EnumType.STRING)
    private AdjustmentDirection direction;

    @Column(length = 500)
    private String reason;

    @Column(length = 255)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MovementStatus status = MovementStatus.PENDING;

    private Long balanceAfter;
    private String failureReason;

    @Column(nullable = false, updatable = false)
    private String createdBy;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime processedAt;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 255)
    private String idempotencyKey;

    @Column(nullable = false, updatable = false, length = 64)
    private String requestFingerprint;

    protected StockMovement() {
    }

    StockMovement(Item item, MovementType type, Long quantity, AdjustmentDirection direction, String reason,
                  String reference, String createdBy, String key, String fingerprint) {
        this.item = item;
        this.type = type;
        this.quantity = quantity;
        this.direction = direction;
        this.reason = reason;
        this.reference = reference;
        this.createdBy = createdBy;
        this.idempotencyKey = key;
        this.requestFingerprint = fingerprint;
    }

    @PrePersist
    void setCreatedAt() {
        // PostgreSQL stores microseconds. Use the same precision for the original response and replays.
        createdAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    public boolean isTerminal() {
        return status == MovementStatus.COMPLETED || status == MovementStatus.FAILED;
    }

    public void markProcessing() {
        if (!isTerminal()) {
            status = MovementStatus.PROCESSING;
        }
    }

    public void returnToPending() {
        status = MovementStatus.PENDING;
    }

    public void complete(long balance) {
        status = MovementStatus.COMPLETED;
        balanceAfter = balance;
        processedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        failureReason = null;
    }

    public void fail(String reason) {
        status = MovementStatus.FAILED;
        balanceAfter = null;
        failureReason = reason;
        processedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    public Long getId() {
        return id;
    }

    public Item getItem() {
        return item;
    }

    public MovementType getType() {
        return type;
    }

    public Long getQuantity() {
        return quantity;
    }

    public AdjustmentDirection getDirection() {
        return direction;
    }

    public String getReason() {
        return reason;
    }

    public String getReference() {
        return reference;
    }

    public MovementStatus getStatus() {
        return status;
    }

    public Long getBalanceAfter() {
        return balanceAfter;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getProcessedAt() {
        return processedAt;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }
}
