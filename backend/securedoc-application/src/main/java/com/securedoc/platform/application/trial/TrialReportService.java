package com.securedoc.platform.application.trial;

import com.securedoc.platform.application.compliance.CompliancePeriod;
import com.securedoc.platform.application.compliance.SensitiveTypeNames;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ApplicationException;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.EntityTimeZonePort;
import com.securedoc.platform.application.port.out.TenantRepository;
import com.securedoc.platform.application.port.out.TrialReportPdfPort;
import com.securedoc.platform.application.port.out.TrialReportReadPort;
import com.securedoc.platform.application.port.out.TrialReportReadPort.CaseRow;
import com.securedoc.platform.application.port.out.TrialReportReadPort.CheckRow;
import com.securedoc.platform.application.port.out.TrialReportReadPort.DocumentRow;
import com.securedoc.platform.application.port.out.TrialReportReadPort.FindingRow;
import com.securedoc.platform.application.port.out.TrialReportReadPort.RefusedDrop;
import com.securedoc.platform.application.review.ReviewReasons;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.trial.TrialReportContent.Bucket;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.tenant.Tenant;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0303 (R7, plan §8.2): the trial report. A prospective customer drops a few hundred of their own files and gets
 * one PDF: what was found, how we know nothing readable was left, how many pages need a person and why, every item with
 * its reason, how fast it ran and what that means at their volume. Reads only what the product already records (no
 * new detection) and records {@code TRIAL_REPORT_CREATED} with the file's SHA-256. Built in memory, never stored.
 *
 * <p>Where each document ended follows the night kit's bucket rules (task 0299, {@code buckets.mjs}) so the report's
 * counts equal the kit's reconcile of the same run.
 */
public final class TrialReportService {

    static final String RESOURCE_TYPE = "TrialReport";
    /** A trial is a few hours to a few days; a month at most. */
    static final Duration MAX_SPAN = Duration.ofDays(31);
    static final int MAX_MONTHLY_DOCUMENTS = 10_000_000;
    static final int MAX_HARDWARE = 120;
    /** The hardware line is typed by an administrator and printed: plain words, numbers and a few signs only. */
    private static final Pattern HARDWARE = Pattern.compile("[A-Za-z0-9 ,.()/+:%-]*");
    /** A code word from a stored row (an LV code, a reason, a path list); anything else never reaches the report. */
    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_+-]{0,63}");
    private static final Pattern PAGES_TO_CHECK = Pattern.compile("\\bpagesToCheck=(\\d{1,6})\\b");

    static final Set<String> REVIEW = Set.of("PENDING_REVIEW", "IN_REVIEW", "PENDING_FINAL_APPROVAL");
    static final Set<String> WORKING = Set.of("CREATED", "SUBMITTED", "PROCESSING");
    static final Set<String> CHECK_ACTIONS = Set.of("DOCUMENT_REDACTION_VERIFIED", "DOCUMENT_FINAL_CHECK",
            "DOCUMENT_SECOND_CHECK");

    private final TrialReportReadPort readPort;
    private final TrialReportPdfPort pdfPort;
    private final TenantRepository tenants;
    private final AuditService auditService;
    private final EntityTimeZonePort zones;
    private final Clock clock;

    public TrialReportService(TrialReportReadPort readPort, TrialReportPdfPort pdfPort, TenantRepository tenants,
                              AuditService auditService, EntityTimeZonePort zones, Clock clock) {
        this.readPort = Objects.requireNonNull(readPort);
        this.pdfPort = Objects.requireNonNull(pdfPort);
        this.tenants = Objects.requireNonNull(tenants);
        this.auditService = Objects.requireNonNull(auditService);
        this.zones = Objects.requireNonNull(zones);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * The request, unvalidated. {@code from}: the trial start (the kit's state file); {@code to}: now when empty.
     * {@code monthlyDocuments} and {@code hardware}: as the person typed them, both optional. The entity is never taken
     * from it.
     */
    public record Request(Instant from, Instant to, String timeZone, Integer monthlyDocuments, String hardware) { }

    public record CreatedReport(byte[] pdf, String fileName, String fileSha256, TrialReportContent content) { }

    public CreatedReport create(AuthenticatedPrincipal principal, CorrelationId correlationId, Request request) {
        Objects.requireNonNull(principal);
        String period = "period=invalid";
        try {
            if (request == null) throw new ValidationException(LvErrorCode.CFG_001, "A request body is required");
            Instant now = clock.instant();
            Instant from = request.from();
            Instant to = request.to() == null ? now : request.to();
            if (from == null) throw new ValidationException(LvErrorCode.CFG_001, "from (the trial start) is required");
            if (!from.isBefore(to)) throw new ValidationException(LvErrorCode.CFG_001, "from must be before to");
            if (Duration.between(from, to).compareTo(MAX_SPAN) > 0) {
                throw new ValidationException(LvErrorCode.CFG_001, "A trial report covers at most 31 days");
            }
            Integer volume = request.monthlyDocuments();
            if (volume != null && (volume < 1 || volume > MAX_MONTHLY_DOCUMENTS)) {
                throw new ValidationException(LvErrorCode.CFG_001, "monthlyDocuments must be between 1 and 10000000");
            }
            String hardware = request.hardware() == null ? null : request.hardware().strip();
            if (hardware != null && (hardware.length() > MAX_HARDWARE || !HARDWARE.matcher(hardware).matches())) {
                throw new ValidationException(LvErrorCode.CFG_001,
                        "hardware must be at most 120 letters, numbers, spaces and , . ( ) / + : % -");
            }
            if (hardware != null && hardware.isEmpty()) hardware = null;
            period = "period=" + from + ".." + to;
            ZoneId zone = request.timeZone() == null || request.timeZone().isBlank()
                    ? zones.effective(principal.tenantId()).orElse(ZoneId.of("UTC"))
                    : CompliancePeriod.zone(request.timeZone());
            Tenant tenant = tenants.findById(principal.tenantId())
                    .orElseThrow(() -> new NotFoundException("Tenant", principal.tenantId().toString()));

            TrialReportContent content = content(principal.tenantId().value(), tenant.name(), zone, from, to, now,
                    hardware, volume);
            byte[] pdf = pdfPort.render(content);
            String sha = sha256(pdf);
            auditService.recordSuccess(principal.tenantId(), principal.actorId(), AuditAction.TRIAL_REPORT_CREATED,
                    RESOURCE_TYPE, principal.tenantId().toString(), correlationId,
                    period + ", cases=" + content.totals().cases() + ", documents=" + content.totals().documentsIn()
                            + buckets(content.totals()) + ", refusedDrops=" + content.totals().refusedDrops()
                            + ", doubles=" + content.totals().doubles().size()
                            + ", systemReview=" + content.pages().casesSystemReview()
                            + ", trueReview=" + content.pages().casesTrueReview() + ", fileSha256=" + sha);
            return new CreatedReport(pdf, fileName(tenant, from), sha, content);
        } catch (RuntimeException e) {
            // The failure is recorded by category only, never by an exception's text.
            String failure = e instanceof ValidationException ? "VALIDATION"
                    : e instanceof NotFoundException ? "NOT_FOUND" : "INTERNAL";
            auditService.recordFailure(principal.tenantId(), principal.actorId(), AuditAction.TRIAL_REPORT_CREATED,
                    RESOURCE_TYPE, principal.tenantId().toString(), correlationId,
                    com.securedoc.platform.application.error.LvErrorCodes.auditDetail(
                            com.securedoc.platform.application.error.LvErrorCodes.optional(e).orElse(LvErrorCode.SYS_001),
                            failure, null) + ", " + period + ", failure=" + failure);
            if (e instanceof ApplicationException) throw e;
            throw new IllegalStateException("The trial report could not be created", e);
        }
    }

    /** Documents per bucket for the audit row, so a reconcile of the same run can be compared (counts only). */
    static String buckets(TrialReportContent.Totals t) {
        StringBuilder out = new StringBuilder();
        for (Bucket b : Bucket.values()) {
            out.append(", ").append(b.name().toLowerCase(java.util.Locale.ROOT)).append('=').append(t.documents(b));
        }
        return out.toString();
    }

    // ---------------------------------------------------------------------------------------------------------------

    /** Where one case stands: the night kit's {@code caseState} (task 0299). */
    record State(Bucket bucket, String code) { }

    static State caseState(CaseRow c) {
        String status = c.status();
        if ("COMPLETED".equals(status)) {
            return c.exportRecords() > 0 ? new State(Bucket.DELIVERED, null)
                    : new State(Bucket.UNACCOUNTED, "COMPLETED without an export record");
        }
        if (REVIEW.contains(status)) return new State(Bucket.IN_REVIEW, null);
        if ("FAILED".equals(status)) {
            return new State(Bucket.STOPPED, c.stopCode() == null || c.stopCode().isBlank() ? "no code recorded"
                    : code(c.stopCode(), "unknown code"));
        }
        if ("REJECTED".equals(status) || "CANCELLED".equals(status)) return new State(Bucket.CLOSED, status);
        if (WORKING.contains(status) || c.openJobs() > 0) return new State(Bucket.WORKING, status);
        return new State(Bucket.UNACCOUNTED, "status " + status);
    }

    TrialReportContent content(UUID tenantId, String entityName, ZoneId zone, Instant from, Instant to, Instant now,
                               String hardware, Integer monthlyDocuments) {
        List<CaseRow> cases = new ArrayList<>(readPort.cases(tenantId, from, to));
        cases.sort(Comparator.comparing(CaseRow::createdAt).thenComparing(CaseRow::id));
        Map<UUID, Integer> caseNumber = new HashMap<>();
        for (int i = 0; i < cases.size(); i++) caseNumber.put(cases.get(i).id(), i + 1);
        List<UUID> ids = cases.stream().map(CaseRow::id).toList();

        // 1. Where each case and its documents ended.
        Map<Bucket, Integer> documentsPer = new EnumMap<>(Bucket.class);
        Map<Bucket, Integer> casesPer = new EnumMap<>(Bucket.class);
        Map<UUID, Bucket> bucketOf = new HashMap<>();
        Map<String, int[]> stopped = new TreeMap<>();
        List<String> doubles = new ArrayList<>();
        int documentsIn = 0;
        int pagesIn = 0;
        for (CaseRow c : cases) {
            State state = caseState(c);
            bucketOf.put(c.id(), state.bucket());
            documentsPer.merge(state.bucket(), c.documents(), Integer::sum);
            casesPer.merge(state.bucket(), 1, Integer::sum);
            documentsIn += c.documents();
            pagesIn += c.pages();
            if (state.bucket() == Bucket.STOPPED) {
                int[] n = stopped.computeIfAbsent(state.code(), k -> new int[2]);
                n[0]++;
                n[1] += c.documents();
            }
            if (c.exportCycleTwice()) doubles.add("case " + caseNumber.get(c.id()) + ": an export cycle recorded twice");
        }
        int severalCases = readPort.dropsWithSeveralCases(tenantId, from, to);
        if (severalCases > 0) doubles.add(severalCases + " drop" + (severalCases == 1 ? "" : "s") + " made more than one case");
        int jobsTwice = ids.isEmpty() ? 0 : readPort.stageJobsDoneTwice(tenantId, ids);
        if (jobsTwice > 0) doubles.add(jobsTwice + " stage job" + (jobsTwice == 1 ? "" : "s") + " done twice");

        Map<String, int[]> refused = new TreeMap<>();
        List<RefusedDrop> drops = readPort.refusedDrops(tenantId, from, to);
        for (RefusedDrop d : drops) {
            String code = code(d.reasonCode() == null || d.reasonCode().isBlank() ? d.status() : d.reasonCode(),
                    "unknown code");
            refused.computeIfAbsent(code, k -> new int[2])[0]++;
        }

        // 2. Documents, findings and checks of the cases.
        List<DocumentRow> documents = ids.isEmpty() ? List.of() : readPort.documents(tenantId, ids);
        Map<UUID, DocumentRow> documentById = new HashMap<>();
        for (DocumentRow d : documents) documentById.put(d.id(), d);
        List<FindingRow> findings = ids.isEmpty() ? List.of() : readPort.findings(tenantId, ids);
        List<CheckRow> checks = ids.isEmpty() ? List.of() : readPort.checks(tenantId, ids);

        List<TrialReportContent.KindLine> kinds = kinds(findings);
        int itemsCovered = kinds.stream().mapToInt(k -> k.coveredAutomatically() + k.coveredByAPerson()).sum();
        TrialReportContent.Pages pages = pages(cases, bucketOf, caseNumber, documentById, findings);
        TrialReportContent.Checks checked = checks(documents, bucketOf, checks);
        List<TrialReportContent.DocumentItems> delivered = delivered(bucketOf, caseNumber, documentById, findings);

        // 3. Speed: first case in to the last delivery, as the morning report.
        Instant firstIn = cases.isEmpty() ? null : cases.get(0).createdAt();
        Instant lastOut = cases.stream().map(CaseRow::lastExportedAt).filter(Objects::nonNull).max(Comparator.naturalOrder())
                .orElse(null);
        Double per100 = null;
        Double per100Pages = null;
        TrialReportContent.Estimate estimate = null;
        if (firstIn != null && lastOut != null && documentsIn > 0) {
            double minutes = Duration.between(firstIn, lastOut).toMillis() / 60000.0;
            per100 = minutes * 100.0 / documentsIn;
            per100Pages = pagesIn == 0 ? null : minutes * 100.0 / pagesIn;
            if (monthlyDocuments != null) {
                double hours = per100 * monthlyDocuments / 100.0 / 60.0;
                int forAPerson = (int) Math.round((double) pages.needingAPerson() * monthlyDocuments / documentsIn);
                int unreadable = (int) Math.round((double) pages.unreadable() * monthlyDocuments / documentsIn);
                estimate = new TrialReportContent.Estimate(monthlyDocuments, hours, forAPerson, unreadable);
            }
        }

        Set<UUID> decidedByAPerson = new java.util.HashSet<>();
        for (FindingRow f : findings) {
            DocumentRow d = documentById.get(f.documentId());
            if (d != null && byAPerson(f)) decidedByAPerson.add(d.packageId());
        }
        int withoutAPerson = (int) cases.stream()
                .filter(c -> bucketOf.get(c.id()) == Bucket.DELIVERED && !decidedByAPerson.contains(c.id())).count();
        TrialReportContent.Totals totals = new TrialReportContent.Totals(cases.size(), documentsIn, pagesIn,
                Map.copyOf(documentsPer), Map.copyOf(casesPer), drops.size(), List.copyOf(doubles), itemsCovered,
                withoutAPerson);
        return new TrialReportContent(entityName, zone, from, to, now, hardware, monthlyDocuments, totals, kinds, pages,
                codeLines(stopped), codeLines(refused), checked,
                new TrialReportContent.Speed(firstIn, lastOut, per100, per100Pages, estimate), delivered);
    }

    private static List<TrialReportContent.CodeLine> codeLines(Map<String, int[]> counts) {
        List<TrialReportContent.CodeLine> out = new ArrayList<>();
        counts.forEach((code, n) -> out.add(new TrialReportContent.CodeLine(code, n[0], n[1])));
        out.sort(Comparator.comparingInt(TrialReportContent.CodeLine::cases).reversed()
                .thenComparing(TrialReportContent.CodeLine::code));
        return out;
    }

    /** True when the finding's last decision was a person's (decided_by holds an actor id, not AUTO:...). */
    static boolean byAPerson(FindingRow f) {
        return f.decidedBy() != null && !f.decidedBy().isBlank() && !f.decidedBy().startsWith("AUTO:");
    }

    static List<TrialReportContent.KindLine> kinds(List<FindingRow> findings) {
        Map<String, int[]> per = new TreeMap<>(SensitiveTypeNames.order());
        for (FindingRow f : findings) {
            if ("UNREAD_PAGE".equals(f.kind())) continue; // a page to check, not an item found
            int[] n = per.computeIfAbsent(code(f.kind(), "UNKNOWN"), k -> new int[6]);
            n[0]++;
            switch (f.status()) {
                case "DETECTED" -> n[5]++;
                case "DISMISSED", "OVERRIDDEN" -> n[byAPerson(f) ? 3 : 4]++;
                default -> n[byAPerson(f) ? 2 : 1]++;
            }
        }
        List<TrialReportContent.KindLine> out = new ArrayList<>();
        per.forEach((kind, n) -> out.add(new TrialReportContent.KindLine(kind, n[0], n[1], n[2], n[3], n[4], n[5])));
        return out;
    }

    /**
     * Pages that wait for a person: the waiting findings (DETECTED) of the cases in Review, by distinct document page.
     * A page is unreadable when every reason it carries says the page could not be read (task 0303 Q3), else it is a page
     * LexaVault could not decide alone.
     */
    static TrialReportContent.Pages pages(List<CaseRow> cases, Map<UUID, Bucket> bucketOf, Map<UUID, Integer> caseNumber,
                                          Map<UUID, DocumentRow> documents, List<FindingRow> findings) {
        Map<String, TreeSet<String>> reasonsOfPage = new LinkedHashMap<>();
        Map<String, int[]> where = new HashMap<>();
        Map<String, UUID> caseOfPage = new HashMap<>();
        Set<UUID> casesWithAPage = new java.util.HashSet<>();
        for (FindingRow f : findings) {
            if (!"DETECTED".equals(f.status())) continue;
            DocumentRow d = documents.get(f.documentId());
            if (d == null || bucketOf.get(d.packageId()) != Bucket.IN_REVIEW) continue;
            String key = d.id() + "/" + f.page();
            TreeSet<String> reasons = reasonsOfPage.computeIfAbsent(key, k -> new TreeSet<>());
            reasons.addAll(ReviewReasons.of(f.waiting()));
            where.putIfAbsent(key, new int[]{caseNumber.get(d.packageId()), d.number(), f.page()});
            caseOfPage.putIfAbsent(key, d.packageId());
            casesWithAPage.add(d.packageId());
        }
        List<TrialReportContent.PageLine> lines = new ArrayList<>();
        Map<String, Integer> reasonCounts = new TreeMap<>();
        int unreadable = 0;
        Set<UUID> caseWithAReadablePage = new java.util.HashSet<>();
        for (Map.Entry<String, TreeSet<String>> e : reasonsOfPage.entrySet()) {
            int[] w = where.get(e.getKey());
            List<String> reasons = e.getValue().isEmpty() ? List.of("PAGE_CHECK:UNREAD") : List.copyOf(e.getValue());
            boolean cannotRead = reasons.stream().allMatch(ReviewReasons::unreadable);
            if (cannotRead) unreadable++;
            else caseWithAReadablePage.add(caseOfPage.get(e.getKey()));
            for (String r : reasons) reasonCounts.merge(r, 1, Integer::sum);
            lines.add(new TrialReportContent.PageLine(w[0], w[1], w[2], cannotRead, reasons));
        }
        lines.sort(Comparator.comparingInt(TrialReportContent.PageLine::caseNumber)
                .thenComparingInt(TrialReportContent.PageLine::documentNumber)
                .thenComparingInt(TrialReportContent.PageLine::page));
        List<TrialReportContent.ReasonCount> counted = new ArrayList<>();
        reasonCounts.forEach((code, n) -> counted.add(new TrialReportContent.ReasonCount(code, n)));
        counted.sort(Comparator.comparingInt(TrialReportContent.ReasonCount::pages).reversed()
                .thenComparing(TrialReportContent.ReasonCount::code));
        int fieldCheckOnly = (int) cases.stream()
                .filter(c -> bucketOf.get(c.id()) == Bucket.IN_REVIEW && !casesWithAPage.contains(c.id())).count();
        // The owner's terms (principle 0): true review only when every waiting page is one no one can read; a case
        // with a readable page waiting, or held by its fields' check alone, is system review.
        int trueReview = (int) casesWithAPage.stream().filter(id -> !caseWithAReadablePage.contains(id)).count();
        int systemReview = caseWithAReadablePage.size() + fieldCheckOnly;
        return new TrialReportContent.Pages(lines.size(), unreadable, lines.size() - unreadable, List.copyOf(counted),
                List.copyOf(lines), fieldCheckOnly, trueReview, systemReview);
    }

    /**
     * The checks of the delivered documents (from the audit rows, as the redaction record reads them) and the pages the
     * final and second checks sent to a person over the whole trial.
     */
    static TrialReportContent.Checks checks(List<DocumentRow> documents, Map<UUID, Bucket> bucketOf, List<CheckRow> rows) {
        Set<UUID> delivered = new java.util.HashSet<>();
        for (DocumentRow d : documents) if (bucketOf.get(d.packageId()) == Bucket.DELIVERED) delivered.add(d.id());
        Set<UUID> verified = new java.util.HashSet<>();
        Set<UUID> failed = new java.util.HashSet<>();
        Set<UUID> finalChecked = new java.util.HashSet<>();
        Set<UUID> secondChecked = new java.util.HashSet<>();
        int sent = 0;
        for (CheckRow r : rows) {
            boolean success = "SUCCESS".equals(r.outcome());
            if (!"DOCUMENT_REDACTION_VERIFIED".equals(r.action()) && success && r.detail() != null) {
                Matcher m = PAGES_TO_CHECK.matcher(r.detail());
                if (m.find()) sent += Integer.parseInt(m.group(1));
            }
            if (!delivered.contains(r.documentId())) continue;
            switch (r.action()) {
                case "DOCUMENT_REDACTION_VERIFIED" -> (success ? verified : failed).add(r.documentId());
                case "DOCUMENT_FINAL_CHECK" -> { if (success) finalChecked.add(r.documentId()); }
                case "DOCUMENT_SECOND_CHECK" -> { if (success) secondChecked.add(r.documentId()); }
                default -> { }
            }
        }
        // A document verified on a later try counts as verified; its earlier failure is not a leak (it was never sent).
        failed.removeAll(verified);
        int notVerified = (int) delivered.stream().filter(d -> !verified.contains(d)).count();
        return new TrialReportContent.Checks(delivered.size(), verified.size(), failed.size(), finalChecked.size(),
                secondChecked.size(), notVerified, sent);
    }

    /** Each delivered document's items, by case and document number. */
    static List<TrialReportContent.DocumentItems> delivered(Map<UUID, Bucket> bucketOf, Map<UUID, Integer> caseNumber,
                                                           Map<UUID, DocumentRow> documents, List<FindingRow> findings) {
        Map<UUID, List<TrialReportContent.Item>> items = new HashMap<>();
        for (FindingRow f : findings) {
            DocumentRow d = documents.get(f.documentId());
            if (d == null || bucketOf.get(d.packageId()) != Bucket.DELIVERED) continue;
            String decided = f.decidedBy() == null || f.decidedBy().isBlank() ? null : byAPerson(f) ? "PERSON" : "AUTOMATIC";
            String outcome = switch (f.status()) {
                case "DISMISSED", "OVERRIDDEN" -> "NOT_HIDDEN";
                case "DETECTED" -> "WAITING";
                default -> "HIDDEN";
            };
            items.computeIfAbsent(d.id(), k -> new ArrayList<>()).add(new TrialReportContent.Item(f.page(),
                    code(f.kind(), "UNKNOWN"), outcome, code(f.foundBy(), null), decided, code(f.heldReason(), null)));
        }
        List<TrialReportContent.DocumentItems> out = new ArrayList<>();
        for (DocumentRow d : documents.values()) {
            if (bucketOf.get(d.packageId()) != Bucket.DELIVERED) continue;
            List<TrialReportContent.Item> list = new ArrayList<>(items.getOrDefault(d.id(), List.of()));
            list.sort(Comparator.comparingInt(TrialReportContent.Item::page).thenComparing(TrialReportContent.Item::kind,
                    SensitiveTypeNames.order()));
            out.add(new TrialReportContent.DocumentItems(caseNumber.get(d.packageId()), d.number(), List.copyOf(list)));
        }
        out.sort(Comparator.comparingInt(TrialReportContent.DocumentItems::caseNumber)
                .thenComparingInt(TrialReportContent.DocumentItems::documentNumber));
        return out;
    }

    /** The value when it is a code word, else {@code fallback}: free text from a row never reaches the report. */
    static String code(String value, String fallback) {
        return value != null && CODE.matcher(value).matches() ? value : fallback;
    }

    static String fileName(Tenant tenant, Instant from) {
        String slug = tenant.slug() == null ? "entity" : tenant.slug().replaceAll("[^a-z0-9-]", "");
        if (slug.isBlank()) slug = "entity";
        return "trial-report-" + slug + "-" + from.toString().substring(0, 10) + ".pdf";
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
