package com.securedoc.install;

import com.securedoc.platform.application.business.admin.BusinessAdminConfigurationService;
import com.securedoc.platform.domain.business.RedactionCatalog;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.OutputStream;
import java.io.PrintStream;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0322 Q2 (changelog 121, data only): at upgrade, an entity that never saved its sensitive-data policy gets
 * today's effective settings stored once, audited as the system "kept at upgrade", so the kinds-list switch's new
 * suggestions never change it silently. An entity with a stored policy is left alone. On a new database the change set
 * is marked run with nothing to do. Throwaway server only (LEXAVAULT_TEST_PG_URL).
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class PolicyKeptAtUpgradePostgresTest {

    private static final String CHANGE_SET = "121-01-policy-kept-at-upgrade";
    private static final String RUNTIME_USER = "lv_kept_" + UUID.randomUUID().toString().substring(0, 8);
    private static ThrowawayDatabase db;

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("kept");
        db.onServer("create role " + RUNTIME_USER + " login password '" + UUID.randomUUID() + "'");
        assertEquals(0, apply());
        // A new database: at its place the catalog table doesn't exist yet and there is no entity.
        newDatabase = one("select exectype from databasechangelog where id = '" + CHANGE_SET + "'");
    }

    private static String newDatabase;

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    @Test
    void aNewDatabaseMarksItRunWithNothingToDo() throws SQLException {
        assertEquals("MARK_RAN", newDatabase);
    }

    @Test
    void anEntityThatNeverSavedKeepsTodaysSettingsAndOneThatSavedIsLeftAlone() throws SQLException {
        UUID never = tenant("never");
        UUID saved = tenant("saved");
        exec("insert into tenant_redaction_policies (tenant_id, auto_redact_threshold, review_mode, updated_at)"
                + " values ('" + saved + "', 0.90, 'REVIEW_ALL', now())");
        exec("insert into tenant_redaction_catalog (tenant_id, kind_key, enabled, style, updated_at)"
                + " values ('" + saved + "', 'SSN', true, 'REMOVE_FULLY', now())");

        // The upgrade: the change set runs once on a database that has entities, and so does 127 after it (R25-A3:
        // the rows of the five kinds that left the list are deleted).
        exec("delete from databasechangelog where id in ('" + CHANGE_SET + "', '127-01-removed-kinds-rows')");
        assertEquals(0, apply());
        assertEquals("EXECUTED", one("select exectype from databasechangelog where id = '" + CHANGE_SET + "'"));

        // Today's settings: the switch-off defaults, every column of the policy and every kind of the catalog.
        boolean wasOn = RedactionCatalog.kindsListOn();
        RedactionCatalog.useKindsList(false);
        TenantRedactionPolicy today;
        try {
            today = TenantRedactionPolicy.defaults(TenantId.of(never));
        } finally {
            RedactionCatalog.useKindsList(wasOn);
        }
        Map<String, Boolean> catalog = catalog(never);
        Map<String, Boolean> expected = new TreeMap<>();
        for (EntityType kind : RedactionCatalog.kinds()) expected.put(kind.name(), today.isEnabled(kind));
        expected.put("CARD_EXPIRY", false); // a data-only kind of the list, which didn't exist before
        assertEquals(expected, catalog);
        assertEquals(List.of("REMOVE_FULLY"), list("select distinct style from tenant_redaction_catalog where tenant_id = '"
                + never + "'"));
        try (Connection c = db.connect(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("select * from tenant_redaction_policies where tenant_id = '" + never + "'")) {
            assertTrue(rs.next());
            assertEquals(today.autoRedactThreshold(), rs.getDouble("auto_redact_threshold"), 0.0001);
            assertEquals(today.reviewMode().name(), rs.getString("review_mode"));
            assertEquals(today.maskSsnLastFour(), rs.getBoolean("mask_ssn_last_four"));
            assertEquals(today.searchableRedactedPages(), rs.getBoolean("searchable_redacted_pages"));
            assertEquals(today.pageBatches().size(), rs.getInt("page_batch_size"));
            assertEquals(today.pageBatches().overlap(), rs.getInt("page_batch_overlap"));
            assertEquals(today.lockedItemsOn(), rs.getBoolean("locked_items_on"));
            assertEquals(today.vision().enabled(), rs.getBoolean("vision_enabled"));
            assertEquals(today.vision().ocrThreshold(), rs.getDouble("vision_ocr_threshold"), 0.0001);
            assertEquals(today.secondCheck(), rs.getBoolean("second_check_enabled"));
            assertEquals(today.caseInstructions(), rs.getBoolean("case_instructions_enabled"));
            assertEquals(today.caseInstructions(), rs.getBoolean("document_context_enabled"), "written alike for one release");
            assertEquals(today.finalCheckReread(), rs.getBoolean("final_check_reread_enabled"));
            assertEquals(today.acceptDuplicateDocuments(), rs.getBoolean("accept_duplicate_documents"));
            assertEquals(today.acceptRepeatedDropNames(), rs.getBoolean("accept_repeated_drop_names"));
        }

        // One audit record as the system, word for word what the app writes, with its mark.
        List<String> audit = list("select actor_id || '|' || detail from audit_records where tenant_id = '" + never
                + "' and action = 'SENSITIVE_DATA_POLICY_CHANGED'");
        assertEquals(List.of("00000000-0000-0000-0000-000000000000|"
                + BusinessAdminConfigurationService.keptAtUpgradeDetail(today)), audit);

        // The entity that had saved: unchanged, no record.
        assertEquals("REVIEW_ALL", one("select review_mode from tenant_redaction_policies where tenant_id = '" + saved + "'"));
        assertEquals(Map.of("SSN", true), catalog(saved));
        assertFalse(Boolean.parseBoolean(one("select exists (select 1 from audit_records where tenant_id = '" + saved
                + "') ")));
    }

    // ---------------------------------------------------------------- helpers

    private static int apply() {
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        return new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX));
    }

    private static UUID tenant(String name) throws SQLException {
        UUID id = UUID.randomUUID();
        exec("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + id + "', 'Kept " + name
                + "', 'kept-" + name + "-" + id.toString().substring(0, 8) + "', 'ACTIVE', now(), now())");
        return id;
    }

    private static Map<String, Boolean> catalog(UUID tenant) throws SQLException {
        Map<String, Boolean> rows = new TreeMap<>();
        try (Connection c = db.connect(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("select kind_key, enabled from tenant_redaction_catalog where tenant_id = '"
                     + tenant + "'")) {
            while (rs.next()) rows.put(rs.getString(1), rs.getBoolean(2));
        }
        return rows;
    }

    private static void exec(String sql) throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate(sql);
        }
    }

    private static String one(String sql) throws SQLException {
        List<String> rows = list(sql);
        assertEquals(1, rows.size(), sql);
        return rows.get(0);
    }

    private static List<String> list(String sql) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Connection c = db.connect(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) rows.add(rs.getString(1));
        }
        return rows;
    }
}
