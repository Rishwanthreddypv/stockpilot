package com.growfin.stockpilot.job;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Collection;

// The PostgreSQL table keeps queued work available across application restarts.
public interface BackgroundJobRepository extends JpaRepository<BackgroundJob, Long> {

    boolean existsByTypeAndReferenceIdAndStatusIn(JobType type, Long referenceId, Collection<JobStatus> statuses);

    // Lock the selected row until the claim commits. SKIP LOCKED lets another worker pick a different job.
    @Query(value = """
            select * from background_jobs
            where type = :type and status = 'PENDING'
              and available_at <= :now and attempts < :maxAttempts
            order by available_at, id
            limit 1 for update skip locked
            """, nativeQuery = true)
    Optional<BackgroundJob> findClaimable(@Param("type") String type, @Param("now") LocalDateTime now,
                                         @Param("maxAttempts") int maxAttempts);

    // A dead worker leaves an expired lease. Also handle due jobs over the limit if configuration changed.
    @Query(value = """
            select * from background_jobs
            where type = :type and (
                (status = 'PROCESSING' and (lease_until is null or lease_until <= :now))
                or (status = 'PENDING' and attempts >= :maxAttempts and available_at <= :now)
            )
            order by coalesce(lease_until, available_at), id
            limit 1 for update skip locked
            """, nativeQuery = true)
    Optional<BackgroundJob> findRecoverable(@Param("type") String type, @Param("now") LocalDateTime now,
                                           @Param("maxAttempts") int maxAttempts);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from BackgroundJob j where j.id = :id")
    Optional<BackgroundJob> findForUpdate(@Param("id") Long id);
}
