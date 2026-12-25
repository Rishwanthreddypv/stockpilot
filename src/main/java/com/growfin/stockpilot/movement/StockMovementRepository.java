package com.growfin.stockpilot.movement;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {

    boolean existsByItemId(Long itemId);

    // Lock before checking terminal status so even separate jobs for one movement cannot both apply it.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from StockMovement m where m.id = :id")
    Optional<StockMovement> findForUpdate(@Param("id") Long id);

    // Load the item together with the movement so a replay can read the SKU after the write transaction rolls back.
    @EntityGraph(attributePaths = "item")
    Optional<StockMovement> findByIdempotencyKey(String idempotencyKey);

    // A null filter means "all values". PostgreSQL applies the filters and pagination.
    // The entity graph loads the item alongside each movement for the response DTO.
    @EntityGraph(attributePaths = "item")
    @Query("""
            select m from StockMovement m
            where (:itemId is null or m.item.id = :itemId)
              and (:type is null or m.type = :type)
              and (:status is null or m.status = :status)
            """)
    Page<StockMovement> search(@Param("itemId") Long itemId, @Param("type") MovementType type,
                               @Param("status") MovementStatus status, Pageable pageable);
}
