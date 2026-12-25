package com.growfin.stockpilot.alert;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface LowStockAlertRepository extends JpaRepository<LowStockAlert, Long> {

    boolean existsByItemId(Long itemId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from LowStockAlert a where a.id = :id")
    Optional<LowStockAlert> findForUpdate(@Param("id") Long id);

    // PostgreSQL applies the optional filters and page limit before the service maps rows to DTOs.
    @EntityGraph(attributePaths = "item")
    @Query("""
            select a from LowStockAlert a
            where (:itemId is null or a.item.id = :itemId)
              and (:status is null or a.status = :status)
              and (:channel is null or a.channel = :channel)
            """)
    Page<LowStockAlert> search(@Param("itemId") Long itemId, @Param("status") AlertStatus status,
                               @Param("channel") AlertChannel channel, Pageable pageable);
}
