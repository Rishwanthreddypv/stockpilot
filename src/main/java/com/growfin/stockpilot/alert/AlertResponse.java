package com.growfin.stockpilot.alert;

import java.time.LocalDateTime;

// History is visible in local dev without authentication, so the DTO leaves out recipient addresses.
public record AlertResponse(Long id, Long itemId, String sku, String itemName, Long onHand,
                            Long reorderLevel, Long reorderQty, AlertChannel channel, AlertStatus status,
                            String lastError, LocalDateTime createdAt, LocalDateTime sentAt) {
}
