package com.securedoc.platform.api.integration;

import com.securedoc.platform.application.intake.migration.MigrationListService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Task 0308: runs the work-list worker's round every few seconds (5 by default). Each round claims only what each
 * list's throttle leaves free, inside its window; the fetches run on {@code migrationTaskExecutor}.
 */
@Component
@ConditionalOnProperty(name = "securedoc.intake.migration-lists.scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class MigrationListScheduler {
    private static final Logger log = LoggerFactory.getLogger(MigrationListScheduler.class);
    private final MigrationListService service;

    public MigrationListScheduler(MigrationListService service) {
        this.service = service;
    }

    @Scheduled(fixedDelayString = "${securedoc.intake.migration-lists.scan-interval-ms:5000}")
    public void round() {
        try {
            int claimed = service.runOnce();
            if (claimed > 0) log.debug("MIGRATION_ROUND claimed={}", claimed);
        } catch (RuntimeException e) {
            log.warn("MIGRATION_ROUND_FAILED exceptionType={}", e.getClass().getSimpleName());
        }
    }
}
