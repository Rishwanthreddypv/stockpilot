package com.growfin.stockpilot.item;

import com.growfin.stockpilot.alert.LowStockAlertService;
import com.growfin.stockpilot.error.DuplicateSkuException;
import com.growfin.stockpilot.error.ItemNotFoundException;
import com.growfin.stockpilot.movement.StockMovementRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Mockito tests the service in isolation. @Mock supplies a fake repository and @InjectMocks passes it to the service.
@ExtendWith(MockitoExtension.class)
class ItemServiceTests {

    private static final long ITEM_ID = 42L;
    private static final ItemRequest REQUEST = new ItemRequest("LAP-01", "Laptop", "each", 5L, 10L);

    @Mock
    private ItemRepository itemRepository;

    @Mock
    private StockMovementRepository movementRepository;

    @Mock
    private LowStockAlertService alerts;

    @Mock
    private ApplicationEventPublisher events;

    @InjectMocks
    private ItemService itemService;

    @Test
    void rejectsNegativeConfirmedStockAndRetainsThePreviousBalance() {
        var item = new Item("LAP-01", "Laptop", "each", 5L, 10L);
        item.applyConfirmedBalance(7);
        assertThatThrownBy(() -> item.applyConfirmedBalance(-1))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("negative");
        assertThat(item.getOnHand()).isEqualTo(7L);
    }

    @Test
    void rejectsDuplicateSkuOnCreate() {
        // Simulate an existing SKU and check that the service rejects it before saving.
        when(itemRepository.existsBySku(REQUEST.sku())).thenReturn(true);

        assertThatThrownBy(() -> itemService.create(REQUEST)).isInstanceOf(DuplicateSkuException.class);
        verify(itemRepository, never()).saveAndFlush(any(Item.class));
    }

    @Test
    void rejectsMissingItemsOnGetUpdateAndDelete() {
        when(itemRepository.findById(ITEM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> itemService.get(ITEM_ID)).isInstanceOf(ItemNotFoundException.class);
        assertThatThrownBy(() -> itemService.update(ITEM_ID, REQUEST)).isInstanceOf(ItemNotFoundException.class);
        assertThatThrownBy(() -> itemService.delete(ITEM_ID)).isInstanceOf(ItemNotFoundException.class);
        verify(itemRepository, never()).delete(any(Item.class));
    }

    @Test
    void updatesItemDetails() {
        Item item = new Item("OLD-01", "Old name", "box", 1L, 2L);
        when(itemRepository.findForUpdate(ITEM_ID)).thenReturn(Optional.of(item));

        ItemResponse response = itemService.update(ITEM_ID, REQUEST);

        assertThat(response.sku()).isEqualTo(REQUEST.sku());
        assertThat(response.name()).isEqualTo(REQUEST.name());
        assertThat(response.unit()).isEqualTo(REQUEST.unit());
        assertThat(response.reorderLevel()).isEqualTo(REQUEST.reorderLevel());
        assertThat(response.reorderQty()).isEqualTo(REQUEST.reorderQty());
        verify(itemRepository).flush();
    }

    @Test
    void rejectsAnotherItemsSkuOnUpdate() {
        Item item = new Item("OLD-01", "Old name", "box", 1L, 2L);
        when(itemRepository.findForUpdate(ITEM_ID)).thenReturn(Optional.of(item));
        when(itemRepository.existsBySkuAndIdNot(REQUEST.sku(), ITEM_ID)).thenReturn(true);

        assertThatThrownBy(() -> itemService.update(ITEM_ID, REQUEST)).isInstanceOf(DuplicateSkuException.class);
        assertThat(item.getSku()).isEqualTo("OLD-01");
        verify(itemRepository, never()).flush();
    }
}
