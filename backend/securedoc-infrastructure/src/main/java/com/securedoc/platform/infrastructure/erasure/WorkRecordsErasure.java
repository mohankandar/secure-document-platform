package com.securedoc.platform.infrastructure.erasure;

import com.documentplatform.eraselog.EraseEntry;
import com.documentplatform.eraselog.EraseHandler;
import com.documentplatform.eraselog.EraseHandlerException;
import com.documentplatform.eraselog.EraseRequest;
import com.documentplatform.eraselog.ErasedBy;
import com.securedoc.platform.application.port.out.WorkRecordsPort;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Erases the records about the work once the entity's retention years have passed: never document content, which goes
 * within days by its own keep times. Two things are erased:
 * <ul>
 *   <li>a case's records, once its files went before the cutoff and nothing about it is open: the case, its documents,
 *   findings, deliveries, batches, incidents, report rows, and its audit and redaction rows older than the cutoff;</li>
 *   <li>an entity's audit rows and intake rows older than the cutoff, except those of a case still there.</li>
 * </ul>
 * A case whose files were never purged (one still waiting for IT, for example) is never due. The audit and redaction
 * rows are deleted under the database's own guard: the transaction sets {@value #ERASE_FLAG}, and each row must be older
 * than its entity's years. Ids and cutoffs only, in the log and in the audit rows. Doing it again is harmless.
 */
@Component
public class WorkRecordsErasure implements WorkRecordsPort {
    /** The setting the database's guard asks for before an audit or redaction row may go. Only this class sets it. */
    static final String ERASE_FLAG = "lexavault.records_erase";
    private static final String CASE_OPEN = "LV_ERASE_CASE_OPEN";

    /**
     * A case is due when its files went before the cutoff, nothing about it is still open, and no vault entry of it is
     * on legal hold or inside its own minimum keep time.
     */
    private static final String DUE_CASE = """
              from document_packages p
              join package_lifecycles pl on pl.package_id = p.id and pl.tenant_id = p.tenant_id
             where p.tenant_id = ?
               and pl.purged_at is not null and pl.purged_at < ?
               and p.updated_at < ?
               and not exists (select 1 from pipeline_jobs j
                                where j.package_id = p.id and j.tenant_id = p.tenant_id and j.status not in ('DONE', 'STOPPED'))
               and not exists (select 1 from processing_incidents i
                                where i.package_id = p.id and i.tenant_id = p.tenant_id and i.resolved_at is null)
               and not exists (select 1 from vault_entries v
                                where v.package_id = p.id and v.tenant_id = p.tenant_id
                                  and (v.legal_hold or v.registered_at > now() - make_interval(days => v.retention_min_days::int)))
            """;

    /** A case's rows, children first (the foreign keys refuse the other order). ? is the tenant, then the case. */
    private static final List<String> CASE_ROWS = List.of(
            """
            delete from access_requests a where a.tenant_id = ? and (
                a.vault_entry_id in (select v.id from vault_entries v where v.package_id = ?)
                or a.artifact_id in (select r.id from artifacts r join documents d on d.id = r.document_id where d.package_id = ?))
            """,
            "delete from vault_entries where tenant_id = ? and package_id = ?",
            "delete from derived_deliveries where tenant_id = ? and package_id = ?",
            "delete from document_export_records where tenant_id = ? and package_id = ?",
            "delete from package_export_records where tenant_id = ? and package_id = ?",
            "delete from delivery_submissions where tenant_id = ? and package_id = ?",
            "delete from processing_incidents where tenant_id = ? and package_id = ?",
            "delete from findings where tenant_id = ? and document_id in (select d.id from documents d where d.package_id = ?)",
            "delete from artifacts where tenant_id = ? and document_id in (select d.id from documents d where d.package_id = ?)",
            "delete from case_batch_files where tenant_id = ? and package_id = ?",
            "delete from case_batches where tenant_id = ? and package_id = ?",
            "delete from case_instructions where tenant_id = ? and package_id = ?",
            "delete from case_priorities where tenant_id = ? and package_id = ?",
            "delete from intake_observations where tenant_id = ? and package_id = ?",
            "delete from review_tasks where tenant_id = ? and package_id = ?",
            "delete from package_rejections where tenant_id = ? and package_id = ?",
            "delete from package_lifecycles where tenant_id = ? and package_id = ?",
            "delete from package_processing_intelligence_snapshots where tenant_id = ? and package_id = ?",
            "delete from pipeline_jobs where tenant_id = ? and package_id = ?",
            "delete from external_intakes where tenant_id = ? and package_id = ?",
            "delete from documents where tenant_id = ? and package_id = ?",
            "delete from document_packages where tenant_id = ? and id = ?",
            // The report rows last: deleting the case above marks them, and they go with it.
            "delete from reporting_package_events where tenant_id = ? and package_id = ?",
            "delete from reporting_package_dimensions where tenant_id = ? and package_id = ?",
            "delete from reporting_package_facts where tenant_id = ? and package_id = ?");

    /** A case's rows kept while younger than the cutoff (the guard's rule); ? is the tenant, the case, then the cutoff. */
    private static final String CASE_REDACTION_ROWS =
            "delete from document_redaction_records where tenant_id = ? and package_id = ? and created_at < ?";
    /** The audit rows name the case as text. */
    private static final String CASE_AUDIT_ROWS =
            "delete from audit_records where tenant_id = ? and case_id = ? and occurred_at < ?";

    /**
     * An entity's audit rows older than the cutoff, except those of a case still there: a case not yet due (one waiting
     * for IT, for example) keeps its whole history. Older rows carry no case: such a row stays while the id it names is
     * still a case, a document, a finding, a delivery, a job, a review, a file record, a vault entry, an incident or a
     * batch (fail closed; ids looked up by key, whatever entity). ? is the tenant, the cutoff, then the tenant.
     */
    private static final String OLD_AUDIT_ROWS = """
              from audit_records a where a.tenant_id = ? and a.occurred_at < ?
               and (a.case_id is null or a.case_id not in (select p.id::text from document_packages p where p.tenant_id = ?))
               and (a.case_id is not null or not exists (
                    select 1 from (select case when a.resource_id ~ '^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$'
                                               then a.resource_id::uuid end as id) named
                     where named.id is not null and (
                           exists (select 1 from document_packages x where x.id = named.id)
                        or exists (select 1 from documents x where x.id = named.id)
                        or exists (select 1 from findings x where x.id = named.id)
                        or exists (select 1 from derived_deliveries x where x.id = named.id)
                        or exists (select 1 from pipeline_jobs x where x.id = named.id)
                        or exists (select 1 from review_tasks x where x.id = named.id)
                        or exists (select 1 from artifacts x where x.id = named.id)
                        or exists (select 1 from vault_entries x where x.id = named.id)
                        or exists (select 1 from processing_incidents x where x.id = named.id)
                        or exists (select 1 from case_batches x where x.id = named.id))))
            """;
    /**
     * About this many rows of each kind go in one run: the run's cutoff for an entity's audit and intake rows is moved
     * back ({@link #batchCutoff}) until no kind has more older rows. So a first run (or years lowered from 30 to 1) never
     * holds one long transaction over millions of rows, and each erase-log entry takes every row before its own cutoff
     * at once: its verify after a restore sees only rows that came back. The next daily run goes on.
     */
    static final int ROWS_PER_RUN = 50_000;
    private static final List<String> AUDIT_ROWS = List.of("delete" + OLD_AUDIT_ROWS);
    /** The intake observations counted and erased are the ones no case still there owns. */
    private static final String OLD_OBSERVATIONS = """
              from intake_observations o where o.tenant_id = ? and o.updated_at < ?
               and (o.package_id is null or not exists (select 1 from document_packages p where p.id = o.package_id))
            """;
    private static final String OLD_REFUSALS = " from intake_refusals where tenant_id = ? and occurred_at < ?";
    private static final String OLD_POLLING_RUNS = " from polling_runs where tenant_id = ? and coalesce(completed_at, started_at) < ?";
    private static final List<String> INTAKE_ROWS = List.of("delete" + OLD_OBSERVATIONS, "delete" + OLD_REFUSALS,
            "delete" + OLD_POLLING_RUNS);
    /** A kind's older rows with their time, and whether its query asks for the tenant a second time (the audit rows). */
    private record TimedRows(String sql, boolean tenantTwice) {
        Object[] values(UUID tenant, Instant cutoff) {
            return tenantTwice ? new Object[]{tenant, cutoff, tenant} : new Object[]{tenant, cutoff};
        }
    }

    /** Each kind's older rows with their time, for {@link #batchCutoff}; the same rows the erasing takes. */
    private static final List<TimedRows> TIMED_ROWS = List.of(
            new TimedRows("select a.occurred_at as t" + OLD_AUDIT_ROWS, true),
            new TimedRows("select o.updated_at as t" + OLD_OBSERVATIONS, false),
            new TimedRows("select occurred_at as t" + OLD_REFUSALS, false),
            new TimedRows("select coalesce(completed_at, started_at) as t" + OLD_POLLING_RUNS, false));

    private final DataSource database;
    private final StoredFileErasure files;

    public WorkRecordsErasure(DataSource database, StoredFileErasure files) {
        this.database = Objects.requireNonNull(database);
        this.files = Objects.requireNonNull(files);
    }

    /** By the database's own clock and calendar, so the cutoff is never later than the guard allows. */
    @Override
    public Instant cutoff(int years) {
        return read(c -> {
            try (PreparedStatement ps = c.prepareStatement("select now() - make_interval(years => ?)")) {
                ps.setInt(1, years);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getTimestamp(1).toInstant();
                }
            }
        });
    }

    @Override
    public List<TenantId> entities() {
        return read(c -> {
            List<TenantId> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("select id from tenants order by id");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(TenantId.of(rs.getObject(1, UUID.class)));
            }
            return out;
        });
    }

    @Override
    public List<PackageId> dueCases(TenantId tenantId, Instant cutoff, int limit) {
        return read(c -> {
            List<PackageId> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("select p.id" + DUE_CASE + " order by pl.purged_at, p.id limit ?")) {
                bindDue(ps, tenantId.value(), cutoff);
                ps.setInt(4, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) out.add(PackageId.of(rs.getObject(1, UUID.class)));
                }
            }
            return out;
        });
    }

    /**
     * The cutoff for this run's audit and intake rows: the entity's cutoff, moved back to the time of the first row past
     * {@link #ROWS_PER_RUN} of any kind, so no kind has more rows before it. Rows that share one time are never split:
     * if the first row past the limit has the oldest time, the next time after it is taken.
     */
    @Override
    public Instant batchCutoff(TenantId tenantId, Instant cutoff) {
        UUID tenant = tenantId.value();
        return read(c -> {
            Instant upTo = cutoff;
            for (TimedRows timed : TIMED_ROWS) {
                String rows = timed.sql();
                Object[] values = timed.values(tenant, cutoff);
                Instant past = time(c, "select t from (" + rows + ") r order by t offset " + ROWS_PER_RUN + " limit 1", values);
                if (past == null) continue;
                Instant oldest = time(c, "select min(t) from (" + rows + ") r", values);
                if (!past.isAfter(oldest)) {
                    Object[] after = Arrays.copyOf(values, values.length + 1);
                    after[values.length] = past;
                    Instant next = time(c, "select min(t) from (" + rows + ") r where t > ?", after);
                    past = next == null ? cutoff : next;
                }
                if (past.isBefore(upTo)) upTo = past;
            }
            return upTo;
        });
    }

    private static Instant time(Connection c, String sql, Object... values) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) bind(ps, i + 1, values[i]);
            try (ResultSet rs = ps.executeQuery()) {
                Timestamp t = rs.next() ? rs.getTimestamp(1) : null;
                return t == null ? null : t.toInstant();
            }
        }
    }

    /** The intake rows counted are the ones the erasing takes: an observation of a case still there stays with it. */
    @Override
    public Due due(TenantId tenantId, Instant cutoff) {
        UUID tenant = tenantId.value();
        return read(c -> {
            long cases;
            try (PreparedStatement ps = c.prepareStatement("select count(*)" + DUE_CASE)) {
                bindDue(ps, tenant, cutoff);
                cases = single(ps);
            }
            long audit = count(c, "select count(*)" + OLD_AUDIT_ROWS, tenant, cutoff, tenant);
            long intake = intakeLeft(c, tenant, cutoff);
            return new Due(cases, audit, intake);
        });
    }

    /** Before anything is logged: an id of LexaVault's form and, for a case, a case that is still due (or already gone). */
    void check(EraseRequest request) {
        if (EraseRecord.CASE_RECORDS.equals(request.kind())) {
            EraseRecord.CaseBefore at = EraseRecord.CaseBefore.of(request);
            boolean open = read(c -> exists(c, request.entity(), at.caseId()) && !isDue(c, request.entity(), at));
            if (open) throw new EraseHandlerException(CASE_OPEN, "the case is not due: its files are kept or work is open");
        } else {
            EraseRecord.entityBefore(request);
        }
    }

    EraseHandler.Applied eraseCase(EraseEntry entry, EraseHandler.Context context) {
        EraseRequest request = entry.request();
        EraseRecord.CaseBefore at = EraseRecord.CaseBefore.of(request);
        return files.inTransaction(context, c -> {
            boolean there = exists(c, request.entity(), at.caseId());
            int removed = 0;
            for (String sql : CASE_ROWS) removed += delete(c, sql, request.entity(), at.caseId(), at.caseId());
            allowGuardedDelete(c);
            removed += delete(c, CASE_REDACTION_ROWS, request.entity(), at.caseId(), at.cutoff());
            removed += delete(c, CASE_AUDIT_ROWS, request.entity(), at.caseId().toString(), at.cutoff());
            audit(c, entry, "CaseRecords", at.caseId().toString(), at.cutoff());
            return there || removed > 0 ? EraseHandler.Applied.ERASED : EraseHandler.Applied.ALREADY_GONE;
        });
    }

    EraseHandler.Applied eraseBefore(EraseEntry entry, EraseHandler.Context context) {
        EraseRequest request = entry.request();
        Instant cutoff = EraseRecord.entityBefore(request);
        boolean auditRows = EraseRecord.AUDIT_BEFORE.equals(request.kind());
        return files.inTransaction(context, c -> {
            if (auditRows) allowGuardedDelete(c);
            int removed = 0;
            for (String sql : auditRows ? AUDIT_ROWS : INTAKE_ROWS) removed += delete(c, sql, request.entity(), cutoff, request.entity());
            audit(c, entry, auditRows ? "AuditRecords" : "IntakeRecords", request.entity().toString(), cutoff);
            return removed > 0 ? EraseHandler.Applied.ERASED : EraseHandler.Applied.ALREADY_GONE;
        });
    }

    /** After a restore: a case back from a backup is erased again here; rows back from a backup too. */
    EraseHandler.Verified verify(EraseEntry entry) {
        EraseRequest request = entry.request();
        if (EraseRecord.CASE_RECORDS.equals(request.kind())) {
            EraseRecord.CaseBefore at = EraseRecord.CaseBefore.of(request);
            boolean left = read(c -> exists(c, request.entity(), at.caseId())
                    || count(c, "select count(*) from audit_records where tenant_id = ? and case_id = ? and occurred_at < ?",
                    request.entity(), at.caseId().toString(), at.cutoff()) > 0);
            return left ? EraseHandler.Verified.READABLE : EraseHandler.Verified.GONE;
        }
        Instant cutoff = EraseRecord.entityBefore(request);
        boolean auditRows = EraseRecord.AUDIT_BEFORE.equals(request.kind());
        long left = read(c -> auditRows
                ? count(c, "select count(*)" + OLD_AUDIT_ROWS, request.entity(), cutoff, request.entity())
                : intakeLeft(c, request.entity(), cutoff));
        return left > 0 ? EraseHandler.Verified.READABLE : EraseHandler.Verified.GONE;
    }

    /** The intake rows older than the cutoff that the erasing takes: observations, refusals and polling runs. */
    private static long intakeLeft(Connection c, UUID tenant, Instant cutoff) throws SQLException {
        return count(c, "select count(*)" + OLD_OBSERVATIONS, tenant, cutoff)
                + count(c, "select count(*)" + OLD_REFUSALS, tenant, cutoff)
                + count(c, "select count(*)" + OLD_POLLING_RUNS, tenant, cutoff);
    }

    /** For this transaction only: the database's guard lets audit and redaction rows older than their years go. */
    private static void allowGuardedDelete(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("select set_config(?, 'on', true)")) {
            ps.setString(1, ERASE_FLAG);
            ps.execute();
        }
    }

    private static boolean isDue(Connection c, UUID tenant, EraseRecord.CaseBefore at) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("select count(*)" + DUE_CASE + " and p.id = ?")) {
            bindDue(ps, tenant, at.cutoff());
            ps.setObject(4, at.caseId());
            return single(ps) > 0;
        }
    }

    private static boolean exists(Connection c, UUID tenant, UUID caseId) throws SQLException {
        return count(c, "select count(*) from document_packages where tenant_id = ? and id = ?", tenant, caseId) > 0;
    }

    private static void bindDue(PreparedStatement ps, UUID tenant, Instant cutoff) throws SQLException {
        ps.setObject(1, tenant);
        ps.setTimestamp(2, Timestamp.from(cutoff));
        ps.setTimestamp(3, Timestamp.from(cutoff));
    }

    private static int delete(Connection c, String sql, Object... values) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int needed = ps.getParameterMetaData().getParameterCount();
            for (int i = 0; i < needed; i++) bind(ps, i + 1, values[i]);
            return ps.executeUpdate();
        }
    }

    private static long count(Connection c, String sql, Object... values) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) bind(ps, i + 1, values[i]);
            return single(ps);
        }
    }

    private static void bind(PreparedStatement ps, int index, Object value) throws SQLException {
        if (value instanceof Instant at) ps.setTimestamp(index, Timestamp.from(at));
        else ps.setObject(index, value);
    }

    private static long single(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** The erasure's own audit row, under the log's id, so a replay writes it once. Ids, kind, rule and cutoff only. */
    private static void audit(Connection c, EraseEntry entry, String resourceType, String resourceId, Instant cutoff)
            throws SQLException {
        EraseRequest request = entry.request();
        UUID id = UUID.fromString(request.auditId());
        boolean person = request.by().type() == ErasedBy.Type.PERSON;
        try (PreparedStatement insert = c.prepareStatement("""
                insert into audit_records (id, tenant_id, actor_id, action, resource_type, resource_id, outcome,
                        correlation_id, detail, occurred_at, created_at)
                select ?, t.id, ?, ?, ?, ?, 'SUCCESS', ?, ?, ?, ?
                  from tenants t where t.id = ?
                on conflict (id) do nothing
                """)) {
            insert.setObject(1, id);
            insert.setObject(2, person ? UUID.fromString(request.by().id()) : new UUID(0, 0));
            insert.setString(3, AuditAction.RECORDS_ERASED.name());
            insert.setString(4, resourceType);
            insert.setString(5, resourceId);
            insert.setObject(6, id);
            insert.setString(7, "Erased: kind=" + request.kind() + (person ? "" : ", rule=" + request.by().id())
                    + ", before=" + cutoff + ", eraseLogEntry=" + entry.seq());
            insert.setTimestamp(8, Timestamp.from(request.erasedAt()));
            insert.setTimestamp(9, Timestamp.from(Instant.now()));
            insert.setObject(10, request.entity());
            insert.executeUpdate();
        }
    }

    private <T> T read(StoredFileErasure.Work<T> work) {
        return StoredFileErasure.guarded(() -> {
            try (Connection c = database.getConnection()) {
                return work.on(c);
            }
        });
    }
}
