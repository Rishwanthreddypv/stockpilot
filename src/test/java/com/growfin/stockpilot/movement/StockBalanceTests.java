package com.growfin.stockpilot.movement;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockBalanceTests {

    @Test
    void rejectsInvalidInputsBeforeCalculatingAStockChange() {
        assertThatThrownBy(() -> StockBalance.calculate(-1, 1, MovementType.IN, null))
                .isInstanceOf(StockBalance.BusinessFailure.class).hasMessageContaining("invalid");
        assertThatThrownBy(() -> StockBalance.calculate(2, 0, MovementType.OUT, null))
                .isInstanceOf(StockBalance.BusinessFailure.class).hasMessageContaining("invalid");
        assertThatThrownBy(() -> StockBalance.calculate(2, 1, MovementType.ADJUSTMENT, null))
                .isInstanceOf(StockBalance.BusinessFailure.class).hasMessageContaining("invalid");
    }
}
