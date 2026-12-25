package com.growfin.stockpilot.job;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling // Spring looks for @Scheduled methods only when scheduling is enabled.
@ConditionalOnProperty(prefix = "stockpilot.worker", name = "enabled", havingValue = "true", matchIfMissing = true)
class MovementSchedule {

    private final MovementWorker worker;

    MovementSchedule(MovementWorker worker) {
        this.worker = worker;
    }

    // Wait for the current poll to finish before starting the configured delay.
    @Scheduled(fixedDelayString = "${stockpilot.worker.poll-interval-ms:1000}")
    void poll() {
        worker.runCycle();
    }
}
