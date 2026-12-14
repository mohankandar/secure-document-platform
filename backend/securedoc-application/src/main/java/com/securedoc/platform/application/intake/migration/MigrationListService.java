package com.securedoc.platform.application.intake.migration;

import com.securedoc.platform.application.exception.AccessDeniedException;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.IntakeGate;
import com.securedoc.platform.application.intake.model.IntakeFailure;
import com.securedoc.platform.application.intake.polling.PollingIntakeService;
import com.securedoc.platform.application.intake.polling.PollingSourceBusyException;
import com.securedoc.platform.application.intake.polling.PollingSourcePackage;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileDiscoveryPort;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.application.licensing.IntakeLicence;
import com.securedoc.platform.application.port.out.EntityTimeZonePort;
import com.securedoc.platform.application.port.out.MigrationListRepository;
import com.securedoc.platform.application.port.out.PollingSourcePort;
import com.securedoc.platform.application.port.out.SourceIntakeTypes;
import com.securedoc.platform.application.port.out.TenantRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.intake.IntakeType;
import com.securedoc.platform.domain.intake.migration.MigrationList;
import com.securedoc.platform.domain.intake.migration.MigrationListItem;
import com.securedoc.platform.domain.intake.migration.MigrationListSettings;
import com.securedoc.platform.domain.intake.migration.MigrationThrottle;
import com.securedoc.platform.domain.integration.IntegrationConnection;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

/**
 * Task 0308 (R11, design chat 9 Dec 2026 12:32): migration by pulling a work list. An entity's IT Administrator uploads a
 * list of contracts for a migration source; the worker fetches each contract's documents over the source's contracts
 * call and takes them in through the polling intake (so each becomes a Migration case, task 0307), slowly enough that
 * the customer's system never notices, and every row ends with a final state and its reason.
 *
 * <p>Contract numbers are business identifiers: they are kept and shown to the entity's IT only, and never logged or
 * audited (a log names a row by its id, an audit record gives counts).</p>
 */
public final class MigrationListService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MigrationListService.class);
    /** A claimed row is held this long; a row still FETCHING after it (a stop) goes back to waiting. */
    static final Duration LEASE = Duration.ofMinutes(30);

    private final MigrationListRepository lists;
    private final IntegrationConnectionService connections;
    private final SourceIntakeTypes intakeTypes;
    private final TenantRepository tenants;
    private final WorkListReaderPort reader;
    private final TriggerFileDiscoveryPort discovery;
    private final PollingSourcePort source;
    private final PollingIntakeService polling;
    private final AuditService audit;
    private final Clock clock;
    private Executor executor = Runnable::run;
    private LongSupplier nanoTime = System::nanoTime;
    private IntakeLicence licence;
    private IntakeGate gate = IntakeGate.OPEN;
    private EntityTimeZonePort zones = EntityTimeZonePort.NONE;
    private final Map<UUID, MigrationThrottle> throttles = new ConcurrentHashMap<>();

    public MigrationListService(MigrationListRepository lists, IntegrationConnectionService connections,
                                SourceIntakeTypes intakeTypes, TenantRepository tenants, WorkListReaderPort reader,
                                TriggerFileDiscoveryPort discovery, PollingSourcePort source, PollingIntakeService polling,
                                AuditService audit, Clock clock) {
        this.lists = Objects.requireNonNull(lists);
        this.connections = Objects.requireNonNull(connections);
        this.intakeTypes = Objects.requireNonNull(intakeTypes);
        this.tenants = Objects.requireNonNull(tenants);
        this.reader = Objects.requireNonNull(reader);
        this.discovery = Objects.requireNonNull(discovery);
        this.source = Objects.requireNonNull(source);
        this.polling = Objects.requireNonNull(polling);
        this.audit = Objects.requireNonNull(audit);
        this.clock = Objects.requireNonNull(clock);
    }

    /** Where the fetches run (a small pool in the app; at once in tests). */
    public MigrationListService withExecutor(Executor executor) {
        this.executor = Objects.requireNonNull(executor);
        return this;
    }

    /** Task 0057: nothing is fetched while the licence refuses new work. */
    public MigrationListService withLicence(IntakeLicence licence) {
        this.licence = Objects.requireNonNull(licence);
        return this;
    }

    /** Task 0067: nothing is fetched at the safety stop, and less while the queue is long. */
    public MigrationListService withGate(IntakeGate gate) {
        this.gate = Objects.requireNonNull(gate);
        return this;
    }

    /** The entity's time zone, for the window (UTC when it has none). */
    public MigrationListService withEntityTimeZones(EntityTimeZonePort zones) {
        this.zones = Objects.requireNonNull(zones);
        return this;
    }

    /** Test seam: how answers are timed. */
    MigrationListService withNanoTime(LongSupplier nanoTime) {
        this.nanoTime = Objects.requireNonNull(nanoTime);
        return this;
    }

    // ------------------------------------------------------------------ upload

    /**
     * What an upload asks for.
     *
     * @param name         the list's name (the file's name by default)
     * @param format       how the list is read
     * @param settings     how fast and when
     * @param forceRefetch fetch a contract again even when it already has a migration case (audited)
     */
    public record Upload(String name, WorkListReaderPort.Format format, MigrationListSettings settings,
                         boolean forceRefetch) {
        public Upload {
            Objects.requireNonNull(format, "format");
            settings = settings == null ? MigrationListSettings.DEFAULT : settings;
        }
    }

    /**
     * What an upload found (also for a check that saves nothing).
     *
     * @param listId       the saved list; null for a check
     * @param rows         rows read (the header not counted)
     * @param toFetch      rows that will be fetched
     * @param otherEntity  rows for another entity, refused (LV-INT-047)
     * @param noContract   rows without a contract number, refused (LV-INT-049)
     * @param duplicates   rows repeating a contract number, kept once
     * @param preview      the first rows as read, for the admin to check the setting (IT only)
     */
    public record UploadResult(UUID listId, int rows, int toFetch, int otherEntity, int noContract, int duplicates,
                               List<WorkListReaderPort.Row> preview) {
        public static final int PREVIEW_ROWS = 5;
        @Override public String toString() {
            return "UploadResult[rows=" + rows + ", toFetch=" + toFetch + "]";
        }
    }

    /** 0304's set-up from an example, for a work list: what the file holds, so the admin picks the two fields. */
    public TriggerFileDiscoveryPort.Discovery discover(TenantId tenantId, IntegrationConnectionId connectionId,
                                                      byte[] example) {
        migrationSource(tenantId, connectionId);
        if (example == null || example.length == 0) throw new ValidationException(LvErrorCode.INT_050, "An example file is needed");
        if (example.length > WorkListReaderPort.MAX_LIST_BYTES) {
            throw new ValidationException(LvErrorCode.INT_050, "The work list is over the size limit");
        }
        return discovery.discover(example);
    }

    /**
     * Reads the list and sorts its rows; with {@code save} the list is stored RUNNING and audited (counts only).
     * A row for another entity or without a contract number is kept as REFUSED with its reason, so the
     * reconciliation still names every row.
     */
    public UploadResult upload(TenantId tenantId, IntegrationConnectionId connectionId, ActorId actor, Upload upload,
                               byte[] content, boolean save) {
        migrationSource(tenantId, connectionId);
        List<String> problems = upload.format().problems();
        if (!problems.isEmpty()) {
            throw new ValidationException(LvErrorCode.INT_050, "The work list's settings can't be used: " + String.join("; ", problems));
        }
        WorkListReaderPort.Reading reading = reader.read(upload.format(), content);
        if (reading.isRefused()) {
            throw new ValidationException(LvErrorCode.INT_050, "The work list can't be read at: " + reading.refusedAt());
        }
        Set<String> ours = entityIds(tenantId);
        Set<String> seen = new HashSet<>();
        List<MigrationListRepository.NewItem> items = new ArrayList<>();
        int otherEntity = 0, noContract = 0, duplicates = 0, toFetch = 0;
        for (WorkListReaderPort.Row row : reading.rows()) {
            String contract = row.contractNumber() == null ? null : row.contractNumber().strip();
            if (contract != null && contract.length() > MigrationListItem.MAX_CONTRACT_NUMBER) {
                throw new ValidationException(LvErrorCode.INT_050, "A contract number is longer than "
                        + MigrationListItem.MAX_CONTRACT_NUMBER + " characters (row " + row.number() + ")");
            }
            if (contract == null || contract.isEmpty()) {
                noContract++;
                items.add(new MigrationListRepository.NewItem(row.number(), null, MigrationList.ItemState.REFUSED,
                        LvErrorCode.INT_049.code()));
                continue;
            }
            if (!seen.add(contract)) {
                duplicates++;
                continue;
            }
            String entity = row.entityId() == null ? "" : row.entityId().strip().toLowerCase(Locale.ROOT);
            if (!ours.contains(entity)) {
                otherEntity++;
                items.add(new MigrationListRepository.NewItem(row.number(), contract, MigrationList.ItemState.REFUSED,
                        LvErrorCode.INT_047.code()));
                continue;
            }
            toFetch++;
            items.add(new MigrationListRepository.NewItem(row.number(), contract, MigrationList.ItemState.WAITING, null));
        }
        List<WorkListReaderPort.Row> preview = reading.rows().subList(0, Math.min(UploadResult.PREVIEW_ROWS, reading.rows().size()));
        if (!save) {
            return new UploadResult(null, reading.rows().size(), toFetch, otherEntity, noContract, duplicates, preview);
        }
        if (reading.rows().isEmpty()) throw new ValidationException(LvErrorCode.INT_050, "The work list has no rows");
        Instant now = Instant.now(clock);
        MigrationList list = new MigrationList(UUID.randomUUID(), tenantId, connectionId, upload.name(),
                toFetch == 0 ? MigrationList.State.DONE : MigrationList.State.RUNNING, upload.settings(),
                upload.forceRefetch(), duplicates, actor, now, now);
        lists.create(list, items);
        audit.recordSuccess(tenantId, actor, AuditAction.MIGRATION_LIST_UPLOADED, "MigrationList", list.id().toString(),
                CorrelationId.generate(), "Work list uploaded: rows=" + reading.rows().size()
                        + ",toFetch=" + toFetch + ",otherEntity=" + otherEntity + ",noContractNumber=" + noContract
                        + ",duplicates=" + duplicates + ",atATime=" + upload.settings().atATime() + ",window="
                        + upload.settings().windowStartText() + "-" + upload.settings().windowEndText() + ",slowSeconds="
                        + upload.settings().slowSeconds() + ",fetchAgainEvenIfMigrated=" + upload.forceRefetch());
        return new UploadResult(list.id(), reading.rows().size(), toFetch, otherEntity, noContract, duplicates, preview);
    }

    /** The entity's own IDs as a row may give them: its id or its short name, any case. */
    private Set<String> entityIds(TenantId tenantId) {
        Set<String> ids = new HashSet<>();
        ids.add(tenantId.value().toString().toLowerCase(Locale.ROOT));
        tenants.findById(tenantId).ifPresent(t -> {
            if (t.slug() != null && !t.slug().isBlank()) ids.add(t.slug().strip().toLowerCase(Locale.ROOT));
        });
        return ids;
    }

    /** The entity's polling source marked MIGRATION; anything else is refused. */
    private IntegrationConnection migrationSource(TenantId tenantId, IntegrationConnectionId connectionId) {
        IntegrationConnection connection = connections.get(tenantId, connectionId);
        if (!connection.pollingSource()
                || intakeTypes.of(tenantId, connectionId.value().toString()) != IntakeType.MIGRATION) {
            throw new AccessDeniedException(LvErrorCode.CFG_010,
                    "Work lists are for a polling source marked Migration");
        }
        return connection;
    }

    // ------------------------------------------------------------------ the lists

    /** A list and its counts. */
    public record ListView(MigrationList list, MigrationList.Counts counts) { }

    public List<ListView> lists(TenantId tenantId, IntegrationConnectionId connectionId) {
        migrationSourceOrPlain(tenantId, connectionId);
        return lists.lists(tenantId, connectionId).stream()
                .map(l -> new ListView(l, lists.counts(tenantId, l.id()))).toList();
    }

    public ListView get(TenantId tenantId, UUID listId) {
        MigrationList list = find(tenantId, listId);
        return new ListView(list, lists.counts(tenantId, listId));
    }

    /** The connection must be the entity's; its lists stay visible after it stops being a migration source. */
    private void migrationSourceOrPlain(TenantId tenantId, IntegrationConnectionId connectionId) {
        connections.get(tenantId, connectionId);
    }

    private MigrationList find(TenantId tenantId, UUID listId) {
        return lists.find(tenantId, listId).orElseThrow(() -> new NotFoundException("MigrationList", listId.toString()));
    }

    public ListView pause(TenantId tenantId, UUID listId, ActorId actor) {
        return change(tenantId, listId, actor, MigrationList.State.RUNNING, MigrationList.State.PAUSED,
                AuditAction.MIGRATION_LIST_PAUSED);
    }

    public ListView resume(TenantId tenantId, UUID listId, ActorId actor) {
        return change(tenantId, listId, actor, MigrationList.State.PAUSED, MigrationList.State.RUNNING,
                AuditAction.MIGRATION_LIST_RESUMED);
    }

    /** Stops the list for good: rows not reached stay WAITING and are never fetched; rows being fetched finish. */
    public ListView cancel(TenantId tenantId, UUID listId, ActorId actor) {
        MigrationList list = find(tenantId, listId);
        if (list.state().finished()) throw new ValidationException(LvErrorCode.CFG_001, "The list has already ended");
        return change(tenantId, listId, actor, list.state(), MigrationList.State.CANCELLED,
                AuditAction.MIGRATION_LIST_CANCELLED);
    }

    private ListView change(TenantId tenantId, UUID listId, ActorId actor, MigrationList.State from,
                            MigrationList.State to, AuditAction action) {
        MigrationList list = find(tenantId, listId);
        if (list.state() != from) {
            throw new ValidationException(LvErrorCode.CFG_001, "The list is " + list.state().name().toLowerCase(Locale.ROOT));
        }
        MigrationList changed = list.withState(to, Instant.now(clock));
        lists.saveState(changed);
        MigrationList.Counts counts = lists.counts(tenantId, listId);
        audit.recordSuccess(tenantId, actor, action, "MigrationList", listId.toString(), CorrelationId.generate(),
                "Work list " + to.name().toLowerCase(Locale.ROOT) + ": " + countsText(counts));
        return new ListView(changed, counts);
    }

    /**
     * The reconciliation as CSV: row, contract number, state, reason and case, every row of the list in file order.
     * Formula-safe (a value starting with =, +, - or @ is prefixed with '). IT only.
     */
    public String reconciliation(TenantId tenantId, UUID listId) {
        find(tenantId, listId);
        StringBuilder csv = new StringBuilder("row,contract_number,state,reason,case\r\n");
        for (MigrationListItem item : lists.items(tenantId, listId)) {
            csv.append(item.rowNumber()).append(',')
                    .append(cell(item.contractNumber())).append(',')
                    .append(item.state().name()).append(',')
                    .append(cell(item.lvCode())).append(',')
                    .append(item.packageId() == null ? "" : item.packageId().toString()).append("\r\n");
        }
        return csv.toString();
    }

    static String cell(String value) {
        if (value == null) return "";
        String v = value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) v = "'" + v;
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    static String countsText(MigrationList.Counts c) {
        return "rows=" + c.total() + ",fetched=" + c.fetched() + ",notFound=" + c.notFound() + ",skipped=" + c.skipped()
                + ",refused=" + c.refused() + ",failed=" + c.failed() + ",left=" + c.left();
    }

    // ------------------------------------------------------------------ the worker

    /**
     * One round of the worker (the app runs it every few seconds): rows whose lease ran out go back to waiting; then
     * each RUNNING list inside its window claims as many rows as its throttle leaves free and fetches them.
     *
     * @return how many rows were claimed
     */
    public int runOnce() {
        Instant now = Instant.now(clock);
        int released = lists.releaseExpired(now);
        if (released > 0) log.info("MIGRATION_ROWS_RELEASED count={}", released);
        if (gate.full()) return 0;
        int claimed = 0;
        for (MigrationList list : lists.running()) {
            try {
                claimed += round(list, now);
            } catch (RuntimeException e) {
                log.warn("MIGRATION_LIST_ROUND_FAILED listId={} exceptionType={}", list.id(), e.getClass().getSimpleName());
            }
        }
        return claimed;
    }

    private int round(MigrationList list, Instant now) {
        if (licence != null && licence.refusal(list.tenantId()).isPresent()) return 0;
        if (!list.settings().inWindow(now.atZone(zone(list.tenantId())).toLocalTime())) return 0;
        IntegrationConnection connection;
        try {
            connection = connections.get(list.tenantId(), list.connectionId());
        } catch (RuntimeException gone) {
            return 0;
        }
        if (!connection.enabled() || !connection.pollingSource()
                || intakeTypes.of(list.tenantId(), list.connectionId().value().toString()) != IntakeType.MIGRATION
                || !gate.sourceOpen(list.tenantId(), list.connectionId().value().toString())) {
            return 0;
        }
        if (lists.markDoneIfFinished(list.id(), now)) {
            finished(list);
            return 0;
        }
        MigrationThrottle throttle = throttles.computeIfAbsent(list.id(), id -> new MigrationThrottle(list.settings().atATime()));
        int free = gate.share(throttle.allowed()) - lists.fetching(list.id(), now);
        if (free <= 0) return 0;
        List<MigrationListItem> claimed = lists.claim(list.id(), free, now, now.plus(LEASE));
        for (MigrationListItem item : claimed) {
            executor.execute(() -> fetch(list, connection, throttle, item));
        }
        return claimed.size();
    }

    private ZoneId zone(TenantId tenantId) {
        return zones.effective(tenantId).orElse(ZoneOffset.UTC);
    }

    /** Fetches one claimed row and records how it ended. Never throws. */
    void fetch(MigrationList list, IntegrationConnection connection, MigrationThrottle throttle, MigrationListItem item) {
        try {
            if (!list.forceRefetch()) {
                Optional<PackageId> migrated = lists.migratedCase(list.tenantId(), item.contractNumber());
                if (migrated.isPresent()) {
                    end(list, item, MigrationList.ItemState.SKIPPED, LvErrorCode.INT_048.code(), migrated.get());
                    return;
                }
            }
            long started = nanoTime.getAsLong();
            Optional<PollingSourcePackage> found = source.findContract(connection, item.contractNumber());
            timed(list, throttle, started);
            if (found.isEmpty()) {
                end(list, item, MigrationList.ItemState.NOT_FOUND, LvErrorCode.INT_046.code(), null);
                return;
            }
            PollingIntakeService.TakenIn taken = polling.takeIn(connection, found.get());
            if (taken.duplicate()) {
                end(list, item, MigrationList.ItemState.FETCHED, LvErrorCode.INT_017.code(), null);
            } else if (taken.accepted()) {
                end(list, item, MigrationList.ItemState.FETCHED, null, taken.packageId());
            } else {
                failed(list, item, LvErrorCode.INT_023.code());
            }
        } catch (PollingSourceBusyException busy) {
            throttle.slowDown();
            Instant now = Instant.now(clock);
            lists.retryLater(item.id(), item.attempts(), null, now.plus(busy.retryAfter()), now);
            log.info("MIGRATION_SOURCE_BUSY listId={} itemId={} waitSeconds={}", list.id(), item.id(),
                    busy.retryAfter().toSeconds());
        } catch (RuntimeException e) {
            IntakeFailure failure = IntakeFailure.of(e);
            log.warn("MIGRATION_FETCH_FAILED listId={} itemId={} code={} exceptionType={}", list.id(), item.id(),
                    failure.code(), failure.exceptionType());
            failed(list, item, failure.lvCode().code());
        }
    }

    private void timed(MigrationList list, MigrationThrottle throttle, long started) {
        long millis = Duration.ofNanos(nanoTime.getAsLong() - started).toMillis();
        if (millis > list.settings().slowSeconds() * 1000L) throttle.slowDown();
        else throttle.quickAnswer();
    }

    /** A failure: tried again after 5 m, 15 m and 1 h; the fourth makes the row FAILED. */
    private void failed(MigrationList list, MigrationListItem item, String lvCode) {
        int attempts = item.attempts() + 1;
        Instant now = Instant.now(clock);
        Optional<Duration> again = MigrationList.retryAfter(attempts);
        if (again.isPresent()) {
            lists.retryLater(item.id(), attempts, lvCode, now.plus(again.get()), now);
        } else if (lists.fail(item.id(), attempts, lvCode, now)) {
            if (lists.markDoneIfFinished(list.id(), now)) finished(list);
        } else {
            log.warn("MIGRATION_ROW_LEASE_LOST listId={} itemId={}", list.id(), item.id());
        }
    }

    private void end(MigrationList list, MigrationListItem item, MigrationList.ItemState state, String lvCode,
                     PackageId packageId) {
        Instant now = Instant.now(clock);
        if (!lists.finish(item.id(), state, lvCode, packageId, now)) {
            log.warn("MIGRATION_ROW_LEASE_LOST listId={} itemId={}", list.id(), item.id());
            return;
        }
        if (lists.markDoneIfFinished(list.id(), now)) finished(list);
    }

    private void finished(MigrationList list) {
        throttles.remove(list.id());
        MigrationList.Counts counts = lists.counts(list.tenantId(), list.id());
        audit.recordSuccess(list.tenantId(), list.createdBy(), AuditAction.MIGRATION_LIST_FINISHED, "MigrationList",
                list.id().toString(), CorrelationId.generate(), "Work list done: " + countsText(counts));
        log.info("MIGRATION_LIST_DONE listId={} rows={} fetched={} notFound={} skipped={} refused={} failed={}",
                list.id(), counts.total(), counts.fetched(), counts.notFound(), counts.skipped(), counts.refused(),
                counts.failed());
    }
}
