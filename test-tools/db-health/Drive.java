import com.securedoc.platform.application.operations.model.ReportScope;
import com.securedoc.platform.application.port.out.DailyReportPort;
import com.securedoc.platform.application.support.model.SupportIncidentSearchCriteria;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.operations.JdbcDailyReport;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcReviewCaseQueue;
import com.securedoc.platform.infrastructure.routing.JdbcCasePrimaryIdentifierLookup;
import com.securedoc.platform.infrastructure.support.JdbcSupportIncidentSearchRepository;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.time.*;
import java.util.*;

/** 0346 part 2: calls the real read paths against the throwaway database lv_0346_core, five times each. */
public class Drive {
    public static void main(String[] args) {
        String url = System.getenv("LV0346_URL");
        if (!url.endsWith("/lv_0346_core")) throw new IllegalStateException("throwaway database only");
        var ds = new DriverManagerDataSource(url, System.getenv("LV0346_USER"), System.getenv("LV0346_PASSWORD"));
        var jdbc = new NamedParameterJdbcTemplate(ds);
        TenantId tenant = TenantId.of(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        Instant now = Instant.now();
        var report = new JdbcDailyReport(jdbc);
        var review = new JdbcReviewCaseQueue(jdbc);
        var search = new JdbcSupportIncidentSearchRepository(jdbc);
        var lookup = new JdbcCasePrimaryIdentifierLookup(jdbc);
        List<PackageId> some = jdbc.getJdbcTemplate().queryForList(
                "select id from document_packages where tenant_id = ? order by created_at desc limit 50", UUID.class,
                tenant.value()).stream().map(PackageId::of).toList();
        List<DailyReportPort.Span> days = new ArrayList<>();
        for (int d = 30; d > 0; d--) days.add(new DailyReportPort.Span(now.minus(Duration.ofDays(d)), now.minus(Duration.ofDays(d - 1))));
        for (int i = 0; i < 5; i++) {
            time("report.counts day", () -> report.counts(tenant, now.minus(Duration.ofDays(1)), now, ReportScope.EVERYTHING, now));
            time("report.counts 30 days", () -> report.counts(tenant, now.minus(Duration.ofDays(30)), now, ReportScope.EVERYTHING, now));
            time("report.routed", () -> report.routed(tenant, now.minus(Duration.ofDays(1)), now, ReportScope.EVERYTHING));
            time("report.notDeliveredFilesDeleted", () -> report.notDeliveredFilesDeleted(tenant, now.minus(Duration.ofDays(1)), now, ReportScope.EVERYTHING));
            time("report.receivedIn 30", () -> report.receivedIn(tenant, days, ReportScope.EVERYTHING));
            time("report.exportedIn 30", () -> report.exportedIn(tenant, days, ReportScope.EVERYTHING));
            time("report.firstReceived", () -> report.firstReceived(tenant));
            time("report.receipts 30", () -> report.receipts(tenant, days));
            time("report.lastReceived", () -> report.lastReceived(tenant));
            time("report.knownSources", () -> report.knownSources(tenant));
            time("review.page", () -> review.page(tenant, Optional.empty(), 50));
            time("review.totals", () -> review.totals(tenant));
            time("review.openFindings", () -> review.openFindings(tenant, some));
            time("support.search all", () -> search.search(new SupportIncidentSearchCriteria(tenant, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, 0, 25)));
            time("support.search loan", () -> search.search(new SupportIncidentSearchCriteria(tenant, "LN000100005", null, null, null,
                    null, null, null, null, null, null, null, null, null, 0, 25)));
            time("lookup.primaryIdentifier 50", () -> lookup.findByPackageIds(tenant, some));
        }
    }
    static void time(String name, Runnable r) {
        long t = System.nanoTime();
        try { r.run(); System.out.printf("%-34s %8.1f ms%n", name, (System.nanoTime() - t) / 1e6); }
        catch (RuntimeException e) { System.out.printf("%-34s FAILED %s%n", name, String.valueOf(e.getMessage()).lines().findFirst().orElse("")); }
    }
}
