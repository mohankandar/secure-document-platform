package com.securedoc.platform.api.monitoring;

import com.documentplatform.monitoring.DependencyCheck;
import com.documentplatform.monitoring.MonitoringCode;
import com.documentplatform.monitoring.Verdict;
import com.securedoc.platform.api.error.LvPlatformCode;
import com.securedoc.platform.api.platform.RunOnce;
import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.infrastructure.storage.StoredFilesAudit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The stored files compared with their records, shortly after start and then once a day on each server, never two at once.
 * A storage restored apart from the database shows here as files missing (LV-SYS-012, IT restores them or the case is
 * redone); files it brought back that were erased are erased again by the comparison itself. Support shows the last
 * comparison of this server; reading it costs nothing, the comparison runs on its own timer and never in a request.
 * Counts only.
 */
@Component
public class StoredFilesCheck implements DependencyCheck {
    public static final String NAME = "stored-files";
    static final String JOB = "stored-files";
    private static final Logger log = LoggerFactory.getLogger(StoredFilesCheck.class);

    static final Duration EVERY = Duration.ofDays(1);
    private final StoredFilesAudit audit;
    private final RunOnce runOnce;
    private final Clock clock;
    private volatile StoredFilesAudit.Result last;
    private volatile Instant lastRun;

    @Autowired
    public StoredFilesCheck(StoredFilesAudit audit, RunOnce runOnce) {
        this(audit, runOnce, Clock.systemUTC());
    }

    StoredFilesCheck(StoredFilesAudit audit, RunOnce runOnce, Clock clock) {
        this.audit = Objects.requireNonNull(audit);
        this.runOnce = Objects.requireNonNull(runOnce);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String group() {
        return "services";
    }

    @Override
    public boolean requiredAtStartup() {
        return false;
    }

    /**
     * Two minutes after start, so a start is never slowed by it; then a day after this server's last comparison. Two
     * servers never compare at once: one that finds another comparing tries again at the next tick, ten minutes on.
     */
    @Scheduled(initialDelay = 120_000L, fixedDelay = 600_000L)
    public void compare() {
        Instant now = clock.instant();
        if (lastRun != null && now.isBefore(lastRun.plus(EVERY))) return;
        runOnce.run(JOB, () -> compareNow(now));
    }

    void compareNow(Instant started) {
        try {
            StoredFilesAudit.Result result = audit.run();
            last = result;
            lastRun = started;
            log.info("STORED_FILES_COMPARED checked={} missing={} erasedAgain={} storageNotReachable={}", result.checked(),
                    result.missing(), result.erasedAgain(), result.unreachable());
        } catch (RuntimeException e) {
            // The type and the LV code, never the message; the last result stays, and the next tick tries again.
            log.warn("STORED_FILES_COMPARE_FAILED exceptionType={} code={}", e.getClass().getSimpleName(),
                    LvErrorCodes.forPlatformFailure(e).code());
        }
    }

    @Override
    public Verdict check() {
        StoredFilesAudit.Result result = last;
        if (result == null) return Verdict.working();
        Map<String, String> details = new LinkedHashMap<>();
        details.put("checked", Integer.toString(result.checked()));
        details.put("missing", Integer.toString(result.missing()));
        details.put("erasedAgain", Integer.toString(result.erasedAgain()));
        // A storage folder not reachable is told by its own folder check; here it only says those records weren't compared.
        details.put("storageNotReachable", Integer.toString(result.unreachable()));
        return result.missing() == 0 ? Verdict.working(MonitoringCode.MON_WORKING, details)
                : Verdict.problems(new LvPlatformCode(LvErrorCode.SYS_012), details);
    }
}
