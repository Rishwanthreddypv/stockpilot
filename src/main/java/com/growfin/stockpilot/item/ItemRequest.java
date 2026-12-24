package com.growfin.stockpilot.item;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

// This request DTO lists the fields clients can edit, keeping the JSON input separate from the database entity.
// A record provides a constructor and accessors for this data. onHand is omitted because stock belongs to movements.
public record ItemRequest(
        // NotNull requires a value. Pattern enforces the SKU format, and Size limits it to 255 characters.
        @NotNull(message = "SKU is required")
        @Pattern(regexp = "[A-Z0-9-]+", message = "SKU must contain only uppercase letters, numbers, and hyphens")
        @Size(max = 255) String sku,
        // NotBlank rejects missing, empty, and whitespace-only text.
        @NotBlank(message = "Name is required") @Size(max = 255) String name,
        @NotBlank(message = "Unit is required") @Size(max = 255) String unit,
        // Both numbers are required. The threshold may be zero, but the reorder quantity must be positive.
        @NotNull @PositiveOrZero Long reorderLevel,
        @NotNull @Positive Long reorderQty
) {
}
