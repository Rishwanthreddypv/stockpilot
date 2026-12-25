package com.growfin.stockpilot.movement;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockBalanceTests {

    @Test
    void calculatesExactWholeNumberBalances() {
        assertThat(StockBalance.calculate(20, 10, MovementType.IN, null)).isEqualTo(30);
        assertThat(StockBalance.calculate(20, 5, MovementType.OUT, null)).isEqualTo(15);
        assertThat(StockBalance.calculate(20, 5, MovementType.ADJUSTMENT, AdjustmentDirection.INCREASE)).isEqualTo(25);
        assertThat(StockBalance.calculate(20, 20, MovementType.ADJUSTMENT, AdjustmentDirection.DECREASE)).isZero();
    }

    @Test
    void rejectsOverflowAndNegativeResults() {
        assertThatThrownBy(() -> StockBalance.calculate(Long.MAX_VALUE, 1, MovementType.IN, null))
                .isInstanceOf(StockBalance.BusinessFailure.class).hasMessageContaining("maximum stock balance");
        assertThatThrownBy(() -> StockBalance.calculate(4, 5, MovementType.OUT, null))
                .isInstanceOf(StockBalance.BusinessFailure.class).hasMessageContaining("Insufficient");
        assertThatThrownBy(() -> StockBalance.calculate(4, 5, MovementType.ADJUSTMENT, AdjustmentDirection.DECREASE))
                .isInstanceOf(StockBalance.BusinessFailure.class).hasMessageContaining("Insufficient");
    }
}
