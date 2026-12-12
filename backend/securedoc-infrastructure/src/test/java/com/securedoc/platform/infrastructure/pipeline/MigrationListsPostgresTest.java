package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.application.port.out.MigrationListRepository.NewItem;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.intake.migration.MigrationList;
import com.securedoc.platform.domain.intake.migration.MigrationList.ItemState;
import com.securedoc.platform.domain.intake.migration.MigrationListItem;
import com.securedoc.platform.domain.intake.migration.MigrationListSettings;
import com.securedoc.platform.infrastructure.intake.migration.JdbcMigrationListRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0308: changelog 115 and {@link JdbcMigrationListRepository}. Rows are claimed once (a row another worker holds is
 * skipped, never waited for), a lost lease puts a row back, a row ends only from FETCHING, "already migrated" is a
 * migration case not rejected or cancelled, and the list is DONE only when every row is final. Made-up contract numbers.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class MigrationListsPostgresTest {

    private static final Instant T0 = Instant.parse("2026-12-09T21:00:00Z").truncatedTo(ChronoUnit.MILLIS);

    private static MigrationList list(TenantId tenant, IntegrationConnectionId connection, boolean force) {
        return new MigrationList(UUID.randomUUID(), tenant, connection, "night.csv", MigrationList.State.RUNNING,
                new MigrationListSettings(2, LocalTime.of(20, 0), LocalTime.of(6, 0), 10), force, 1, ActorId.generate(), T0, T0);
    }

    @Test
    void rowsAreClaimedOnceLeasesRunOutAndTheListReconciles() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("m115")) {
            TenantId tenant = TenantId.generate();
            IntegrationConnectionId source = IntegrationConnectionId.generate();
            TestRows.tenant(db.jdbc(), tenant);
            TestRows.connection(db.jdbc(), tenant, source);
            JdbcMigrationListRepository repo = new JdbcMigrationListRepository(db.jdbc());
            MigrationList list = list(tenant, source, false);
            repo.create(list, List.of(
                    new NewItem(1, "C-1001", ItemState.WAITING, null),
                    new NewItem(2, "C-1002", ItemState.WAITING, null),
                    new NewItem(3, "C-1003", ItemState.WAITING, null),
                    new NewItem(4, "C-9999", ItemState.REFUSED, "LV-INT-047"),
                    new NewItem(5, null, ItemState.REFUSED, "LV-INT-049")));

            assertEquals(Optional.of(list), repo.find(tenant, list.id()));
            assertEquals(Optional.empty(), repo.find(TenantId.generate(), list.id()));
            assertEquals(List.of(list), repo.lists(tenant, source));
            assertEquals(List.of(list), repo.running());
            MigrationList.Counts start = repo.counts(tenant, list.id());
            assertEquals(new MigrationList.Counts(5, 3, 0, 0, 0, 0, 2, 0, 1), start);
            assertTrue(start.reconciles());

            Instant lease = T0.plus(Duration.ofMinutes(30));
            List<MigrationListItem> first = repo.claim(list.id(), 2, T0, lease);
            assertEquals(List.of(1, 2), first.stream().map(MigrationListItem::rowNumber).toList());
            assertEquals(2, repo.fetching(list.id(), T0));

            // Another worker holds row 3 in its own transaction: a claim skips it instead of waiting.
            try (Connection other = db.connection()) {
                other.setAutoCommit(false);
                try (PreparedStatement lock = other.prepareStatement(
                        "select id from migration_list_items where list_id = ? and row_number = 3 for update")) {
                    lock.setObject(1, list.id());
                    try (ResultSet rs = lock.executeQuery()) { assertTrue(rs.next()); }
                }
                assertEquals(List.of(), repo.claim(list.id(), 5, T0, lease));
                other.rollback();
            }
            List<MigrationListItem> third = repo.claim(list.id(), 5, T0, lease);
            assertEquals(List.of(3), third.stream().map(MigrationListItem::rowNumber).toList());

            PackageId pkg = PackageId.generate();
            TestRows.packageRow(db.jdbc(), tenant, pkg);
            assertTrue(repo.finish(first.get(0).id(), ItemState.FETCHED, null, pkg, T0.plusSeconds(5)));
            assertFalse(repo.finish(first.get(0).id(), ItemState.NOT_FOUND, "LV-INT-046", null, T0.plusSeconds(6)),
                    "a row ends only from FETCHING");
            assertTrue(repo.retryLater(first.get(1).id(), 1, "LV-INT-040", T0.plus(Duration.ofMinutes(5)), T0));
            assertEquals(List.of(), repo.claim(list.id(), 5, T0.plusSeconds(10), lease), "row 2 waits for its next try");

            // A stop: row 3's lease runs out and it waits again; row 2 is due again.
            assertEquals(0, repo.releaseExpired(lease.minusSeconds(1)));
            assertEquals(1, repo.releaseExpired(lease.plusSeconds(1)));
            assertFalse(repo.markDoneIfFinished(list.id(), lease));
            List<MigrationListItem> again = repo.claim(list.id(), 5, lease.plusSeconds(2), lease.plus(Duration.ofMinutes(30)));
            assertEquals(List.of(2, 3), again.stream().map(MigrationListItem::rowNumber).toList());
            assertEquals(1, again.get(0).attempts());
            assertEquals("LV-INT-040", again.get(0).lvCode());
            assertTrue(repo.fail(again.get(0).id(), 4, "LV-INT-040", lease.plusSeconds(3)));
            assertFalse(repo.fail(again.get(0).id(), 5, "LV-INT-040", lease.plusSeconds(3)), "only from FETCHING");
            assertTrue(repo.finish(again.get(1).id(), ItemState.NOT_FOUND, "LV-INT-046", null, lease.plusSeconds(3)));

            assertTrue(repo.markDoneIfFinished(list.id(), lease.plusSeconds(4)));
            assertEquals(MigrationList.State.DONE, repo.find(tenant, list.id()).orElseThrow().state());
            assertFalse(repo.markDoneIfFinished(list.id(), lease.plusSeconds(5)));
            MigrationList.Counts end = repo.counts(tenant, list.id());
            assertEquals(new MigrationList.Counts(5, 0, 0, 1, 1, 0, 2, 1, 1), end);
            assertTrue(end.reconciles());
            assertEquals(List.of(1, 2, 3, 4, 5), repo.items(tenant, list.id()).stream().map(MigrationListItem::rowNumber).toList());
            assertEquals(pkg.value(), repo.items(tenant, list.id()).get(0).packageId());
            assertEquals(4, repo.items(tenant, list.id()).get(1).attempts());

            MigrationList.Counts night = repo.finishedBetween(tenant, T0, lease.plusSeconds(10));
            assertEquals(1, night.fetched());
            assertEquals(1, night.notFound());
            assertEquals(1, night.failed());
            assertEquals(0, night.left());
            assertEquals(0, repo.finishedBetween(tenant, lease.plusSeconds(10), lease.plusSeconds(20)).fetched());

            // The table itself keeps one row per contract number in a list, and only known states.
            assertThrows(DataIntegrityViolationException.class, () -> db.jdbc().update("""
                    insert into migration_list_items (id, list_id, tenant_id, row_number, contract_number, state, attempts, updated_at)
                    values (:id, :list, :tenant, 9, 'C-1001', 'WAITING', 0, now())
                    """, new MapSqlParameterSource("id", UUID.randomUUID()).addValue("list", list.id())
                    .addValue("tenant", tenant.value())));
            assertThrows(DataIntegrityViolationException.class, () -> db.jdbc().update(
                    "update migration_list_items set state = 'LOST' where list_id = :list",
                    new MapSqlParameterSource("list", list.id())));
            assertThrows(DataIntegrityViolationException.class, () -> db.jdbc().update(
                    "update migration_lists set at_a_time = 11 where id = :list", new MapSqlParameterSource("list", list.id())));
        }
    }

    @Test
    void alreadyMigratedIsAMigrationCaseNotRejectedOrCancelled() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("m115b")) {
            TenantId tenant = TenantId.generate();
            IntegrationConnectionId source = IntegrationConnectionId.generate();
            TestRows.tenant(db.jdbc(), tenant);
            TestRows.connection(db.jdbc(), tenant, source);
            JdbcMigrationListRepository repo = new JdbcMigrationListRepository(db.jdbc());
            MigrationList earlier = list(tenant, source, false);
            repo.create(earlier, List.of(new NewItem(1, "C-2001", ItemState.WAITING, null)));
            MigrationListItem row = repo.claim(earlier.id(), 1, T0, T0.plusSeconds(60)).get(0);
            PackageId pkg = PackageId.generate();
            TestRows.packageRow(db.jdbc(), tenant, pkg);
            assertTrue(repo.finish(row.id(), ItemState.FETCHED, null, pkg, T0));

            // A live case is not "migrated".
            assertEquals(Optional.empty(), repo.migratedCase(tenant, "C-2001"));
            db.jdbc().update("update document_packages set intake_type = 'MIGRATION' where id = :id",
                    new MapSqlParameterSource("id", pkg.value()));
            assertEquals(Optional.of(pkg), repo.migratedCase(tenant, "C-2001"));
            assertEquals(Optional.empty(), repo.migratedCase(TenantId.generate(), "C-2001"), "never another entity's");
            assertEquals(Optional.empty(), repo.migratedCase(tenant, "C-2002"));
            for (String ended : List.of("REJECTED", "CANCELLED")) {
                db.jdbc().update("update document_packages set status = :s where id = :id",
                        new MapSqlParameterSource("id", pkg.value()).addValue("s", ended));
                assertEquals(Optional.empty(), repo.migratedCase(tenant, "C-2001"), ended);
            }
        }
    }
}
