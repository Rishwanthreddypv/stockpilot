package com.growfin.stockpilot.movement;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface StockMovementRepository extends JpaRepository<StockMovement, Long>,
        JpaSpecificationExecutor<StockMovement> {

    boolean existsByItemId(Long itemId);

    // Lock before checking terminal status so even separate jobs for one movement cannot both apply it.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from StockMovement m where m.id = :id")
    Optional<StockMovement> findForUpdate(@Param("id") Long id);

    // Load the item together with the movement so a replay can read the SKU after the write transaction rolls back.
    @EntityGraph(attributePaths = "item")
    Optional<StockMovement> findByIdempotencyKey(String idempotencyKey);

}
