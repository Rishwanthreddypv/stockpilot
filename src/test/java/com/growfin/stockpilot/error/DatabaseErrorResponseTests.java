package com.growfin.stockpilot.error;

import com.growfin.stockpilot.alert.LowStockAlert;
import com.growfin.stockpilot.movement.StockMovement;
import com.growfin.stockpilot.user.AppUser;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseErrorResponseTests {

    @ParameterizedTest
    @CsvSource({
            "23505," + AppUser.EMAIL_CONSTRAINT + ",DUPLICATE_EMAIL",
            "23503," + LowStockAlert.ITEM_FOREIGN_KEY + ",ITEM_HAS_ALERTS",
            "23503," + StockMovement.ITEM_FOREIGN_KEY + ",ITEM_HAS_MOVEMENTS",
            "23505,another_key,UNIQUE_CONFLICT"
    })
    void mapsNamedAndFallbackDatabaseConflictsWithoutLeakingDatabaseMessages(String state, String name, String code) {
        var violation = new ConstraintViolationException("private database detail", new SQLException("detail", state), name);
        var response = new GlobalExceptionHandler().handleDatabaseConstraint(
                new DataIntegrityViolationException("private wrapper detail", violation));

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody()).isInstanceOfSatisfying(ApiError.class, body -> {
            assertThat(body.code()).isEqualTo(code);
            assertThat(body.message()).doesNotContain("private", "detail");
        });
    }
}
