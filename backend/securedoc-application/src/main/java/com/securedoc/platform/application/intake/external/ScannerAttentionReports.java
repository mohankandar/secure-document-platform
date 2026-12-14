package com.securedoc.platform.application.intake.external;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.application.port.out.ScanAttentionPort;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Task 0154 (design chat 1 Dec 2026, for the owner): the scans waiting for IT (ATTENTION_REQUIRED) live only in each
 * Scan Bridge, which can't be called from here (it listens on its own machine only). So each bridge reports its count
 * and its oldest wait, under its own scanner sign-in, and this keeps the latest report per bridge in memory (no table).
 * Only the two numbers are kept: no session ids, names, file names or values.
 *
 * <p>Fail closed: no report since the backend started, or any of the entity's bridges silent for more than an hour,
 * means "not known" (empty), never 0.</p>
 */
public class ScannerAttentionReports implements ScanAttentionPort {
    /** A report older than this no longer counts: the bridge may have stopped or lost its way here. */
    public static final Duration FRESH_FOR = Duration.ofHours(1);
    /** No real bridge holds this many; a larger number is a broken sender, refused. */
    static final long MAX_COUNT = 1_000_000;
    /** A bridge clock a little ahead is accepted; the time is then read as now. */
    static final Duration CLOCK_SKEW = Duration.ofMinutes(5);

    private final IntegrationConnectionService connections;
    private final Clock clock;
    private final Map<TenantId, Map<com.securedoc.platform.domain.identity.IntegrationConnectionId, Report>> reports = new ConcurrentHashMap<>();

    public ScannerAttentionReports(IntegrationConnectionService connections) {
        this(connections, Clock.systemUTC());
    }

    public ScannerAttentionReports(IntegrationConnectionService connections, Clock clock) {
        this.connections = Objects.requireNonNull(connections);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Keeps a bridge's latest count. The caller must be bound to an enabled scanner source of its entity (the same check
     * as sending a scan, LV-AUT-008 otherwise). {@code oldestSince} is required when {@code count > 0}.
     */
    public void report(AuthenticatedPrincipal principal, Long count, Instant oldestSince) {
        Objects.requireNonNull(principal, "Authenticated scanner principal is required");
        IntegrationConnection source = connections.resolveEnabledScannerSource(principal.tenantId(), principal.username());
        if (count == null || count < 0 || count > MAX_COUNT) {
            throw new ValidationException(LvErrorCode.SCN_003, "attentionCount must be between 0 and " + MAX_COUNT);
        }
        Instant now = clock.instant();
        Instant oldest = null;
        if (count > 0) {
            if (oldestSince == null) {
                throw new ValidationException(LvErrorCode.SCN_003, "oldestAttentionSince is required when attentionCount is above 0");
            }
            if (oldestSince.isAfter(now.plus(CLOCK_SKEW))) {
                throw new ValidationException(LvErrorCode.SCN_003, "oldestAttentionSince is in the future");
            }
            oldest = oldestSince.isAfter(now) ? now : oldestSince;
        }
        reports.computeIfAbsent(principal.tenantId(), any -> new ConcurrentHashMap<>())
                .put(source.id(), new Report(count, oldest, now));
    }

    /** Task 0203: a scanner source of the entity, enabled or not; the connections can't be read: true ("not known"). */
    @Override
    public boolean anyScanner(TenantId entity) {
        try {
            return connections.list(entity).stream().anyMatch(c ->
                    c.providerType() == com.securedoc.platform.domain.integration.IntegrationProviderType.SCANNER);
        } catch (RuntimeException unreadable) {
            return true;
        }
    }

    @Override
    public Optional<Waiting> waiting(TenantId entity) {
        Map<com.securedoc.platform.domain.identity.IntegrationConnectionId, Report> known = reports.get(entity);
        if (known == null || known.isEmpty()) return Optional.empty();
        Instant now = clock.instant();
        long count = 0;
        Instant oldest = null;
        for (Report report : known.values()) {
            if (report.receivedAt().plus(FRESH_FOR).isBefore(now)) return Optional.empty();
            count += report.count();
            if (report.oldest() != null && (oldest == null || report.oldest().isBefore(oldest))) oldest = report.oldest();
        }
        return Optional.of(new Waiting(count, count == 0 ? null : oldest));
    }

    private record Report(long count, Instant oldest, Instant receivedAt) { }
}
