package com.growfin.stockpilot.item;

import java.time.LocalDateTime;

// This record is the API's read-only data model. It exposes selected item fields without exposing the JPA entity.
public record ItemResponse(
        Long id,
        String sku,
        String name,
        String unit,
        Long onHand,
        Long reorderLevel,
        Long reorderQty,
        // The service calculates this flag from the current quantity and reorder level for the client.
        boolean lowStock,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
