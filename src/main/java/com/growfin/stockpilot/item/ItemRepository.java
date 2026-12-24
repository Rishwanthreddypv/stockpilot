package com.growfin.stockpilot.item;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

// Spring Data implements this interface at startup. JpaRepository supplies operations such as
// findById, save, and delete for Item entities with Long IDs.
public interface ItemRepository extends JpaRepository<Item, Long> {

    // Spring Data reads "existsBySku" as a request to check for any item with the given SKU.
    boolean existsBySku(String sku);

    // Exclude the item being edited so it can keep its own SKU. Another item using it is a conflict.
    boolean existsBySkuAndIdNot(String sku, Long id);

    // JPQL uses Java entity and field names. An empty search matches every item.
    // lower() ignores case and locate() returns a positive position when the text is found.
    // With lowOnly enabled, stock must be below the reorder level. Equality is sufficient stock.
    // Pageable supplies the sort and slice. Page includes the matching items and totals for navigation.
    @Query("""
            select item from Item item
            where (:search = ''
                or locate(lower(:search), lower(item.sku)) > 0
                or locate(lower(:search), lower(item.name)) > 0)
              and (:lowOnly = false or item.onHand < item.reorderLevel)
            """)
    Page<Item> search(@Param("search") String search, @Param("lowOnly") boolean lowOnly, Pageable pageable);
}
