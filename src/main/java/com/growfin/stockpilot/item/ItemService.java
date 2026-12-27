package com.growfin.stockpilot.item;

import com.growfin.stockpilot.alert.LowStockAlertService;
import com.growfin.stockpilot.error.DuplicateSkuException;
import com.growfin.stockpilot.error.ItemHasAlertsException;
import com.growfin.stockpilot.error.ItemHasMovementsException;
import com.growfin.stockpilot.error.ItemNotFoundException;
import com.growfin.stockpilot.movement.StockMovementRepository;
import com.growfin.stockpilot.events.StockEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// @Service registers the item business logic as a Spring bean that the controller can use.
@Service
// Read methods use a read-only transaction by default. Write methods override it with @Transactional.
@Transactional(readOnly = true)
public class ItemService {

    private final ItemRepository itemRepository;
    private final StockMovementRepository movementRepository;
    private final LowStockAlertService alerts;
    private final ApplicationEventPublisher events;

    // Spring passes the repository into this constructor when it creates the service.
    public ItemService(ItemRepository itemRepository, StockMovementRepository movementRepository, LowStockAlertService alerts,
                       ApplicationEventPublisher events) {
        this.itemRepository = itemRepository;
        this.movementRepository = movementRepository;
        this.alerts = alerts;
        this.events = events;
    }

    // The write transaction commits on success and rolls back on a runtime exception.
    @Transactional
    public ItemResponse create(ItemRequest request) {
        // Check early for a clear conflict response. The database constraint also catches simultaneous writes.
        if (itemRepository.existsBySku(request.sku())) {
            throw new DuplicateSkuException();
        }
        Item item = new Item(request.sku(), request.name(), request.unit(), request.reorderLevel(), request.reorderQty());
        // Save and flush send the insert to the database now, giving the response a generated ID.
        Item saved = itemRepository.saveAndFlush(item);
        events.publishEvent(new StockEvent(StockEvent.Type.STOCK_UPDATED, saved.getId()));
        return toResponse(saved);
    }

    // Use the same missing-item check for reads, updates, and deletes, then return the API DTO.
    public ItemResponse get(Long id) {
        return toResponse(findItem(id));
    }

    public Page<ItemResponse> list(String search, boolean lowOnly, int page, int size) {
        // PageRequest describes which slice to fetch. Spring Data counts from zero, so page 0 is the
        // first page. With size 20, it contains up to 20 items.
        // DESC puts newer creation times first. When timestamps match, the higher ID comes first.
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        // If search is missing, use an empty string. Otherwise strip whitespace from both ends.
        String searchTerm = search == null ? "" : search.strip();
        // The repository applies the search and low-stock filters before paging the matches.
        // this::toResponse passes the mapper to Page.map(), which converts each item and keeps the page totals.
        return itemRepository.search(searchTerm, lowOnly, pageRequest).map(this::toResponse);
    }

    @Transactional
    public ItemResponse update(Long id, ItemRequest request) {
        Item item = itemRepository.findForUpdate(id).orElseThrow(() -> new ItemNotFoundException(id));
        // For item 5, its own SKU is allowed. A SKU held by item 8 is rejected.
        if (itemRepository.existsBySkuAndIdNot(request.sku(), id)) {
            throw new DuplicateSkuException();
        }
        // JPA tracks changes to this loaded item. Updating its details leaves the stock quantity alone.
        boolean wasLow = item.getOnHand() < item.getReorderLevel();
        item.updateDetails(request.sku(), request.name(), request.unit(), request.reorderLevel(), request.reorderQty());
        // A configuration edit starts an episode only when it changes the item from normal to low.
        alerts.updateEpisode(item, !wasLow);
        // Flush before mapping so the update callback can refresh the timestamp when there are changes.
        itemRepository.flush();
        events.publishEvent(new StockEvent(StockEvent.Type.STOCK_UPDATED, id));
        return toResponse(item);
    }

    @Transactional
    public void delete(Long id) {
        // Load first so a missing ID produces a 404 through the exception handler.
        Item item = findItem(id);
        // Any movement status counts as history. The foreign key also protects a concurrent insert.
        if (movementRepository.existsByItemId(id)) {
            throw new ItemHasMovementsException();
        }
        if (alerts.hasHistory(id)) {
            throw new ItemHasAlertsException();
        }
        itemRepository.delete(item);
        itemRepository.flush();
        events.publishEvent(new StockEvent(StockEvent.Type.STOCK_UPDATED, id));
    }

    private Item findItem(Long id) {
        return itemRepository.findById(id).orElseThrow(() -> new ItemNotFoundException(id));
    }

    // Keep the API mapping in one place. Stock is low only below the reorder level.
    private ItemResponse toResponse(Item item) {
        return new ItemResponse(item.getId(), item.getSku(), item.getName(), item.getUnit(), item.getOnHand(),
                item.getReorderLevel(), item.getReorderQty(), item.getOnHand() < item.getReorderLevel(),
                item.getCreatedAt(), item.getUpdatedAt());
    }
}
