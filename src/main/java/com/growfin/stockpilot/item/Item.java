package com.growfin.stockpilot.item;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.Check;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDateTime;

// @Entity tells JPA to manage Item objects and map them to database rows.
@Entity
// Hibernate includes only changed columns in UPDATE statements, so editing a name leaves stock out of the SQL.
@DynamicUpdate
// @Table names the PostgreSQL table and defines a unique constraint. If two creates pass the
// service's SKU check at the same time, PostgreSQL still rejects the duplicate.
@Table(name = "items", uniqueConstraints = @UniqueConstraint(name = "uk_items_sku", columnNames = "sku"))
// These database checks enforce SKU format, nonblank text, and valid reorder values even for direct writes.
@Check(name = "ck_items_sku_format", constraints = "sku ~ '^[A-Z0-9-]+$'")
@Check(name = "ck_items_required_text", constraints = "name ~ '[^[:space:]]' and unit ~ '[^[:space:]]'")
@Check(name = "ck_items_reorder", constraints = "reorder_level >= 0 and reorder_qty > 0")
@Check(name = "ck_items_on_hand", constraints = "on_hand >= 0")
public class Item {

    // @Id marks the primary key. IDENTITY lets PostgreSQL generate it when the row is inserted.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // nullable = false maps this and the other required fields to NOT NULL columns.
    @Column(nullable = false)
    private String sku;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String unit;

    @Column(nullable = false)
    private Long reorderLevel;

    @Column(nullable = false)
    private Long reorderQty;

    // A new item starts with zero stock. Only movement processing changes the confirmed balance.
    @Column(nullable = false)
    private Long onHand = 0L;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    // One alert has already been registered for this low-stock episode.
    @Column(nullable = false)
    private boolean lowStockActive = false;

    // JPA uses this constructor to create an Item before filling its fields from a database row.
    protected Item() {
    }

    public Item(String sku, String name, String unit, Long reorderLevel, Long reorderQty) {
        updateDetails(sku, name, unit, reorderLevel, reorderQty);
    }

    // Item edits change configuration only. Keeping onHand out of this method preserves existing stock.
    public void updateDetails(String sku, String name, String unit, Long reorderLevel, Long reorderQty) {
        this.sku = sku;
        this.name = name;
        this.unit = unit;
        this.reorderLevel = reorderLevel;
        this.reorderQty = reorderQty;
    }

    // The worker calls this with the balance calculated while the item row is locked.
    public void applyConfirmedBalance(long balance) {
        if (balance < 0) {
            throw new IllegalArgumentException("Confirmed stock cannot be negative");
        }
        this.onHand = balance;
    }

    // JPA calls this before inserting a new row, so both timestamps start at the same value.
    @PrePersist
    void setCreationTimestamps() {
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    // JPA calls this before updating a changed row. The original creation time stays the same.
    @PreUpdate
    void refreshUpdatedAt() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public String getUnit() {
        return unit;
    }

    public Long getReorderLevel() {
        return reorderLevel;
    }

    public Long getReorderQty() {
        return reorderQty;
    }

    public Long getOnHand() {
        return onHand;
    }

    public boolean isLowStockActive() {
        return lowStockActive;
    }

    public void setLowStockActive(boolean active) {
        lowStockActive = active;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
