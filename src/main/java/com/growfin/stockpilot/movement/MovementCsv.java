package com.growfin.stockpilot.movement;

import jakarta.persistence.EntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.Writer;
import java.util.regex.Pattern;

@Service
public class MovementCsv {
    static final int BATCH_SIZE = 500;
    private static final Pattern FORMULA = Pattern.compile(
            "^[\\s\\p{Z}\\p{Cc}\\uFEFF]*[=+@\\-\\uFF1D\\uFF0B\\uFF20\\uFF0D]|^[\\t\\r\\n]");

    private final StockMovementRepository movements;
    private final EntityManager entities;

    public MovementCsv(StockMovementRepository movements, EntityManager entities) {
        this.movements = movements;
        this.entities = entities;
    }

    // Keep one read-only snapshot. Walk by timestamp and ID to avoid large offsets and repeat counts.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, rollbackFor = IOException.class)
    public void write(MovementFilter filters, Writer output) throws IOException {
        var matches = filters.matches();
        var page = PageRequest.of(0, BATCH_SIZE, MovementService.NEWEST_FIRST);
        output.write("id,sku,type,direction,quantity,status,createdBy,createdAt,processedAt,balanceAfter,reason,reference,failureReason\r\n");
        StockMovement last = null;
        while (true) {
            var batchFilters = last == null ? matches : matches.and(olderThan(last));
            var slice = movements.findBy(batchFilters, query -> query.slice(page));
            for (StockMovement movement : slice.getContent()) {
                row(output, movement.getId(), movement.getItem().getSku(), movement.getType(), movement.getDirection(),
                        movement.getQuantity(), movement.getStatus(), movement.getCreatedBy(), movement.getCreatedAt(),
                        movement.getProcessedAt(), movement.getBalanceAfter(), movement.getReason(), movement.getReference(),
                        movement.getFailureReason());
            }
            if (!slice.hasNext()) break;
            last = slice.getContent().getLast();
            entities.clear(); // Hibernate need only retain the current batch.
        }
        output.flush();
    }

    private Specification<StockMovement> olderThan(StockMovement last) {
        return (root, query, b) -> b.and(
                // Give PostgreSQL an index bound so it can skip timestamps newer than the cursor.
                b.lessThanOrEqualTo(root.get("createdAt"), last.getCreatedAt()),
                b.or(b.lessThan(root.get("createdAt"), last.getCreatedAt()),
                        b.and(b.equal(root.get("createdAt"), last.getCreatedAt()),
                                b.lessThan(root.get("id"), last.getId()))));
    }

    private void row(Writer output, Object... values) throws IOException {
        for (int i = 0; i < values.length; i++) {
            if (i != 0) output.write(',');
            output.write(cell(values[i]));
        }
        output.write("\r\n");
    }

    static String cell(Object value) {
        if (value == null) return "";
        String text = value.toString();
        // Quoting preserves CSV syntax. The apostrophe makes formula-like text inert in spreadsheets.
        if (value instanceof String && FORMULA.matcher(text).find()) text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
}
    