package com.securedoc.platform.infrastructure.intake.migration;

import com.securedoc.platform.application.port.out.MigrationListRepository;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.intake.migration.MigrationList;
import com.securedoc.platform.domain.intake.migration.MigrationListItem;
import com.securedoc.platform.domain.intake.migration.MigrationListSettings;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Task 0308: tables migration_lists and migration_list_items (changelog 115). */
@Repository
public class JdbcMigrationListRepository implements MigrationListRepository {

    private static final String LIST_COLUMNS = """
            id, tenant_id, connection_id, name, state, at_a_time, window_start, window_end, slow_seconds, force_refetch,
            duplicate_rows, created_by, created_at, updated_at""";
    private static final String ITEM_COLUMNS = """
            id, list_id, tenant_id, row_number, contract_number, state, lv_code, package_id, attempts, next_attempt_at,
            lease_until, updated_at""";

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcMigrationListRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void create(MigrationList list, List<NewItem> items) {
        jdbc.update("""
                insert into migration_lists (id, tenant_id, connection_id, name, state, at_a_time, window_start, window_end,
                    slow_seconds, force_refetch, duplicate_rows, created_by, created_at, updated_at)
                values (:id, :tenant, :connection, :name, :state, :atATime, :windowStart, :windowEnd, :slow, :force,
                    :duplicates, :createdBy, :createdAt, :updatedAt)
                """, new MapSqlParameterSource("id", list.id())
                .addValue("tenant", list.tenantId().value())
                .addValue("connection", list.connectionId().value())
                .addValue("name", list.name())
                .addValue("state", list.state().name())
                .addValue("atATime", list.settings().atATime())
                .addValue("windowStart", list.settings().windowStartText())
                .addValue("windowEnd", list.settings().windowEndText())
                .addValue("slow", list.settings().slowSeconds())
                .addValue("force", list.forceRefetch())
                .addValue("duplicates", list.duplicateRows())
                .addValue("createdBy", list.createdBy().value())
                .addValue("createdAt", ts(list.createdAt()))
                .addValue("updatedAt", ts(list.updatedAt())));
        SqlParameterSource[] rows = items.stream().map(item -> new MapSqlParameterSource("id", UUID.randomUUID())
                .addValue("list", list.id())
                .addValue("tenant", list.tenantId().value())
                .addValue("row", item.rowNumber())
                .addValue("contract", item.contractNumber())
                .addValue("state", item.state().name())
                .addValue("code", item.lvCode())
                .addValue("at", ts(list.createdAt()))).toArray(SqlParameterSource[]::new);
        if (rows.length > 0) {
            jdbc.batchUpdate("""
                    insert into migration_list_items (id, list_id, tenant_id, row_number, contract_number, state, lv_code,
                        attempts, updated_at)
                    values (:id, :list, :tenant, :row, :contract, :state, :code, 0, :at)
                    """, rows);
        }
    }

    @Override
    public Optional<MigrationList> find(TenantId tenantId, UUID listId) {
        return jdbc.query("select " + LIST_COLUMNS + " from migration_lists where tenant_id = :tenant and id = :id",
                new MapSqlParameterSource("tenant", tenantId.value()).addValue("id", listId), JdbcMigrationListRepository::list)
                .stream().findFirst();
    }

    @Override
    public List<MigrationList> lists(TenantId tenantId, IntegrationConnectionId connectionId) {
        return jdbc.query("select " + LIST_COLUMNS + """
                 from migration_lists where tenant_id = :tenant and connection_id = :connection
                order by created_at desc, id
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("connection", connectionId.value()),
                JdbcMigrationListRepository::list);
    }

    @Override
    public List<MigrationList> running() {
        return jdbc.query("select " + LIST_COLUMNS + " from migration_lists where state = 'RUNNING' order by created_at, id",
                Map.of(), JdbcMigrationListRepository::list);
    }

    @Override
    public void saveState(MigrationList list) {
        jdbc.update("update migration_lists set state = :state, updated_at = :at where tenant_id = :tenant and id = :id",
                new MapSqlParameterSource("state", list.state().name()).addValue("at", ts(list.updatedAt()))
                        .addValue("tenant", list.tenantId().value()).addValue("id", list.id()));
    }

    @Override
    public MigrationList.Counts counts(TenantId tenantId, UUID listId) {
        return jdbc.query("""
                select count(*) total,
                       count(*) filter (where i.state = 'WAITING') waiting,
                       count(*) filter (where i.state = 'FETCHING') fetching,
                       count(*) filter (where i.state = 'FETCHED') fetched,
                       count(*) filter (where i.state = 'NOT_FOUND') not_found,
                       count(*) filter (where i.state = 'SKIPPED') skipped,
                       count(*) filter (where i.state = 'REFUSED') refused,
                       count(*) filter (where i.state = 'FAILED') failed,
                       (select l.duplicate_rows from migration_lists l where l.id = :id and l.tenant_id = :tenant) duplicates
                from migration_list_items i where i.tenant_id = :tenant and i.list_id = :id
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("id", listId),
                (rs, n) -> counts(rs)).stream().findFirst().orElse(MigrationList.Counts.NONE);
    }

    @Override
    public List<MigrationListItem> items(TenantId tenantId, UUID listId) {
        return jdbc.query("select " + ITEM_COLUMNS + """
                 from migration_list_items where tenant_id = :tenant and list_id = :id order by row_number, id
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("id", listId),
                JdbcMigrationListRepository::item);
    }

    @Override
    public int releaseExpired(Instant now) {
        return jdbc.update("""
                update migration_list_items set state = 'WAITING', lease_until = null, updated_at = :now
                where state = 'FETCHING' and lease_until < :now
                """, new MapSqlParameterSource("now", ts(now)));
    }

    @Override
    public int fetching(UUID listId, Instant now) {
        Integer n = jdbc.queryForObject("""
                select count(*) from migration_list_items where list_id = :id and state = 'FETCHING' and lease_until >= :now
                """, new MapSqlParameterSource("id", listId).addValue("now", ts(now)), Integer.class);
        return n == null ? 0 : n;
    }

    @Override
    public List<MigrationListItem> claim(UUID listId, int limit, Instant now, Instant leaseUntil) {
        if (limit < 1) return List.of();
        // A materialized CTE: "id in (select ... limit n for update skip locked)" may be run more than once by the
        // planner and claim more than n rows (MigrationListsPostgresTest caught it).
        return jdbc.query("""
                with picked as materialized (
                    select id from migration_list_items
                    where list_id = :id and state = 'WAITING' and (next_attempt_at is null or next_attempt_at <= :now)
                    order by row_number, id
                    limit :limit
                    for update skip locked)
                update migration_list_items i set state = 'FETCHING', lease_until = :lease, updated_at = :now
                from picked
                where i.id = picked.id and i.state = 'WAITING'
                returning i.*
                """, new MapSqlParameterSource("id", listId).addValue("limit", limit)
                .addValue("now", ts(now)).addValue("lease", ts(leaseUntil)), JdbcMigrationListRepository::item)
                .stream().sorted(java.util.Comparator.comparingInt(MigrationListItem::rowNumber)).toList();
    }

    @Override
    public boolean finish(UUID itemId, MigrationList.ItemState state, String lvCode, PackageId packageId, Instant now) {
        if (!state.isFinal()) throw new IllegalArgumentException("not a final state");
        return jdbc.update("""
                update migration_list_items set state = :state, lv_code = :code, package_id = :pkg, lease_until = null,
                    next_attempt_at = null, updated_at = :now
                where id = :id and state = 'FETCHING'
                """, new MapSqlParameterSource("state", state.name()).addValue("code", lvCode)
                .addValue("pkg", packageId == null ? null : packageId.value()).addValue("now", ts(now))
                .addValue("id", itemId)) == 1;
    }

    @Override
    public boolean fail(UUID itemId, int attempts, String lvCode, Instant now) {
        return jdbc.update("""
                update migration_list_items set state = 'FAILED', attempts = :attempts, lv_code = :code,
                    next_attempt_at = null, lease_until = null, updated_at = :now
                where id = :id and state = 'FETCHING'
                """, new MapSqlParameterSource("attempts", attempts).addValue("code", lvCode).addValue("now", ts(now))
                .addValue("id", itemId)) == 1;
    }

    @Override
    public boolean retryLater(UUID itemId, int attempts, String lvCode, Instant nextAttemptAt, Instant now) {
        return jdbc.update("""
                update migration_list_items set state = 'WAITING', attempts = :attempts, lv_code = :code,
                    next_attempt_at = :next, lease_until = null, updated_at = :now
                where id = :id and state = 'FETCHING'
                """, new MapSqlParameterSource("attempts", attempts).addValue("code", lvCode)
                .addValue("next", ts(nextAttemptAt)).addValue("now", ts(now)).addValue("id", itemId)) == 1;
    }

    @Override
    public Optional<PackageId> migratedCase(TenantId tenantId, String contractNumber) {
        if (contractNumber == null || contractNumber.isBlank()) return Optional.empty();
        return jdbc.queryForList("""
                select p.id from migration_list_items i
                join document_packages p on p.id = i.package_id and p.tenant_id = i.tenant_id
                where i.tenant_id = :tenant and i.contract_number = :contract and i.state = 'FETCHED'
                  and p.intake_type = 'MIGRATION' and p.status not in ('REJECTED', 'CANCELLED')
                order by p.created_at desc, p.id
                limit 1
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("contract", contractNumber),
                UUID.class).stream().findFirst().map(PackageId::of);
    }

    @Override
    public boolean markDoneIfFinished(UUID listId, Instant now) {
        return jdbc.update("""
                update migration_lists set state = 'DONE', updated_at = :now
                where id = :id and state = 'RUNNING'
                  and not exists (select 1 from migration_list_items i
                                  where i.list_id = :id and i.state in ('WAITING', 'FETCHING'))
                """, new MapSqlParameterSource("id", listId).addValue("now", ts(now))) == 1;
    }

    @Override
    public MigrationList.Counts finishedBetween(TenantId tenantId, Instant from, Instant to) {
        return jdbc.query("""
                select count(*) total,
                       count(*) filter (where i.state = 'WAITING') waiting,
                       count(*) filter (where i.state = 'FETCHING') fetching,
                       count(*) filter (where i.state = 'FETCHED' and i.updated_at >= :from and i.updated_at < :to) fetched,
                       count(*) filter (where i.state = 'NOT_FOUND' and i.updated_at >= :from and i.updated_at < :to) not_found,
                       count(*) filter (where i.state = 'SKIPPED' and i.updated_at >= :from and i.updated_at < :to) skipped,
                       count(*) filter (where i.state = 'REFUSED' and i.updated_at >= :from and i.updated_at < :to) refused,
                       count(*) filter (where i.state = 'FAILED' and i.updated_at >= :from and i.updated_at < :to) failed,
                       0 duplicates
                from migration_list_items i
                where i.tenant_id = :tenant
                  and (i.state in ('WAITING', 'FETCHING') or (i.updated_at >= :from and i.updated_at < :to))
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("from", ts(from)).addValue("to", ts(to)),
                (rs, n) -> counts(rs)).stream().findFirst().orElse(MigrationList.Counts.NONE);
    }

    private static MigrationList.Counts counts(ResultSet rs) throws SQLException {
        return new MigrationList.Counts(rs.getInt("total"), rs.getInt("waiting"), rs.getInt("fetching"),
                rs.getInt("fetched"), rs.getInt("not_found"), rs.getInt("skipped"), rs.getInt("refused"),
                rs.getInt("failed"), rs.getInt("duplicates"));
    }

    private static MigrationList list(ResultSet rs, int n) throws SQLException {
        return new MigrationList(rs.getObject("id", UUID.class), TenantId.of(rs.getObject("tenant_id", UUID.class)),
                IntegrationConnectionId.of(rs.getObject("connection_id", UUID.class)), rs.getString("name"),
                MigrationList.State.valueOf(rs.getString("state")),
                new MigrationListSettings(rs.getInt("at_a_time"),
                        MigrationListSettings.time(rs.getString("window_start"), "window_start"),
                        MigrationListSettings.time(rs.getString("window_end"), "window_end"), rs.getInt("slow_seconds")),
                rs.getBoolean("force_refetch"), rs.getInt("duplicate_rows"),
                ActorId.of(rs.getObject("created_by", UUID.class)), instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private static MigrationListItem item(ResultSet rs, int n) throws SQLException {
        UUID pkg = rs.getObject("package_id", UUID.class);
        return new MigrationListItem(rs.getObject("id", UUID.class), rs.getObject("list_id", UUID.class),
                TenantId.of(rs.getObject("tenant_id", UUID.class)), rs.getInt("row_number"), rs.getString("contract_number"),
                MigrationList.ItemState.valueOf(rs.getString("state")), rs.getString("lv_code"), pkg,
                rs.getInt("attempts"), instant(rs, "next_attempt_at"), instant(rs, "lease_until"), instant(rs, "updated_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    private static Timestamp ts(Instant at) {
        return at == null ? null : Timestamp.from(at);
    }
}
