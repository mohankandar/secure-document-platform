package com.securedoc.platform.application.detection.clerk;

import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.detection.clerk.ClerkRules.Decision;
import com.securedoc.platform.application.detection.clerk.ClerkService.Counts;
import com.securedoc.platform.application.detection.clerk.ClerkService.Item;
import com.securedoc.platform.application.detection.clerk.ClerkService.PageQuestion;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.ClerkPort;
import com.securedoc.platform.application.port.out.ClerkPort.Reply;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Task 0336: the CLERK job's work for one document, in the two phases {@link ClerkService} describes. {@link #ask} runs
 * before the job's transaction (no database connection is held while the model works): it reads the asked findings,
 * the pages' words (as detection reads them) and images, and asks the clerk page by page. {@link #apply} runs in the
 * job's transaction: the findings are read again, decided by our rules, and saved only while still DETECTED. Every
 * failure leaves the items with a person. Logs counts only ({@code CLERK_DECIDED}), never a value.
 */
public final class ClerkStep implements ClerkJob {
    private static final Logger log = LoggerFactory.getLogger(ClerkStep.class);

    /** What {@link #ask} found and was told; empty items when there is nothing to ask. */
    public record Prepared(List<Item> items, Map<Integer, PageWords> pages, Map<Integer, PageQuestion> questions,
                           Map<Integer, Reply> replies, Set<EntityType> kindsOn, long millis) {

        public static Prepared nothing() {
            return new Prepared(List.of(), Map.of(), Map.of(), Map.of(), Set.of(), 0);
        }

        /**
         * Task 0336 (C's review 13 Dec, item 5): a page was not answered as an AI server outage leaves it (the server not
         * reachable, timed out, busy or failing: {@code NOT_AVAILABLE}, {@code TIMEOUT}, {@code HTTP_429},
         * {@code HTTP_5xx}). The pipeline then asks the outage probe whether the servers are down.
         */
        public boolean notAnsweredAsAnOutage() {
            return replies.values().stream().filter(r -> !r.answered()).map(Reply::reasonCode)
                    .anyMatch(Prepared::outageCode);
        }

        static boolean outageCode(String code) {
            return code != null && (code.equals("NOT_AVAILABLE") || code.equals("TIMEOUT") || code.equals("HTTP_429")
                    || code.matches("HTTP_5\\d\\d"));
        }

        @Override
        public String toString() {
            return "Prepared[" + items.size() + " items, " + questions.size() + " pages]";
        }
    }

    private final FindingRepository findings;
    private final ArtifactRepository artifacts;
    private final StoragePort storage;
    private final TextExtractionPort text;
    private final PageImagePort images;
    private final ClerkPort clerk;
    private final TenantRedactionPolicyRepository policies;
    private final boolean zoneOcrTolerant;
    private final Clock clock;

    public ClerkStep(FindingRepository findings, ArtifactRepository artifacts, StoragePort storage,
                     TextExtractionPort text, PageImagePort images, ClerkPort clerk,
                     TenantRedactionPolicyRepository policies, boolean zoneOcrTolerant, Clock clock) {
        this.findings = Objects.requireNonNull(findings);
        this.artifacts = Objects.requireNonNull(artifacts);
        this.storage = Objects.requireNonNull(storage);
        this.text = Objects.requireNonNull(text);
        this.images = Objects.requireNonNull(images);
        this.clerk = Objects.requireNonNull(clerk);
        this.policies = Objects.requireNonNull(policies);
        this.zoneOcrTolerant = zoneOcrTolerant;
        this.clock = Objects.requireNonNull(clock);
    }

    /** Whether the document has an item the clerk would be asked about (read in the gathering's transaction). */
    @Override
    public boolean hasAskedItems(TenantId tenantId, DocumentId documentId) {
        return findings.findByDocumentIdAndTenantId(documentId, tenantId).stream().anyMatch(ClerkService::asked);
    }

    /** Phase 1, outside any transaction. A page that cannot be read or rendered is not asked (its items stay). */
    @Override
    public Prepared ask(TenantId tenantId, DocumentId documentId) {
        long started = System.nanoTime();
        List<Item> items = findings.findByDocumentIdAndTenantId(documentId, tenantId).stream()
                .filter(ClerkService::asked).map(ClerkService::item).toList();
        if (items.isEmpty()) return Prepared.nothing();
        Optional<Artifact> original = artifacts.findByDocumentIdAndTenantId(documentId, tenantId).stream()
                .filter(a -> a.artifactType() == ArtifactType.ORIGINAL && a.isAvailable()).findFirst();
        if (original.isEmpty()) return Prepared.nothing();
        Set<Integer> pageNumbers = new TreeSet<>();
        items.forEach(i -> pageNumbers.add(i.page()));
        Map<Integer, PageWords> pages = new LinkedHashMap<>();
        try (InputStream content = storage.retrieve(original.get().storageReference())) {
            for (PageText page : text.extractReadable(content, "application/pdf", pageNumbers).pages()) {
                if (pageNumbers.contains(page.pageNumber())) pages.put(page.pageNumber(), PageWords.fromPageText(page));
            }
        } catch (Exception notRead) {
            log.warn("CLERK_PAGES_NOT_READ document={} type={}", documentId, notRead.getClass().getSimpleName());
            return Prepared.nothing();
        }
        Map<Integer, PageQuestion> questions = ClerkService.questions(items, pages, zoneOcrTolerant);
        Map<Integer, Reply> replies = new LinkedHashMap<>();
        for (PageQuestion q : questions.values()) {
            try (InputStream content = storage.retrieve(original.get().storageReference())) {
                PageImagePort.PageImage image = images.render(content, q.page(), VisionModelPort.IMAGE_LONG_SIDE);
                replies.put(q.page(), clerk.ask(image, q.page(), q.suspects(), q.asked()));
                traceQuestion(q, replies.get(q.page()));
            } catch (Exception notRendered) {
                if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("The clerk was interrupted");
                log.warn("CLERK_PAGE_NOT_RENDERED document={} page={} type={}", documentId, q.page(),
                        notRendered.getClass().getSimpleName());
                replies.put(q.page(), Reply.notAnswered("PAGE_NOT_PREPARED"));
            }
        }
        TenantRedactionPolicy policy = policies.findByTenantId(tenantId)
                .orElseGet(() -> TenantRedactionPolicy.defaults(tenantId));
        return new Prepared(items, pages, questions, replies, Set.copyOf(policy.enabledEntityTypes()),
                (System.nanoTime() - started) / 1_000_000L);
    }

    /** Phase 2, in the job's transaction: decided by our rules, saved only while each finding is still DETECTED. */
    @Override
    public Counts apply(TenantId tenantId, DocumentId documentId, Prepared prepared) {
        if (prepared.items().isEmpty()) return new Counts(0, 0, 0, 0);
        Map<String, Decision> decisions = decidedOrNone(documentId, () -> ClerkService.decide(prepared.items(),
                prepared.pages(), prepared.questions(), prepared.replies(), prepared.kindsOn(), LocalDate.now(clock)));
        List<Finding> asked = findings.findByDocumentIdAndTenantId(documentId, tenantId).stream()
                .filter(f -> decisions.containsKey(f.id().value().toString())).filter(ClerkService::asked).toList();
        traceDecisions(prepared.items(), decisions);
        Counts counts = ClerkService.apply(asked, decisions);
        int saved = 0;
        for (Finding f : asked) {
            if (f.status() != com.securedoc.platform.domain.finding.FindingStatus.DETECTED
                    && findings.saveDecisionIfPending(f)) saved++;
        }
        long answered = prepared.replies().values().stream().filter(Reply::answered).count();
        log.info("CLERK_DECIDED document={} asked={} covered={} keepHints={} person={} saved={} pages={} answered={}"
                        + " profile={} millis={}", documentId, counts.asked(), counts.covered(), counts.kept(),
                counts.person(), saved, prepared.questions().size(), answered, ClerkPort.PROFILE, prepared.millis());
        return counts;
    }

    /**
     * The decisions, or none when deciding fails: the clerk is a helper, so a failure leaves every item with a person
     * and never stops the case (proof round 20261212-231457: ts1w-37 stopped with LV-SYS-001 on an unexpected error
     * here). Nothing is saved before this point. Logged with the type and where it was thrown (codes only).
     */
    static Map<String, Decision> decidedOrNone(DocumentId documentId,
                                               java.util.function.Supplier<Map<String, Decision>> decide) {
        try {
            return decide.get();
        } catch (RuntimeException failure) {
            log.warn("CLERK_NOT_DECIDED document={} type={} at={}", documentId, failure.getClass().getSimpleName(),
                    thrownAt(failure));
            return Map.of();
        }
    }

    /** The first of our own frames in {@code failure}'s stack ({@code Class.method:line}), else the first frame. */
    public static String thrownAt(Throwable failure) {
        StackTraceElement[] frames = failure.getStackTrace();
        for (StackTraceElement f : frames) {
            if (f.getClassName().startsWith("com.securedoc.")) {
                return f.getClassName().substring(f.getClassName().lastIndexOf('.') + 1) + "." + f.getMethodName()
                        + ":" + f.getLineNumber();
            }
        }
        return frames.length == 0 ? "unknown" : frames[0].getClassName() + "." + frames[0].getMethodName() + ":"
                + frames[0].getLineNumber();
    }

    /** The development debug trace (off: nothing): the page's suspects, the ids asked, and the clerk's reply. */
    static void traceQuestion(PageQuestion q, Reply reply) {
        if (!DebugTrace.on()) return;
        List<Map<String, Object>> suspects = q.suspects().stream().map(s -> DebugTrace.data(
                "id", s.id(), "source", s.source().name(), "zoneKind", s.zoneKind() == null ? null : s.zoneKind().name(),
                "text", s.text(), "box", List.of(s.place().left(), s.place().top(), s.place().width(),
                        s.place().height()))).toList();
        List<Map<String, Object>> answers = reply.answers().values().stream().map(a -> DebugTrace.data(
                "id", a.id(), "kind", a.kind(), "reason", a.reason())).toList();
        DebugTrace.record(q.page(), "clerk.question", DebugTrace.data("profile", ClerkPort.PROFILE,
                "suspects", suspects, "asked", List.copyOf(q.asked())));
        DebugTrace.record(q.page(), "clerk.reply", DebugTrace.data("answered", reply.answered(),
                "reasonCode", reply.reasonCode(), "answers", answers));
        for (var s : q.suspects()) {
            if (s.place().isBox()) DebugTrace.box(q.page(), "clerk", "suspect " + s.id(), s.place().left(),
                    s.place().top(), s.place().width(), s.place().height());
        }
    }

    /** The development debug trace (off: nothing): what our rules made of each asked item's answer. */
    static void traceDecisions(List<Item> items, Map<String, Decision> decisions) {
        if (!DebugTrace.on()) return;
        for (Item item : items) {
            Decision d = decisions.get(item.findingId());
            DebugTrace.record(item.page(), "clerk.decision", DebugTrace.data("finding", item.findingId(),
                    "itemKind", item.kind().name(), "outcome", d == null ? "NOT_DECIDED" : d.outcome().name(),
                    "answerKind", d == null || d.kind() == null ? null : d.kind().name(),
                    "why", d == null ? null : d.why()));
        }
    }
}
