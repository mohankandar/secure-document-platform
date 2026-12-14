package com.securedoc.platform.application.intake.migration;

import com.securedoc.platform.application.exception.AccessDeniedException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.IntakeGate;
import com.securedoc.platform.application.intake.polling.PollingIntakeService;
import com.securedoc.platform.application.intake.polling.PollingSourceBusyException;
import com.securedoc.platform.application.intake.polling.PollingSourceDocument;
import com.securedoc.platform.application.intake.polling.PollingSourceException;
import com.securedoc.platform.application.intake.polling.PollingSourcePackage;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileDiscoveryPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.application.port.out.MigrationListRepository;
import com.securedoc.platform.application.port.out.PollingSourcePort;
import com.securedoc.platform.application.port.out.SourceIntakeTypes;
import com.securedoc.platform.application.port.out.TenantRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.intake.IntakeType;
import com.securedoc.platform.domain.intake.migration.MigrationList;
import com.securedoc.platform.domain.intake.migration.MigrationList.ItemState;
import com.securedoc.platform.domain.intake.migration.MigrationListItem;
import com.securedoc.platform.domain.intake.migration.MigrationListSettings;
import com.securedoc.platform.domain.integration.*;
import com.securedoc.platform.domain.tenant.Tenant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Task 0308: the work-list service. Upload sorts the rows (another entity's, without a contract number, repeated); the
 * worker fetches inside the window, at most "at a time" at once, backs off when the source is busy or slow, tries a
 * failure again after 5 m, 15 m and 1 h, skips a contract already migrated, and the list ends DONE with every row
 * reconciled. Made-up contract numbers; a contract number never reaches the audit or the log.
 */
class MigrationListServiceTest {

    private final TenantId tenant = TenantId.generate();
    private final ActorId admin = ActorId.generate();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-09T21:00:00Z"));
    private final FakeLists lists = new FakeLists();
    private final IntegrationConnectionService connections = mock(IntegrationConnectionService.class);
    private final TenantRepository tenants = mock(TenantRepository.class);
    private final PollingSourcePort source = mock(PollingSourcePort.class);
    private final PollingIntakeService polling = mock(PollingIntakeService.class);
    private final AuditService audit = mock(AuditService.class);
    private final TriggerFileDiscoveryPort discovery = mock(TriggerFileDiscoveryPort.class);
    private final Map<String, IntakeType> types = new HashMap<>();
    private final AtomicLong nanos = new AtomicLong();
    private IntegrationConnection connection;
    private MigrationListService service;

    /** A CSV list read by a tiny reader: "contract,entity" lines. */
    private final WorkListReaderPort reader = (format, content) -> {
        List<WorkListReaderPort.Row> rows = new ArrayList<>();
        String[] lines = new String(content, StandardCharsets.UTF_8).split("\n");
        for (String line : lines) {
            String[] cells = (line + ",x").split(",", -1);
            rows.add(new WorkListReaderPort.Row(rows.size() + 1, cells[0].isBlank() ? null : cells[0], cells[1]));
        }
        return new WorkListReaderPort.Reading(rows, null);
    };

    private final SourceIntakeTypes intakeTypes = new SourceIntakeTypes() {
        @Override public IntakeType of(TenantId t, String key) { return types.getOrDefault(key, IntakeType.LIVE); }
        @Override public boolean set(TenantId t, String key, IntakeType type, ActorId by) { return false; }
    };

    @BeforeEach
    void setUp() {
        connection = IntegrationConnection.create(tenant, "Old system", null,
                IntegrationPurpose.INGESTION_SOURCE, IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API,
                IntegrationAuthenticationType.NONE, null, "https://old.example.test", null, null,
                30, 0, 24, 10, 10_000_000L, 100,
                IntegrationPollingScheduleType.INTERVAL, 60, null, null, 10,
                IntegrationAcknowledgementMode.SOURCE_PICKUP_ACK, true, Instant.parse("2026-12-01T00:00:00Z"));
        when(connections.get(tenant, connection.id())).thenReturn(connection);
        types.put(connection.id().value().toString(), IntakeType.MIGRATION);
        Tenant north = mock(Tenant.class);
        when(north.slug()).thenReturn("north");
        when(tenants.findById(tenant)).thenReturn(Optional.of(north));
        service = new MigrationListService(lists, connections, intakeTypes, tenants, reader, discovery, source, polling,
                audit, clock).withNanoTime(nanos::get);
        // Fetches run at once unless held, to see rows in flight.
        service.withExecutor(task -> {
            if (lists.holdFetches) lists.held.add(task);
            else task.run();
        });
    }

    private static WorkListReaderPort.Format csv() {
        return new WorkListReaderPort.Format(TriggerFileRule.Format.DELIMITED,
                new TriggerFileRule.Layout(",", false, null, null), null, "column 1", "column 2");
    }

    private MigrationListService.UploadResult upload(String content, MigrationListSettings settings, boolean force) {
        return service.upload(tenant, connection.id(), admin, new MigrationListService.Upload("night.csv", csv(), settings,
                force), content.getBytes(StandardCharsets.UTF_8), true);
    }

    private static PollingSourcePackage pkg(String contract) {
        return new PollingSourcePackage("OLD-" + contract, "1", false, Map.of("contractNumber", contract), Map.of(),
                List.of(new PollingSourceDocument("D-1", "a.pdf", "a".repeat(64))));
    }

    private MigrationList.Counts counts(UUID list) { return lists.counts(tenant, list); }

    private ItemState state(UUID list, String contract) {
        return lists.rows.values().stream().filter(r -> r.listId().equals(list) && contract.equals(r.contractNumber()))
                .findFirst().orElseThrow().state();
    }

    @Test
    void uploadSortsTheRowsAndAuditsCountsOnly() {
        String content = "C-1,north\nC-2," + tenant.value() + "\nC-1,north\n,north\nC-3,south\nC-4,NORTH ";
        MigrationListService.UploadResult check = service.upload(tenant, connection.id(), admin,
                new MigrationListService.Upload("night.csv", csv(), null, false), content.getBytes(StandardCharsets.UTF_8), false);
        assertNull(check.listId());
        assertEquals(List.of(6, 3, 1, 1, 1), List.of(check.rows(), check.toFetch(), check.otherEntity(), check.noContract(),
                check.duplicates()));
        assertEquals(5, check.preview().size());
        assertTrue(lists.lists.isEmpty(), "a check saves nothing");
        verifyNoInteractions(audit);

        MigrationListService.UploadResult saved = upload(content, null, false);
        MigrationList list = lists.lists.get(saved.listId());
        assertEquals(MigrationList.State.RUNNING, list.state());
        assertEquals(MigrationListSettings.DEFAULT, list.settings());
        MigrationList.Counts c = counts(saved.listId());
        assertEquals(new MigrationList.Counts(5, 3, 0, 0, 0, 0, 2, 0, 1), c);
        assertTrue(c.reconciles());
        assertEquals(LvErrorCode.INT_047.code(), lists.row(saved.listId(), "C-3").lvCode());
        assertEquals(LvErrorCode.INT_049.code(), lists.rows.values().stream()
                .filter(r -> r.contractNumber() == null).findFirst().orElseThrow().lvCode());

        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(audit).recordSuccess(eq(tenant), eq(admin), eq(AuditAction.MIGRATION_LIST_UPLOADED), eq("MigrationList"),
                eq(saved.listId().toString()), any(), detail.capture());
        assertTrue(detail.getValue().contains("rows=6,toFetch=3,otherEntity=1,noContractNumber=1,duplicates=1"), detail.getValue());
        assertFalse(detail.getValue().contains("C-"), "never a contract number");
    }

    @Test
    void onlyAMigrationSourceTakesAListAndAnUnreadableListIsRefused() {
        types.put(connection.id().value().toString(), IntakeType.LIVE);
        AccessDeniedException live = assertThrows(AccessDeniedException.class, () -> upload("C-1,north", null, false));
        assertEquals(LvErrorCode.CFG_010, live.lvCode());
        types.put(connection.id().value().toString(), IntakeType.MIGRATION);

        MigrationListService refusing = new MigrationListService(lists, connections, intakeTypes, tenants,
                (f, c) -> WorkListReaderPort.Reading.refused("file"), discovery, source, polling, audit, clock);
        ValidationException unreadable = assertThrows(ValidationException.class, () -> refusing.upload(tenant,
                connection.id(), admin, new MigrationListService.Upload(null, csv(), null, false), new byte[] {1}, true));
        assertEquals(LvErrorCode.INT_050, unreadable.lvCode());
        ValidationException noFields = assertThrows(ValidationException.class, () -> service.upload(tenant,
                connection.id(), admin, new MigrationListService.Upload(null, new WorkListReaderPort.Format(
                        TriggerFileRule.Format.DELIMITED, null, null, null, null), null, false), new byte[] {1}, true));
        assertEquals(LvErrorCode.INT_050, noFields.lvCode());
        assertTrue(lists.lists.isEmpty());
    }

    @Test
    void theWorkerFetchesInsideTheWindowAtMostAtATimeAndEndsDone() {
        UUID list = upload("C-1,north\nC-2,north\nC-3,north\nC-4,south", null, false).listId();
        PackageId made = PackageId.generate();
        when(source.findContract(connection, "C-1")).thenReturn(Optional.of(pkg("C-1")));
        when(source.findContract(connection, "C-2")).thenReturn(Optional.empty());
        when(source.findContract(connection, "C-3")).thenReturn(Optional.of(pkg("C-3")));
        when(polling.takeIn(eq(connection), any())).thenReturn(new PollingIntakeService.TakenIn(made, true, false));

        clock.set(Instant.parse("2026-12-09T12:00:00Z"));
        assertEquals(0, service.runOnce(), "outside 20:00-06:00 nothing is fetched");
        verifyNoInteractions(source);

        clock.set(Instant.parse("2026-12-09T21:00:00Z"));
        lists.holdFetches = true;
        assertEquals(2, service.runOnce(), "two at a time");
        assertEquals(0, service.runOnce(), "both still in flight");
        lists.holdFetches = false;
        lists.runHeld();
        assertEquals(1, service.runOnce());

        assertEquals(ItemState.FETCHED, state(list, "C-1"));
        assertEquals(made.value(), lists.row(list, "C-1").packageId());
        assertEquals(ItemState.NOT_FOUND, state(list, "C-2"));
        assertEquals(LvErrorCode.INT_046.code(), lists.row(list, "C-2").lvCode());
        assertEquals(ItemState.FETCHED, state(list, "C-3"));
        assertEquals(MigrationList.State.DONE, lists.lists.get(list).state());
        MigrationList.Counts end = counts(list);
        assertEquals(0, end.left());
        assertTrue(end.reconciles());
        verify(audit).recordSuccess(eq(tenant), eq(admin), eq(AuditAction.MIGRATION_LIST_FINISHED), eq("MigrationList"),
                eq(list.toString()), any(), eq("Work list done: rows=4,fetched=2,notFound=1,skipped=0,refused=1,failed=0,left=0"));
        verify(source, never()).findContract(connection, "C-4");
    }

    @Test
    void theWindowIsTheEntitysOwnTime() {
        upload("C-1,north", null, false);
        when(source.findContract(connection, "C-1")).thenReturn(Optional.empty());
        // 21:00 UTC is 16:00 in New York: outside 20:00-06:00 there.
        service.withEntityTimeZones(t -> Optional.of(ZoneId.of("America/New_York")));
        assertEquals(0, service.runOnce());
        clock.set(Instant.parse("2026-12-10T02:00:00Z"));
        assertEquals(1, service.runOnce());
    }

    @Test
    void aContractAlreadyMigratedIsSkippedUnlessFetchAgainIsTicked() {
        UUID first = upload("C-1,north", null, false).listId();
        PackageId made = PackageId.generate();
        when(source.findContract(connection, "C-1")).thenReturn(Optional.of(pkg("C-1")));
        when(polling.takeIn(eq(connection), any())).thenReturn(new PollingIntakeService.TakenIn(made, true, false));
        service.runOnce();
        assertEquals(ItemState.FETCHED, state(first, "C-1"));
        lists.migrated.put("C-1", made);

        UUID second = upload("C-1,north", null, false).listId();
        service.runOnce();
        assertEquals(ItemState.SKIPPED, state(second, "C-1"));
        assertEquals(LvErrorCode.INT_048.code(), lists.row(second, "C-1").lvCode());
        assertEquals(made.value(), lists.row(second, "C-1").packageId());
        verify(source, times(1)).findContract(connection, "C-1");

        UUID forced = upload("C-1,north", null, true).listId();
        when(polling.takeIn(eq(connection), any())).thenReturn(new PollingIntakeService.TakenIn(null, true, true));
        service.runOnce();
        assertEquals(ItemState.FETCHED, state(forced, "C-1"));
        assertEquals(LvErrorCode.INT_017.code(), lists.row(forced, "C-1").lvCode(), "every file was received before");
        verify(source, times(2)).findContract(connection, "C-1");
    }

    @Test
    void aBusySourceIsWaitedForAndAskedForLessWithoutCountingAFailure() {
        UUID list = upload("C-1,north\nC-2,north\nC-3,north\nC-4,north", null, false).listId();
        when(source.findContract(eq(connection), anyString()))
                .thenThrow(new PollingSourceBusyException(Duration.ofSeconds(120)));
        assertEquals(2, service.runOnce());
        MigrationListItem waiting = lists.row(list, "C-1");
        assertEquals(ItemState.WAITING, waiting.state());
        assertEquals(0, waiting.attempts(), "busy is not a failure");
        assertEquals(clock.instant().plusSeconds(120), waiting.nextAttemptAt());

        reset(source);
        when(source.findContract(eq(connection), anyString())).thenReturn(Optional.empty());
        assertEquals(1, service.runOnce(), "halved twice from two: one at a time");
        clock.advance(Duration.ofSeconds(121));
        lists.holdFetches = true;
        assertEquals(1, service.runOnce(), "still one at a time after the wait");
        lists.holdFetches = false;
        lists.runHeld();
    }

    @Test
    void aSlowAnswerHalvesAndTwentyQuickAnswersGrowBackByOne() {
        StringBuilder rows = new StringBuilder();
        for (int i = 1; i <= 30; i++) rows.append("C-").append(i).append(",north\n");
        upload(rows.toString(), new MigrationListSettings(2, LocalTime.of(20, 0), LocalTime.of(6, 0), 10), false);
        when(source.findContract(eq(connection), anyString())).thenAnswer(i -> {
            nanos.addAndGet(Duration.ofSeconds(11).toNanos());
            return Optional.empty();
        });
        assertEquals(2, service.runOnce());
        reset(source);
        when(source.findContract(eq(connection), anyString())).thenReturn(Optional.empty());
        for (int i = 0; i < 20; i++) assertEquals(1, service.runOnce(), "one at a time after a slow answer, round " + i);
        lists.holdFetches = true;
        assertEquals(2, service.runOnce(), "back to two after 20 quick answers");
        lists.holdFetches = false;
        lists.runHeld();
    }

    @Test
    void aFailureIsTriedAgainAfterFiveFifteenAndSixtyMinutesThenFails() {
        UUID list = upload("C-1,north", null, false).listId();
        when(source.findContract(connection, "C-1")).thenThrow(new PollingSourceException("POLL_SOURCE_UNAVAILABLE", "down"));
        for (Duration wait : List.of(Duration.ofMinutes(5), Duration.ofMinutes(15), Duration.ofHours(1))) {
            assertEquals(1, service.runOnce());
            MigrationListItem row = lists.row(list, "C-1");
            assertEquals(ItemState.WAITING, row.state());
            assertEquals(clock.instant().plus(wait), row.nextAttemptAt());
            assertEquals(LvErrorCode.INT_040.code(), row.lvCode());
            assertEquals(0, service.runOnce(), "not before its next try");
            clock.advance(wait);
        }
        assertEquals(1, service.runOnce());
        assertEquals(ItemState.FAILED, state(list, "C-1"));
        assertEquals(4, lists.row(list, "C-1").attempts());
        assertEquals(MigrationList.State.DONE, lists.lists.get(list).state());
    }

    @Test
    void pauseResumeCancelAreAuditedAndAPausedOrCancelledListIsNotFetched() {
        UUID list = upload("C-1,north\nC-2,north\nC-3,north", null, false).listId();
        when(source.findContract(eq(connection), anyString())).thenReturn(Optional.empty());
        service.pause(tenant, list, admin);
        assertEquals(0, service.runOnce());
        assertThrows(ValidationException.class, () -> service.pause(tenant, list, admin));
        service.resume(tenant, list, admin);
        lists.holdFetches = true;
        assertEquals(2, service.runOnce());
        service.cancel(tenant, list, admin);
        lists.holdFetches = false;
        lists.runHeld();
        assertEquals(0, service.runOnce());
        assertEquals(ItemState.WAITING, state(list, "C-3"), "a row not reached stays waiting");
        assertEquals(MigrationList.State.CANCELLED, lists.lists.get(list).state());
        assertThrows(ValidationException.class, () -> service.cancel(tenant, list, admin));
        for (AuditAction action : List.of(AuditAction.MIGRATION_LIST_PAUSED, AuditAction.MIGRATION_LIST_RESUMED,
                AuditAction.MIGRATION_LIST_CANCELLED)) {
            verify(audit).recordSuccess(eq(tenant), eq(admin), eq(action), eq("MigrationList"), eq(list.toString()), any(), anyString());
        }
    }

    @Test
    void nothingIsFetchedWhileTheLicenceRefusesOrAtTheSafetyStop() {
        upload("C-1,north", null, false);
        var licence = mock(com.securedoc.platform.application.licensing.IntakeLicence.class);
        when(licence.refusal(tenant)).thenReturn(Optional.of(
                mock(com.securedoc.platform.application.licensing.LicenseEnforcementException.class)));
        service.withLicence(licence);
        assertEquals(0, service.runOnce());
        when(licence.refusal(tenant)).thenReturn(Optional.empty());
        service.withGate(new IntakeGate() {
            @Override public int slowdown() { return 1; }
            @Override public boolean full() { return true; }
            @Override public int retryAfterSeconds() { return 60; }
        });
        assertEquals(0, service.runOnce());
        verifyNoInteractions(source);
    }

    @Test
    void theReconciliationNamesEveryRowAndIsFormulaSafe() {
        UUID list = upload("=HYPERLINK(1),north\nC-2,south\n\"q\",north", null, false).listId();
        String csv = service.reconciliation(tenant, list);
        assertEquals("row,contract_number,state,reason,case\r\n"
                + "1,'=HYPERLINK(1),WAITING,,\r\n"
                + "2,C-2,REFUSED,LV-INT-047,\r\n"
                + "3,\"\"\"q\"\"\",WAITING,,\r\n", csv);
        assertEquals("'+1", MigrationListService.cell("+1"));
        assertEquals("\"a,b\"", MigrationListService.cell("a,b"));
    }

    // ------------------------------------------------------------------ fakes

    static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant now) { this.now = now; }
        void set(Instant at) { now = at; }
        void advance(Duration d) { now = now.plus(d); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    /** An in-memory store with the same rules as the table; fetches can be held to see rows in flight. */
    final class FakeLists implements MigrationListRepository {
        final Map<UUID, MigrationList> lists = new LinkedHashMap<>();
        final Map<UUID, MigrationListItem> rows = new LinkedHashMap<>();
        final Map<String, PackageId> migrated = new HashMap<>();
        boolean holdFetches;
        final List<Runnable> held = new ArrayList<>();

        FakeLists() { }

        void runHeld() {
            List<Runnable> now = new ArrayList<>(held);
            held.clear();
            now.forEach(Runnable::run);
        }

        MigrationListItem row(UUID list, String contract) {
            return rows.values().stream().filter(r -> r.listId().equals(list) && contract.equals(r.contractNumber()))
                    .findFirst().orElseThrow();
        }

        private void put(MigrationListItem r, ItemState state, String code, UUID pkg, int attempts, Instant next,
                         Instant lease, Instant at) {
            rows.put(r.id(), new MigrationListItem(r.id(), r.listId(), r.tenantId(), r.rowNumber(), r.contractNumber(),
                    state, code, pkg, attempts, next, lease, at));
        }

        @Override public void create(MigrationList list, List<NewItem> items) {
            lists.put(list.id(), list);
            for (NewItem i : items) {
                UUID id = UUID.randomUUID();
                rows.put(id, new MigrationListItem(id, list.id(), list.tenantId(), i.rowNumber(), i.contractNumber(),
                        i.state(), i.lvCode(), null, 0, null, null, list.createdAt()));
            }
        }
        @Override public Optional<MigrationList> find(TenantId t, UUID id) {
            return Optional.ofNullable(lists.get(id)).filter(l -> l.tenantId().equals(t));
        }
        @Override public List<MigrationList> lists(TenantId t, IntegrationConnectionId c) {
            return lists.values().stream().filter(l -> l.tenantId().equals(t) && l.connectionId().equals(c)).toList();
        }
        @Override public List<MigrationList> running() {
            return lists.values().stream().filter(l -> l.state() == MigrationList.State.RUNNING).toList();
        }
        @Override public void saveState(MigrationList list) { lists.put(list.id(), list); }
        @Override public MigrationList.Counts counts(TenantId t, UUID id) {
            List<MigrationListItem> of = rows.values().stream().filter(r -> r.listId().equals(id)).toList();
            java.util.function.Function<ItemState, Integer> n = s -> (int) of.stream().filter(r -> r.state() == s).count();
            return new MigrationList.Counts(of.size(), n.apply(ItemState.WAITING), n.apply(ItemState.FETCHING),
                    n.apply(ItemState.FETCHED), n.apply(ItemState.NOT_FOUND), n.apply(ItemState.SKIPPED),
                    n.apply(ItemState.REFUSED), n.apply(ItemState.FAILED), lists.get(id).duplicateRows());
        }
        @Override public List<MigrationListItem> items(TenantId t, UUID id) {
            return rows.values().stream().filter(r -> r.listId().equals(id))
                    .sorted(Comparator.comparingInt(MigrationListItem::rowNumber)).toList();
        }
        @Override public int releaseExpired(Instant now) {
            int n = 0;
            for (MigrationListItem r : List.copyOf(rows.values())) {
                if (r.state() == ItemState.FETCHING && r.leaseUntil().isBefore(now)) {
                    put(r, ItemState.WAITING, r.lvCode(), r.packageId(), r.attempts(), r.nextAttemptAt(), null, now);
                    n++;
                }
            }
            return n;
        }
        @Override public int fetching(UUID id, Instant now) {
            return (int) rows.values().stream().filter(r -> r.listId().equals(id) && r.state() == ItemState.FETCHING).count();
        }
        @Override public List<MigrationListItem> claim(UUID id, int limit, Instant now, Instant lease) {
            List<MigrationListItem> due = rows.values().stream().filter(r -> r.listId().equals(id)
                            && r.state() == ItemState.WAITING && (r.nextAttemptAt() == null || !r.nextAttemptAt().isAfter(now)))
                    .sorted(Comparator.comparingInt(MigrationListItem::rowNumber)).limit(limit).toList();
            List<MigrationListItem> out = new ArrayList<>();
            for (MigrationListItem r : due) {
                put(r, ItemState.FETCHING, r.lvCode(), r.packageId(), r.attempts(), r.nextAttemptAt(), lease, now);
                out.add(rows.get(r.id()));
            }
            return out;
        }
        @Override public boolean finish(UUID id, ItemState state, String code, PackageId pkg, Instant now) {
            MigrationListItem r = rows.get(id);
            if (r.state() != ItemState.FETCHING) return false;
            put(r, state, code, pkg == null ? null : pkg.value(), r.attempts(), null, null, now);
            return true;
        }
        @Override public boolean fail(UUID id, int attempts, String code, Instant now) {
            MigrationListItem r = rows.get(id);
            if (r.state() != ItemState.FETCHING) return false;
            put(r, ItemState.FAILED, code, r.packageId(), attempts, null, null, now);
            return true;
        }
        @Override public boolean retryLater(UUID id, int attempts, String code, Instant next, Instant now) {
            MigrationListItem r = rows.get(id);
            if (r.state() != ItemState.FETCHING) return false;
            put(r, ItemState.WAITING, code, r.packageId(), attempts, next, null, now);
            return true;
        }
        @Override public Optional<PackageId> migratedCase(TenantId t, String contract) {
            return Optional.ofNullable(migrated.get(contract));
        }
        @Override public boolean markDoneIfFinished(UUID id, Instant now) {
            MigrationList l = lists.get(id);
            if (l.state() != MigrationList.State.RUNNING) return false;
            if (rows.values().stream().anyMatch(r -> r.listId().equals(id) && !r.state().isFinal())) return false;
            lists.put(id, l.withState(MigrationList.State.DONE, now));
            return true;
        }
        @Override public MigrationList.Counts finishedBetween(TenantId t, Instant from, Instant to) {
            return MigrationList.Counts.NONE;
        }
    }

}
