package com.growfin.stockpilot.movement;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MovementFingerprintTests {

    @Test
    void fingerprintsEveryBusinessField() {
        var request = new MovementRequest(1L, MovementType.ADJUSTMENT, 2L, AdjustmentDirection.INCREASE, "Count", "PO-1");
        String original = MovementFingerprint.of(request);
        assertThat(original).hasSize(64).isEqualTo(MovementFingerprint.of(request));

        var changedRequests = new MovementRequest[]{
                new MovementRequest(2L, MovementType.ADJUSTMENT, 2L, AdjustmentDirection.INCREASE, "Count", "PO-1"),
                new MovementRequest(1L, MovementType.IN, 2L, AdjustmentDirection.INCREASE, "Count", "PO-1"),
                new MovementRequest(1L, MovementType.ADJUSTMENT, 3L, AdjustmentDirection.INCREASE, "Count", "PO-1"),
                new MovementRequest(1L, MovementType.ADJUSTMENT, 2L, AdjustmentDirection.DECREASE, "Count", "PO-1"),
                new MovementRequest(1L, MovementType.ADJUSTMENT, 2L, AdjustmentDirection.INCREASE, "Recount", "PO-1"),
                new MovementRequest(1L, MovementType.ADJUSTMENT, 2L, AdjustmentDirection.INCREASE, "Count", "PO-2")
        };
        for (MovementRequest changed : changedRequests) {
            assertThat(MovementFingerprint.of(changed)).isNotEqualTo(original);
        }
    }

    @Test
    void distinguishesMissingEmptyAndSeparatorContainingValues() {
        String missing = MovementFingerprint.of(new MovementRequest(1L, MovementType.IN, 2L, null, null, ""));
        String empty = MovementFingerprint.of(new MovementRequest(1L, MovementType.IN, 2L, null, "", null));
        String separatorInReason = MovementFingerprint.of(new MovementRequest(1L, MovementType.IN, 2L, null, "a|b", "c"));
        String separatorInReference = MovementFingerprint.of(new MovementRequest(1L, MovementType.IN, 2L, null, "a", "b|c"));

        assertThat(missing).isNotEqualTo(empty);
        assertThat(separatorInReason).isNotEqualTo(separatorInReference);
    }
}
