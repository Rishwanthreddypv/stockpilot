
package com.growfin.stockpilot.alert;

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
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "low_stock_alerts", indexes = {
        @Index(name = "idx_alert_created",
                columnList = "created_at, id"),
        @Index(name = "idx_alert_item_created",
                columnList = "item_id, created_at, id"),
        @Index(name = "idx_alert_status_created",
                columnList = "status, created_at, id")
})
public class LowStockAlert {

    public static final String ITEM_FOREIGN_KEY =
            "fk_low_stock_alert_item";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            nullable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = ITEM_FOREIGN_KEY)
    )
    private Item item;

    @Column(nullable = false, updatable = false)
    private String sku;

    @Column(nullable = false, updatable = false)
    private String itemName;

    @Column(nullable = false, updatable = false)
    private Long onHand;

    @Column(nullable = false, updatable = false)
    private Long reorderLevel;

    @Column(nullable = false, updatable = false)
    private Long reorderQty;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private AlertChannel channel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertStatus status = AlertStatus.QUEUED;

    @Column(nullable = false, updatable = false)
    private String recipient;

    // NEW: Email of the employee who triggered the alert.
    @Column(name = "initiator_email", length = 254)
    private String initiatorEmail;

    private String lastError;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime sentAt;

    protected LowStockAlert() {
    }

    LowStockAlert(
            Item item,
            String recipient,
            String initiatorEmail) {

        this.item = item;
        this.sku = item.getSku();
        this.itemName = item.getName();
        this.onHand = item.getOnHand();
        this.reorderLevel = item.getReorderLevel();
        this.reorderQty = item.getReorderQty();
        this.channel = AlertChannel.EMAIL;
        this.recipient = recipient;
        this.initiatorEmail = initiatorEmail;
        this.createdAt = LocalDateTime.now();
    }

    AlertNotifier.Notification notification() {
        return new AlertNotifier.Notification(
                recipient,
                itemName,
                sku,
                onHand,
                reorderLevel,
                reorderQty,
                createdAt,
                initiatorEmail
        );
    }

    void markSent() {
        status = AlertStatus.SENT;
        sentAt = LocalDateTime.now();
        lastError = null;
    }

    public void recordRetry(String safeError) {
        lastError = safeError;
    }

    public void fail(String safeError) {
        status = AlertStatus.FAILED;
        lastError = safeError;
    }

    void requeue() {
        status = AlertStatus.QUEUED;
        lastError = null;
    }

    public Long getId() {
        return id;
    }

    public Item getItem() {
        return item;
    }

    public String getSku() {
        return sku;
    }

    public String getItemName() {
        return itemName;
    }

    public Long getOnHand() {
        return onHand;
    }

    public Long getReorderLevel() {
        return reorderLevel;
    }

    public Long getReorderQty() {
        return reorderQty;
    }

    public AlertChannel getChannel() {
        return channel;
    }

    public AlertStatus getStatus() {
        return status;
    }

    public String getLastError() {
        return lastError;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getSentAt() {
        return sentAt;
    }
}
