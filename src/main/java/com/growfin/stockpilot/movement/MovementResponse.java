package com.growfin.stockpilot.movement;

import java.time.LocalDateTime;

// The API exposes movement details without exposing the entity, request key, or fingerprint.
public record MovementResponse(
        Long id,
        Long itemId,
        String sku,
        MovementType type,
        Long quantity,
        AdjustmentDirection direction,
        String reason,
        String reference,
        MovementStatus status,
        Long balanceAfter,
        String failureReason,
        String createdBy,
        LocalDateTime createdAt,
        LocalDateTime processedAt
) {
}
