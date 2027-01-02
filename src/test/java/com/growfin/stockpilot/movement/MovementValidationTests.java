package com.growfin.stockpilot.movement;

import com.growfin.stockpilot.error.InvalidMovementRequestException;
import com.growfin.stockpilot.error.ItemNotFoundException;
import com.growfin.stockpilot.item.Item;
import com.growfin.stockpilot.item.ItemRepository;
import com.growfin.stockpilot.job.BackgroundJobRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MovementValidationTests {

    private final StockMovementRepository movements = mock(StockMovementRepository.class);
    private final ItemRepository items = mock(ItemRepository.class);
    private final BackgroundJobRepository jobs = mock(BackgroundJobRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private final MovementService service = new MovementService(movements, items, jobs, transactionManager, events);

    @Test
    void rejectsInvalidKeysBeforeStartingATransaction() {
        var request = new MovementRequest(1L, MovementType.IN, 1L, null, null, null);
        for (String key : new String[]{"first,second", "space inside"}) {
            assertThatThrownBy(() -> service.create(request, key, "1"))
                    .isInstanceOfSatisfying(InvalidMovementRequestException.class,
                            failure -> assertThat(failure.getField()).isEqualTo("Idempotency-Key"));
        }
        verifyNoInteractions(transactionManager, movements, items);
    }

    @Test
    void rejectsNullCharactersAndUnpairedSurrogatesBeforeStartingATransaction() {
        var invalidReason = new MovementRequest(1L, MovementType.IN, 1L, null, "before\0after", null);
        var invalidReference = new MovementRequest(1L, MovementType.IN, 1L, null, null, String.valueOf((char) 0xD800));
        assertThatThrownBy(() -> service.create(invalidReason, "valid-key", "1"))
                .isInstanceOf(InvalidMovementRequestException.class).hasMessageContaining("valid text");
        assertThatThrownBy(() -> service.create(invalidReference, "valid-key", "1"))
                .isInstanceOf(InvalidMovementRequestException.class).hasMessageContaining("valid text");
        verifyNoInteractions(transactionManager, movements, items);
    }

    @Test
    void rejectsDatesOutsideTheSupportedCalendarRangeBeforeQuerying() {
        var early = new MovementFilter(null, null, null, null, LocalDate.of(0, 1, 1), null);
        var late = new MovementFilter(null, null, null, null, null, LocalDate.of(10000, 1, 1));
        assertThatThrownBy(() -> service.list(early, 0, 20))
                .isInstanceOf(InvalidMovementRequestException.class).hasMessageContaining("0001 and 9999");
        assertThatThrownBy(() -> service.list(late, 0, 20))
                .isInstanceOf(InvalidMovementRequestException.class).hasMessageContaining("0001 and 9999");
        verifyNoInteractions(movements);
    }

    @Test
    void mapsItemDeletionBetweenLookupAndInsertToNotFoundAfterRollback() {
        var transaction = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(any())).thenReturn(transaction);
        when(items.findById(1L)).thenReturn(Optional.of(new Item("BIN-1", "Bin", "each", 1L, 2L)));
        var violation = new ConstraintViolationException("Item was removed",
                new SQLException("test foreign key failure", "23503"), StockMovement.ITEM_FOREIGN_KEY);
        when(movements.saveAndFlush(any(StockMovement.class)))
                .thenThrow(new DataIntegrityViolationException("Insert failed", violation));

        var request = new MovementRequest(1L, MovementType.IN, 1L, null, null, null);
        assertThatThrownBy(() -> service.create(request, "valid-key", "1"))
                .isInstanceOf(ItemNotFoundException.class).hasMessageContaining("Item 1");
        verify(transactionManager).rollback(transaction);
        verifyNoInteractions(jobs, events);
    }
}
