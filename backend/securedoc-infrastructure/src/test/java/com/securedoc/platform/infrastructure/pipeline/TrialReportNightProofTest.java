package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.application.audit.RequestActorDisplayName;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.port.out.EntityTimeZonePort;
import com.securedoc.platform.application.port.out.TenantRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.trial.TrialReportContent;
import com.securedoc.platform.application.trial.TrialReportContent.Bucket;
import com.securedoc.platform.application.trial.TrialReportService;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.tenant.Tenant;
import com.securedoc.platform.domain.tenant.TenantCapabilityProfile;
import com.securedoc.platform.domain.tenant.TenantStatus;
import com.securedoc.platform.infrastructure.compliance.PdfBoxTrialReportAdapter;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcTrialReportReadAdapter;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0303 proof, opt-in: the trial report over a night kit run's kept database (task 0299, {@code --keep}). Prints
 * the report's counts on one line, to compare with the kit's {@code reconciled.json} of the same run. Counts only;
 * nothing here is a value. Runs only with {@code -Dtrial.proof.db=<jdbc url>}, {@code -Dtrial.proof.entity=<id>} and
 * {@code -Dtrial.proof.from=<instant>} ({@code -Dtrial.proof.out=<file>} saves the PDF); the password comes from {@code TRIAL_PROOF_DB_PASSWORD} and is never printed.
 */
@EnabledIfSystemProperty(named = "trial.proof.db", matches = ".+")
class TrialReportNightProofTest {

    @Test
    void theReportCountsANightLikeTheKit() {
        TenantId entity = TenantId.fromString(System.getProperty("trial.proof.entity"));
        Instant from = Instant.parse(System.getProperty("trial.proof.from"));
        try (HikariDataSource ds = new HikariDataSource()) {
            ds.setJdbcUrl(System.getProperty("trial.proof.db"));
            ds.setUsername(System.getProperty("trial.proof.user", "securedoc"));
            ds.setPassword(System.getenv("TRIAL_PROOF_DB_PASSWORD"));
            ds.setMaximumPoolSize(2);
            Tenant tenant = Tenant.reconstitute(entity, "Night entity", "night-entity", from,
                    TenantStatus.ACTIVE, TenantCapabilityProfile.defaultProfile(), from);
            TenantRepository tenants = new TenantRepository() {
                public Optional<Tenant> findById(TenantId id) { return id.equals(entity) ? Optional.of(tenant) : Optional.empty(); }
                public Optional<Tenant> findBySlug(String slug) { return Optional.empty(); }
                public List<Tenant> findAll() { return List.of(tenant); }
                public void save(Tenant t) { }
            };
            TrialReportService service = new TrialReportService(
                    new JdbcTrialReportReadAdapter(new NamedParameterJdbcTemplate(ds)), new PdfBoxTrialReportAdapter(),
                    tenants, new AuditService(record -> { }, new RequestActorDisplayName()), EntityTimeZonePort.NONE,
                    Clock.systemUTC());
            AuthenticatedPrincipal admin = AuthenticatedPrincipal.of(ActorId.generate(), entity, "proof@example.test",
                    Set.of("BUSINESS_ADMIN"));
            TrialReportService.CreatedReport report = service.create(admin, CorrelationId.generate(),
                    new TrialReportService.Request(from, null, "UTC", null, "laptop, stand-in AI"));
            TrialReportContent.Totals t = report.content().totals();
            StringBuilder line = new StringBuilder("TRIAL_PROOF cases=" + t.cases() + " documentsIn=" + t.documentsIn());
            for (Bucket b : Bucket.values()) line.append(' ').append(b).append('=').append(t.documents(b));
            line.append(" systemReview=").append(report.content().pages().casesSystemReview())
                    .append(" trueReview=").append(report.content().pages().casesTrueReview())
                    .append(" pagesForAPerson=").append(report.content().pages().needingAPerson())
                    .append(" unreadablePages=").append(report.content().pages().unreadable());
            line.append(" refusedDrops=").append(t.refusedDrops()).append(" doubles=").append(t.doubles())
                    .append(" pdfBytes=").append(report.pdf().length).append(" sha256=").append(report.fileSha256());
            System.out.println(line);
            String out = System.getProperty("trial.proof.out");
            if (out != null) {
                try {
                    java.nio.file.Files.write(java.nio.file.Path.of(out), report.pdf());
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }
            assertEquals(0, t.documents(Bucket.UNACCOUNTED), "unaccounted");
            assertEquals(List.of(), t.doubles(), "doubles");
            assertTrue(report.pdf().length > 0);
        }
    }
}
