package com.securedoc.install;

import com.documentplatform.crypto.CustomerId;
import com.documentplatform.crypto.KeyService;
import com.documentplatform.crypto.testkit.InMemoryKeyService;
import com.documentplatform.setup.SetupCommand;
import com.securedoc.platform.api.SecureDocumentPlatformApplication;
import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.controller.FocusedReviewController;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ReviewAlreadyDecidedException;
import com.securedoc.platform.application.port.in.GetReviewPagePreviewQuery;
import com.securedoc.platform.application.port.in.ListReviewItemsQuery;
import com.securedoc.platform.application.port.in.ResolveReviewItemUseCase;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Two reviewers decide one finding at once, on PostgreSQL in the running app: the one who loses gets "already decided"
 * and the audit holds no row saying they decided. The review controller is the app's own class built on the app's
 * own use case, transaction manager and audit writer; only who is asking is given by the test.
 *
 * <p>The race is made the same every time: another session decides the finding first and holds its row lock, the
 * app's decision then runs (its audit row written in its transaction, its update waiting on the lock), and the other
 * session commits. The app's update then finds the row changed, and its transaction, audit row included, rolls back.
 * An audit row written in a transaction of its own would be committed by then; this test fails on that.
 * Synthetic values only.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class ReviewRaceAuditPostgresTest {
    private static final UUID ENTITY = UUID.fromString("30216241-b724-5a3a-aef3-3034fd546d17");
    private static final Path DEMO = DemoStepTest.REPO.resolve("install/demo");
    private static final String LOGGING_SYSTEM = "org.springframework.boot.logging.LoggingSystem";
    private static final InMemoryKeyService KEYS = new InMemoryKeyService();

    private static ThrowawayDatabase db;
    private static JdbcTemplate jdbc;
    private static ConfigurableApplicationContext app;
    private static String loggingBefore;
    private static FocusedReviewController controller;
    @TempDir
    static Path work;

    static class Keys {
        @Bean
        KeyService testKeyService() {
            return KEYS;
        }
    }

    @BeforeAll
    static void start() throws Exception {
        loggingBefore = System.getProperty(LOGGING_SYSTEM);
        System.setProperty(LOGGING_SYSTEM, "none");
        KEYS.createKeys(CustomerId.fromTenantId("TEN-DEMO-0001"));
        db = ThrowawayDatabase.create("race");
        jdbc = new JdbcTemplate(new DriverManagerDataSource(db.url, db.user, db.password));
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply"}, db.env(SchemaStep.ENV_PREFIX)));
        assertEquals(0, new SetupCommand(db.env("PLATFORM_SETUP"), Clock.systemUTC(), TestBuild.development()).run(List.of("apply",
                "--licence", DEMO.resolve("licence-demo.json").toString(), "--signin", DEMO.resolve("signin-demo.json").toString(),
                "--product", "LEXAVAULT", "--product-roles", DEMO.resolve("product-roles-development.json").toString(),
                "--config-out", work.resolve("platform-tenant.properties").toString(),
                "--run-log", work.resolve("setup.log").toString(), "--no-customer-keys"), quiet, quiet));
        assertEquals(0, new DemoStep(quiet, quiet, Clock.systemUTC(), TestBuild::development).run(new String[] {"apply"},
                db.env(DemoStep.ENV_PREFIX)));
        Files.createDirectories(work.resolve("storage"));
        app = new SpringApplicationBuilder(SecureDocumentPlatformApplication.class, Keys.class,
                FreshDatabaseStartPostgresTest.DevelopmentBuild.class).profiles("local").run(
                "--spring.datasource.url=" + db.url, "--spring.datasource.username=" + db.user,
                "--spring.datasource.password=" + db.password, "--server.port=0", "--securedoc.ai.provider=heuristic",
                "--securedoc.watched-folder.enabled=false", "--securedoc.watched-folder.scheduling-enabled=false",
                "--securedoc.lifecycle.purge-scheduler-enabled=false",
                "--securedoc.storage.local.root-path=" + work.resolve("storage"),
                "--platform.erase-log.location=" + work.resolve("erase-log"),
                "--platform.crypto.vault.address=https://key-service.example");
        controller = new FocusedReviewController(mock(ListReviewItemsQuery.class), app.getBean(ResolveReviewItemUseCase.class),
                mock(GetReviewPagePreviewQuery.class), reviewer(), app.getBean(PlatformTransactionManager.class));
    }

    @AfterAll
    static void stop() throws SQLException {
        if (app != null) app.close();
        if (loggingBefore == null) System.clearProperty(LOGGING_SYSTEM);
        else System.setProperty(LOGGING_SYSTEM, loggingBefore);
        if (db != null) db.close();
    }

    @Test
    void aDecisionWithNoRaceIsKeptWithOneAuditRow() {
        UUID finding = caseWithOneFinding();

        controller.dismiss(finding.toString(), new FocusedReviewController.DismissRequest(null, true),
                new MockHttpServletRequest());

        assertEquals("DISMISSED", status(finding));
        assertEquals(1, decisionRows(finding), "the decision has its audit row");
    }

    @Test
    void theReviewerWhoLosesARaceHasNoAuditRowSayingTheyDecided() throws Exception {
        UUID finding = caseWithOneFinding();

        try (Connection other = jdbc.getDataSource().getConnection()) {
            other.setAutoCommit(false);
            try (PreparedStatement first = other.prepareStatement("update findings set status = 'CONFIRMED',"
                    + " version = version + 1, updated_at = now() where id = ?")) {
                first.setObject(1, finding);
                assertEquals(1, first.executeUpdate(), "the other reviewer's decision, not yet committed");
            }
            CompletableFuture<Object> mine = CompletableFuture.supplyAsync(() -> {
                try {
                    return controller.dismiss(finding.toString(), new FocusedReviewController.DismissRequest(null, true),
                            new MockHttpServletRequest());
                } catch (RuntimeException refused) {
                    return refused;
                }
            });
            waitUntilASessionWaitsOnARowLock(mine);
            other.commit();
            Object outcome = mine.get(60, TimeUnit.SECONDS);
            assertInstanceOf(ReviewAlreadyDecidedException.class, outcome, "the second decision is refused: " + outcome);
        }

        assertEquals("CONFIRMED", status(finding), "the first decision stands");
        assertEquals(0, decisionRows(finding), "no audit row says the refused reviewer decided");
    }

    private static void waitUntilASessionWaitsOnARowLock(CompletableFuture<Object> mine)
            throws InterruptedException, ExecutionException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < until) {
            if (mine.isDone()) fail("the app's decision ended before it met the other decision's lock: " + mine.get());
            Integer waiting = jdbc.queryForObject("select count(*) from pg_stat_activity where datname = current_database()"
                    + " and wait_event_type = 'Lock' and query ilike 'update findings%'", Integer.class);
            if (waiting != null && waiting > 0) return;
            Thread.sleep(50);
        }
        fail("the app's decision never reached the finding's row");
    }

    private static UUID caseWithOneFinding() {
        UUID pkg = UUID.randomUUID();
        UUID document = UUID.randomUUID();
        UUID finding = UUID.randomUUID();
        jdbc.update("insert into document_packages (id, tenant_id, package_type, status, created_by, created_at, updated_at)"
                + " values (?, ?, 'MANUAL_UPLOAD', 'PENDING_REVIEW', ?, now(), now())", pkg, ENTITY, UUID.randomUUID());
        jdbc.update("insert into documents (id, tenant_id, package_id, file_name, mime_type, size_bytes, checksum_algorithm,"
                + " checksum_value, document_type, status, created_at, updated_at) values (?, ?, ?, 'a.pdf',"
                + " 'application/pdf', 1, 'SHA-256', 'x', 'PDF', 'DETECTING', now(), now())", document, ENTITY, pkg);
        jdbc.update("insert into findings (id, tenant_id, document_id, entity_type, page_number, start_offset, end_offset,"
                + " confidence, detector_name, detector_version, status, detected_at, updated_at, version) values (?, ?, ?,"
                + " 'SSN', 1, 0, 11, 0.5, 'test', '1', 'DETECTED', now(), now(), 0)", finding, ENTITY, document);
        return finding;
    }

    private static String status(UUID finding) {
        return jdbc.queryForObject("select status from findings where id = ?", String.class, finding);
    }

    private static int decisionRows(UUID finding) {
        Integer rows = jdbc.queryForObject("select count(*) from audit_records where resource_id = ?"
                + " and action in ('FINDING_CONFIRMED', 'FINDING_DISMISSED')", Integer.class, finding.toString());
        return rows == null ? 0 : rows;
    }

    private static RequestContextResolver reviewer() {
        RequestContextResolver context = mock(RequestContextResolver.class);
        AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(ActorId.generate(), TenantId.of(ENTITY), "reviewer",
                Set.of("REVIEWER"));
        when(context.resolvePrincipal(any(HttpServletRequest.class))).thenReturn(principal);
        when(context.resolveCorrelationId(any(HttpServletRequest.class))).thenReturn(CorrelationId.generate());
        return context;
    }
}
