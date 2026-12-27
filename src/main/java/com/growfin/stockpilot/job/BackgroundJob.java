package com.growfin.stockpilot.job;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "background_jobs", indexes = {
        @Index(name = "idx_job_claim", columnList = "type, status, available_at, id"),
        @Index(name = "idx_job_lease", columnList = "type, status, lease_until, id"),
        @Index(name = "idx_job_reference_status", columnList = "type, reference_id, status")
})
public class BackgroundJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JobType type;

    // Job type determines the target table. PROCESS_MOVEMENT points to a movement, while
    // SEND_ALERT points to a low-stock alert, so this ID has no single-table foreign key.
    @Column(nullable = false)
    private Long referenceId;

    @Column(updatable = false)
    private String requestedBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JobStatus status = JobStatus.PENDING;

    @Column(nullable = false)
    private int attempts;

    @Column(nullable = false)
    private LocalDateTime availableAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    private String lastError;

    // Only a PROCESSING job has a lease. If a worker exits, another can recover the job after this time.
    private LocalDateTime leaseUntil;

    protected BackgroundJob() {
    }

    public BackgroundJob(JobType type, Long referenceId) {
        this(type, referenceId, null);
    }

    public BackgroundJob(JobType type, Long referenceId, String requestedBy) {
        this.type = type;
        this.referenceId = referenceId;
        this.requestedBy = requestedBy;
    }

    @PrePersist
    void setInitialTimestamps() {
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
        availableAt = createdAt;
    }

    @PreUpdate
    void refreshUpdatedAt() {
        updatedAt = LocalDateTime.now();
    }

    JobClaim claimUntil(LocalDateTime expiry) {
        attempts++;
        status = JobStatus.PROCESSING;
        leaseUntil = expiry;
        return new JobClaim(id, attempts);
    }

    // The attempt number rises with every claim and doubles as its generation.
    public boolean ownsClaim(JobClaim claim, LocalDateTime now) {
        return status == JobStatus.PROCESSING
                && id.equals(claim.jobId()) && attempts == claim.attempt()
                && leaseUntil != null && leaseUntil.isAfter(now);
    }

    public void complete() {
        status = JobStatus.COMPLETED;
        leaseUntil = null;
        lastError = null;
    }

    public void fail(String reason) {
        status = JobStatus.FAILED;
        leaseUntil = null;
        lastError = reason;
    }

    void retryAt(LocalDateTime nextAttempt, String reason) {
        status = JobStatus.PENDING;
        leaseUntil = null;
        availableAt = nextAttempt;
        lastError = reason;
    }

    public Long getReferenceId() {
        return referenceId;
    }

    public JobType getType() {
        return type;
    }

    int getAttempts() {
        return attempts;
    }

    boolean isProcessing() {
        return status == JobStatus.PROCESSING;
    }
}
