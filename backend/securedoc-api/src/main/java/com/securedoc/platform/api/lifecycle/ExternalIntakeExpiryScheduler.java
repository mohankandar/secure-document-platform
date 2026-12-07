package com.securedoc.platform.api.lifecycle;

import com.securedoc.platform.api.platform.RunOnce;
import com.securedoc.platform.application.intake.external.ExternalIntakeMaintenanceService;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** In-process V1 maintenance for incomplete external machine intakes. Task 0273: one server at a time ({@link RunOnce},
 * job {@code external-intake-expiry}). */
@Component
@ConditionalOnProperty(name = "securedoc.intake.external.expiry-scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class ExternalIntakeExpiryScheduler {
    private static final Logger log = LoggerFactory.getLogger(ExternalIntakeExpiryScheduler.class);
    private static final ActorId SYSTEM_ACTOR = ActorId.of(UUID.fromString("00000000-0000-0000-0000-000000000000"));

    private final ExternalIntakeMaintenanceService maintenanceService;
    private final RunOnce runOnce;

    public ExternalIntakeExpiryScheduler(ExternalIntakeMaintenanceService maintenanceService) {
        this(maintenanceService, RunOnce.everyServer());
    }

    @Autowired
    public ExternalIntakeExpiryScheduler(ExternalIntakeMaintenanceService maintenanceService, RunOnce runOnce) {
        this.maintenanceService = maintenanceService;
        this.runOnce = runOnce;
    }

    @Scheduled(fixedDelayString = "${securedoc.intake.external.expiry-scan-interval-ms:300000}")
    public void expireIncompleteIntakes() {
        runOnce.run("external-intake-expiry", this::maintenanceRound);
    }

    private void maintenanceRound() {
        try {
            var result = maintenanceService.maintainDue(100, SYSTEM_ACTOR, CorrelationId.generate());
            if (result.expiredIntakes() > 0 || result.cleanedIntakes() > 0) {
                log.info("External intake maintenance completed: expired={}, cleaned={}",
                        result.expiredIntakes(), result.cleanedIntakes());
            }
        } catch (RuntimeException e) {
            // Task 0023 #335: the type and a code, never the message.
            // Task 0026: and the LV code (LV-SYS-003 when the database is the cause).
            log.warn("EXTERNAL_INTAKE_MAINTENANCE_FAILED reasonCode=MAINTENANCE_CYCLE_FAILED exceptionType={} code={}; pending work will be retried",
                    e.getClass().getSimpleName(),
                    com.securedoc.platform.application.error.LvErrorCodes.forPlatformFailure(e).code());
        }
    }
}
