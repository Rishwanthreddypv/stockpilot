package com.growfin.stockpilot.movement;

import com.growfin.stockpilot.error.InvalidMovementRequestException;
import jakarta.validation.constraints.Positive;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.ArrayList;

public record MovementFilter(
        @Positive Long itemId,
        MovementType type,
        MovementStatus status,
        @Positive Long createdBy,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo) {

    void validateDates() {
        if (dateFrom != null && dateTo != null && dateTo.isBefore(dateFrom)) {
            throw new InvalidMovementRequestException("dateTo", "End date must be on or after the start date");
        }
        checkYear(dateFrom, "dateFrom");
        checkYear(dateTo, "dateTo");
    }

    Specification<StockMovement> matches() {
        return (root, query, builder) -> {
            // Load the SKU in the same query. The pagination count has no item to load.
            if (query.getResultType() != Long.class) root.fetch("item");
            var filters = new ArrayList<Predicate>();
            if (itemId != null) filters.add(builder.equal(root.get("item").get("id"), itemId));
            if (type != null) filters.add(builder.equal(root.get("type"), type));
            if (status != null) filters.add(builder.equal(root.get("status"), status));
            if (createdBy != null) filters.add(builder.equal(root.get("createdBy"), createdBy.toString()));
            if (dateFrom != null) filters.add(builder.greaterThanOrEqualTo(root.get("createdAt"), dateFrom.atStartOfDay()));
            if (dateTo != null) filters.add(builder.lessThan(root.get("createdAt"), dateTo.plusDays(1).atStartOfDay()));
            return builder.and(filters.toArray(Predicate[]::new));
        };
    }

    private static void checkYear(LocalDate date, String field) {
        if (date != null && (date.getYear() < 1 || date.getYear() > 9999)) {
            throw new InvalidMovementRequestException(field, "Enter a year between 0001 and 9999");
        }
    }
}
