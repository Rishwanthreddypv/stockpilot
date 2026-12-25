package com.growfin.stockpilot.job;

// An old worker can keep this value after its lease expires. Every write rechecks it under a row lock.
public record JobClaim(Long jobId, int attempt) {
}
