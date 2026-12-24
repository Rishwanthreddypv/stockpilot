package com.growfin.stockpilot.job;

import org.springframework.data.jpa.repository.JpaRepository;

// Spring Data provides the save operation used to enqueue work in PostgreSQL.
public interface BackgroundJobRepository extends JpaRepository<BackgroundJob, Long> {
}
