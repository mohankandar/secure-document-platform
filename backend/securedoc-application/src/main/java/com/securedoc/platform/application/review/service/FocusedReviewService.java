package com.securedoc.platform.application.review.service;

import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ReviewAlreadyDecidedException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.in.ListReviewItemsQuery;
import com.securedoc.platform.application.port.in.ResolveReviewItemUseCase;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.application.review.command.ResolveReviewItemCommand;
import com.securedoc.platform.application.review.model.ReviewReason;
import com.securedoc.platform.application.review.model.ReviewResolution;
import com.securedoc.platform.application.review.result.ResolveReviewItemResult;
import com.securedoc.platform.application.review.result.ReviewBoundingBoxSummary;
import com.securedoc.platform.application.review.result.ReviewItemSummary;
import com.securedoc.platform.application.review.result.ReviewQueueResult;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.application.review.result.ReviewFoundText;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * V1 finding-focused review service. It deliberately avoids assignment/create/start task mechanics:
 * role authorization is enforced at the API edge, and resolving the last uncertain finding
 * automatically resumes redaction/delivery.
 */
public final class FocusedReviewService implements ListReviewItemsQuery, ResolveReviewItemUseCase {

    private final PackageRepository packageRepository;
    private final DocumentRepository documentRepository;
    private final FindingRepository findingRepository;
    private final TenantRedactionPolicyRepository tenantRedactionPolicyRepository;
    private final PackageProcessingDispatcher packageProcessingDispatcher;
    private final AuditService auditService;
    private final ReviewFoundTextReader foundTextReader;

    public FocusedReviewService(PackageRepository packageRepository,
                                DocumentRepository documentRepository,
                                FindingRepository findingRepository,
                                TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
                                PackageProcessingDispatcher packageProcessingDispatcher,
                                AuditService auditService,
                                ReviewFoundTextReader foundTextReader) {
        this.foundTextReader = Objects.requireNonNull(foundTextReader);
        this.packageRepository = Objects.requireNonNull(packageRepository);
        this.documentRepository = Objects.requireNonNull(documentRepository);
        this.findingRepository = Objects.requireNonNull(findingRepository);
        this.tenantRedactionPolicyRepository = Objects.requireNonNull(tenantRedactionPolicyRepository);
        this.packageProcessingDispatcher = Objects.requireNonNull(packageProcessingDispatcher);
        this.auditService = Objects.requireNonNull(auditService);
    }

    private com.securedoc.platform.application.intake.CasePriorityService priorities;

    /** Task 0073: the same service, Urgent cases first. Without it every case is Normal. */
    public FocusedReviewService withPriorities(com.securedoc.platform.application.intake.CasePriorityService priorities) {
        this.priorities = Objects.requireNonNull(priorities);
        return this;
    }

    private ReviewDecidedFootprint footprint = ReviewDecidedFootprint.NONE;
    private java.util.function.Consumer<Runnable> together = Runnable::run;

    /**
     * Task 0311: when the last open item is decided, the case leaving Review and its REVIEW_DECIDED footprint row are
     * stored in one transaction ({@code together} joins the caller's or opens one), so neither stands without the other.
     */
    public FocusedReviewService withFootprint(ReviewDecidedFootprint footprint,
                                              java.util.function.Consumer<Runnable> together) {
        this.footprint = Objects.requireNonNull(footprint);
        this.together = Objects.requireNonNull(together);
        return this;
    }

    private com.securedoc.platform.application.port.out.LabelSpellingStore labelSpellings;

    /** Task 0168 part 3a: counts the label spellings of Redact decisions. Without it nothing is counted. */
    public FocusedReviewService withLabelSpellings(com.securedoc.platform.application.port.out.LabelSpellingStore store) {
        this.labelSpellings = Objects.requireNonNull(store);
        return this;
    }

    /**
     * Task 0168 part 3a (owner 2 Dec 08:10): a Redact on an AI or vision proposal whose label the rules do not know counts
     * its document once for that label spelling (normalised), per entity. Keep visible does not count; nor does an item
     * with no label read. Never a value. A failure to count never fails the decision: it is logged with its type only.
     */
    private void countLabelSpelling(Finding finding, TenantId tenantId) {
        if (labelSpellings == null || finding.placement() == null) return;
        String reason = finding.placement().reason();
        if (!com.securedoc.platform.domain.finding.FindingPlacement.LABEL_NOT_RECOGNISED.equals(reason)
                && !com.securedoc.platform.domain.finding.FindingPlacement.LABELS_NOT_RECOGNISED_ON_PAGE.equals(reason)) return;
        String spelling = com.securedoc.platform.application.detection.service.LabelSpelling.normalise(
                finding.placement().labelWords());
        if (spelling == null) return;
        try {
            labelSpellings.countRedact(tenantId, finding.entityType(), spelling, finding.documentId(),
                    java.time.Instant.now());
        } catch (RuntimeException failed) {
            org.slf4j.LoggerFactory.getLogger(FocusedReviewService.class)
                    .warn("LABEL_SPELLING_NOT_COUNTED type={}", failed.getClass().getSimpleName());
        }
    }

    @Override
    public ReviewQueueResult execute(TenantId tenantId, Optional<PackageId> packageId, int limit) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(packageId);
        // Task 0186 (with 0158, LV-025): one case's open findings are all returned (Review opens one case at a time and
        // must reach every one of them); the list over every case keeps its cap of 100.
        int safeLimit = packageId.isPresent() ? Integer.MAX_VALUE : Math.max(1, Math.min(100, limit));
        List<ReviewItemSummary> result = new ArrayList<>();
        Map<FindingId, Finding> findingsById = new HashMap<>();
        Map<DocumentId, Document> documentsById = new HashMap<>();

        // Global review stays tenant-wide. When entered from Intake Details, fetch only that package
        // so the backend enforces the same package scope as the UI instead of client-side filtering.
        // Task 0135 (LV-001): tenant-wide means every case in Review, chosen in SQL; it used to be the first 250
        // cases of any status, in no order, so a case in Review could be missing from the queue and its count.
        List<DocumentPackage> packages = packageId
                .map(id -> List.of(packageRepository.findByIdAndTenantId(id, tenantId)
                        .orElseThrow(() -> new NotFoundException("DocumentPackage", id.toString()))))
                .orElseGet(() -> packageRepository.findInReview(tenantId));

        Map<PackageId, com.securedoc.platform.domain.pipeline.PipelinePriority> casePriorities = priorities == null ? Map.of()
                : priorities.find(tenantId, packages.stream().map(DocumentPackage::id).toList());
        Map<PackageId, java.time.Instant> createdAt = new HashMap<>();
        packages.forEach(pkg -> createdAt.put(pkg.id(), pkg.createdAt()));
        Map<DocumentId, PackageId> caseOf = new HashMap<>();
        for (DocumentPackage pkg : packages) {
            if (pkg.status() != PackageStatus.PENDING_REVIEW && pkg.status() != PackageStatus.IN_REVIEW) {
                continue;
            }
            // Task 0135: the case comes with its documents (both paths above), so they are not read a second time.
            for (Document document : pkg.documents()) {
                caseOf.put(document.id(), pkg.id());
                documentsById.put(document.id(), document);
            }
        }
        // Task 0186 (with 0158): every waiting finding of those documents in one query, not one query per document.
        TenantRedactionPolicy policy = tenantRedactionPolicyRepository.findByTenantId(tenantId)
                .orElseGet(() -> TenantRedactionPolicy.defaults(tenantId));
        for (Finding finding : findingRepository.findDetectedByDocumentIds(caseOf.keySet(), tenantId)) {
            // Actionable queue means a finding that is still pending on a package that is still in review.
            // Historical confirmed/dismissed/redacted findings never contribute to the active count.
            if (finding.status() != FindingStatus.DETECTED || finding.location().pageNumber() < 1
                    || !caseOf.containsKey(finding.documentId())) {
                continue;
            }
            result.add(toSummary(caseOf.get(finding.documentId()), documentsById.get(finding.documentId()), finding,
                    policy));
            findingsById.put(finding.id(), finding);
        }

        List<ReviewItemSummary> sorted = result.stream()
                .sorted(Comparator
                        // Task 0073: Urgent, Normal, Low; the oldest case first within each.
                        .comparing((ReviewItemSummary item) -> casePriorities.getOrDefault(item.packageId(),
                                com.securedoc.platform.domain.pipeline.PipelinePriority.NORMAL).rank())
                        .thenComparing(item -> createdAt.get(item.packageId()))
                        .thenComparing(item -> item.packageId().toString())
                        .thenComparing(item -> item.documentId().toString())
                        .thenComparingInt(ReviewItemSummary::pageNumber)
                        .thenComparing(item -> item.findingId().toString()))
                .toList();
        List<ReviewItemSummary> page = sorted.stream().limit(safeLimit).toList();
        double threshold = policy.autoRedactThreshold();
        return new ReviewQueueResult(withFoundText(page, findingsById, documentsById), sorted.size(), threshold);
    }

    /**
     * Adds the found text to the returned items only, reading each document's text once.
     * Items whose text cannot be read safely keep {@code foundText == null}.
     */
    private List<ReviewItemSummary> withFoundText(List<ReviewItemSummary> page,
                                                  Map<FindingId, Finding> findingsById,
                                                  Map<DocumentId, Document> documentsById) {
        Map<DocumentId, List<Finding>> byDocument = new LinkedHashMap<>();
        for (ReviewItemSummary item : page) {
            byDocument.computeIfAbsent(item.documentId(), id -> new ArrayList<>())
                    .add(findingsById.get(item.findingId()));
        }
        Map<FindingId, ReviewFoundText> texts = new HashMap<>();
        byDocument.forEach((documentId, findings) ->
                texts.putAll(foundTextReader.read(documentsById.get(documentId), findings)));
        return page.stream()
                .map(item -> item.withFoundText(texts.get(item.findingId())))
                .toList();
    }

    /**
     * Task 0023 (D5, #160): two reviewers deciding the same item. The repository saves the decision only while the
     * stored item is still pending (and refuses a save that meets another in the database, instead of a 500), so
     * the second reviewer gets the same code as above.
     */
    private void saveDecision(Finding decided) {
        if (!findingRepository.saveDecisionIfPending(decided)) throw new ReviewAlreadyDecidedException();
    }

    @Override
    public ResolveReviewItemResult execute(ResolveReviewItemCommand command) {
        Objects.requireNonNull(command);

        Finding finding = findingRepository.findByIdAndTenantId(command.findingId(), command.tenantId())
                .orElseThrow(() -> new NotFoundException("Finding", command.findingId().toString()));
        if (finding.status() != FindingStatus.DETECTED) {
            // Task 0023 (D5, #160): one code for "already decided by someone else" (409 REVIEW_ALREADY_DECIDED).
            throw new ReviewAlreadyDecidedException();
        }

        Document document = documentRepository.findByIdAndTenantId(finding.documentId(), command.tenantId())
                .orElseThrow(() -> new NotFoundException("Document", finding.documentId().toString()));
        DocumentPackage pkg = packageRepository.findByIdAndTenantId(document.packageId(), command.tenantId())
                .orElseThrow(() -> new NotFoundException("DocumentPackage", document.packageId().toString()));
        if (pkg.status() != PackageStatus.PENDING_REVIEW && pkg.status() != PackageStatus.IN_REVIEW) {
            throw new ValidationException(LvErrorCode.REV_002, "Package is not awaiting manual review");
        }

        if (finding.entityType() == EntityType.UNREAD_PAGE) {
            // Task 0074: only the page check decides it, with "I have reviewed this page".
            throw new ValidationException(LvErrorCode.REV_004, "Confirm that you have reviewed this page");
        }

        // Task 0105: only a box that differs from the one there is a person's placing; the same box sent with a plain
        // confirmation changes nothing and is not recorded as moved.
        boolean moved = command.hasBoundingBoxAdjustment() && finding.placeByPerson(FindingLocation.BoundingBox.of(
                command.left(), command.top(), command.width(), command.height()), command.actorId(), java.time.Instant.now());

        String safeReason = ReviewTextSanitizer.sanitizeReason(command.reason());
        // Task 0258 (owner 6 Dec 09:06): a finding with no place is never kept visible in one click. The reviewer draws
        // a box, or ticks "I checked, there is no <kind> here"; without either it is refused (fail closed).
        boolean checkedNoValue = false;
        // Task 0294: why it was held, kept with the person's decision.
        com.securedoc.platform.application.review.model.HeldReasons.note(finding, reviewMode(command.tenantId()));
        if (command.resolution() == ReviewResolution.CONFIRM) {
            if (!finding.location().hasBoundingBox()) {
                throw new ValidationException(LvErrorCode.REV_006, "Finding location must be adjusted before confirmation");
            }
            finding.confirm(command.actorId(), safeReason);
        } else {
            if (!finding.location().hasBoundingBox()) {
                if (!command.checkedNoValue()) {
                    throw new ValidationException(LvErrorCode.REV_004,
                            "Draw a box, or confirm that you checked and there is no such value on the page");
                }
                checkedNoValue = true;
                safeReason = NO_VALUE_HERE;
            }
            finding.dismiss(command.actorId(), safeReason);
        }
        // Task 0023 (D5): the decision is saved before it is audited, so a refused (already decided) decision
        // leaves no audit row that claims it was made.
        saveDecision(finding);
        if (command.resolution() == ReviewResolution.CONFIRM) countLabelSpelling(finding, command.tenantId());
        if (moved) {
            auditService.recordSuccess(command.tenantId(), command.actorId(),
                    AuditAction.FINDING_BOUNDING_BOX_UPDATED, "Finding", finding.id().toString(), pkg.id(),
                    command.correlationId(), "Box adjusted during focused review: " + boxPosition(finding));
        }
        if (command.resolution() == ReviewResolution.CONFIRM) {
            auditService.recordSuccess(command.tenantId(), command.actorId(),
                    AuditAction.FINDING_CONFIRMED, "Finding", finding.id().toString(), pkg.id(),
                    command.correlationId(), "Focused review confirmed finding: type=" + finding.entityType());
        } else {
            auditService.recordSuccess(command.tenantId(), command.actorId(),
                    AuditAction.FINDING_DISMISSED, "Finding", finding.id().toString(), pkg.id(),
                    command.correlationId(), checkedNoValue
                            ? "Focused review: checked, no value of this type on the page: type=" + finding.entityType()
                            : "Focused review dismissed finding: type=" + finding.entityType());
        }

        return new ResolveReviewItemResult(finding.id(), pkg.id(), finding.status(),
                resumeWhenDecided(pkg, command.tenantId(), command.actorId(), command.correlationId()));
    }

    /** Task 0258: the reason kept with a finding the reviewer checked and found no value for. Never a value. */
    static final String NO_VALUE_HERE = "Checked: no value of this type on the page";

    /**
     * Task 0258 (U6): where the box now is, as fractions of the page (page number, left, top, width, height). The
     * position only: never the value or any text under it.
     */
    static String boxPosition(Finding finding) {
        FindingLocation location = finding.location();
        FindingLocation.BoundingBox box = location.boundingBox();
        if (box == null) return "page=" + location.pageNumber();
        return String.format(java.util.Locale.ROOT, "page=%d, left=%.4f, top=%.4f, width=%.4f, height=%.4f",
                location.pageNumber(), box.left(), box.top(), box.width(), box.height());
    }

    /** The boxes one page check may draw. */
    private static final int MAX_BOXES = 200;

    /**
     * Task 0074: a person reviewed an unreadable page by hand and drew any number of boxes on it (none when it holds
     * nothing to redact). Each box becomes a confirmed finding, so it is redacted as any other; then the "Page to check"
     * is decided. Run it in one transaction: the boxes are never saved without the decision, nor the decision without
     * its boxes. The audit record has the page number and the number of boxes, never content.
     */
    public ResolveReviewItemResult checkPage(FindingId findingId, TenantId tenantId, ActorId actorId,
                                             CorrelationId correlationId, boolean reviewed,
                                             List<FindingLocation.BoundingBox> boxes) {
        if (!reviewed) throw new ValidationException(LvErrorCode.REV_004, "Confirm that you have reviewed this page");
        if (boxes.size() > MAX_BOXES) {
            throw new ValidationException(LvErrorCode.REV_006, "A page can have up to " + MAX_BOXES + " boxes");
        }
        Finding page = findingRepository.findByIdAndTenantId(findingId, tenantId)
                .orElseThrow(() -> new NotFoundException("Finding", findingId.toString()));
        if (page.status() != FindingStatus.DETECTED) throw new ReviewAlreadyDecidedException();
        if (page.entityType() != EntityType.UNREAD_PAGE) {
            throw new ValidationException(LvErrorCode.REV_006, "Only a page to check can be checked by hand");
        }
        Document document = documentRepository.findByIdAndTenantId(page.documentId(), tenantId)
                .orElseThrow(() -> new NotFoundException("Document", page.documentId().toString()));
        DocumentPackage pkg = packageRepository.findByIdAndTenantId(document.packageId(), tenantId)
                .orElseThrow(() -> new NotFoundException("DocumentPackage", document.packageId().toString()));
        if (pkg.status() != PackageStatus.PENDING_REVIEW && pkg.status() != PackageStatus.IN_REVIEW) {
            throw new ValidationException(LvErrorCode.REV_002, "Package is not awaiting manual review");
        }
        List<Finding> drawn = new ArrayList<>();
        for (FindingLocation.BoundingBox box : boxes) {
            Finding finding = Finding.create(tenantId, document.id(), EntityType.UNREAD_PAGE,
                    FindingLocation.withBounds(page.location().pageNumber(), 0, 0, box), Confidence.full(),
                    DetectorSource.of("review-page-check", "1.0.0"),
                    // Task 0105: a page check, drawn by a person; never without a reader.
                    com.securedoc.platform.domain.finding.FindingOrigin.of(
                            com.securedoc.platform.domain.finding.DetectionPath.PAGE_CHECK, List.of()));
            finding.applyPlacement(com.securedoc.platform.domain.finding.FindingPlacement.drawnBy(actorId, java.time.Instant.now()));
            finding.confirm(actorId, "Drawn by a person on an unreadable page");
            drawn.add(finding);
        }
        if (!drawn.isEmpty()) findingRepository.saveAll(drawn);
        com.securedoc.platform.application.review.model.HeldReasons.note(page, reviewMode(tenantId));
        page.dismiss(actorId, "Page reviewed by hand");
        saveDecision(page);
        auditService.recordSuccess(tenantId, actorId, AuditAction.REVIEW_PAGE_CHECKED, "Finding", page.id().toString(),
                pkg.id(), correlationId, "Unreadable page checked by hand: document=" + document.id()
                        + ", page=" + page.location().pageNumber() + ", boxes=" + drawn.size());
        return new ResolveReviewItemResult(page.id(), pkg.id(), page.status(),
                resumeWhenDecided(pkg, tenantId, actorId, correlationId));
    }

    /** Task 0186: what "Finish this page" did; {@code pagesChecked}: page checks closed as "nothing readable". */
    public record FinishPageResult(PackageId packageId, int covered, int alreadyDecided, int pagesChecked,
                                   boolean processingResumed) {
    }

    /** The values one "Finish this page" may cover. */
    private static final int MAX_FINISH = 500;

    /**
     * Task 0186 (owner design 1 Dec): "Finish this page" covers what the person was shown as still open on one page, and
     * records the look-over. Run it in one transaction. Every named value must be on that page and placed, and none may
     * be a page to check (those are finished with "Nothing readable" or "Mark a value"); otherwise nothing is done (fail
     * closed). A value someone else decided meanwhile is left as they decided it and counted. Each covered value has its
     * own FINDING_CONFIRMED audit row, as a single Redact has; the page gets one REVIEW_PAGE_FINISHED row with its number
     * and the count. Never a value.
     */
    public FinishPageResult finishPage(DocumentId documentId, int pageNumber, List<FindingId> findingIds, TenantId tenantId,
                                       ActorId actorId, CorrelationId correlationId) {
        return finishPage(documentId, pageNumber, findingIds, false, tenantId, actorId, correlationId);
    }

    /**
     * As above; with {@code nothingElseReadable} (the person ticked "I looked over the whole page; nothing else is
     * readable", owner mock-up 1 Dec) a page check of that page among the ids is closed as "Nothing readable" is: no box,
     * DISMISSED, one REVIEW_PAGE_CHECKED row. Without the tick a page check is refused (fail closed).
     */
    public FinishPageResult finishPage(DocumentId documentId, int pageNumber, List<FindingId> findingIds,
                                       boolean nothingElseReadable, TenantId tenantId, ActorId actorId,
                                       CorrelationId correlationId) {
        Objects.requireNonNull(documentId);
        Objects.requireNonNull(findingIds);
        if (findingIds.isEmpty() || findingIds.size() > MAX_FINISH) {
            throw new ValidationException(LvErrorCode.REV_006, "Name between 1 and " + MAX_FINISH + " values to finish a page");
        }
        Document document = documentRepository.findByIdAndTenantId(documentId, tenantId)
                .orElseThrow(() -> new NotFoundException("Document", documentId.toString()));
        DocumentPackage pkg = packageRepository.findByIdAndTenantId(document.packageId(), tenantId)
                .orElseThrow(() -> new NotFoundException("DocumentPackage", document.packageId().toString()));
        if (pkg.status() != PackageStatus.PENDING_REVIEW && pkg.status() != PackageStatus.IN_REVIEW) {
            throw new ValidationException(LvErrorCode.REV_002, "Package is not awaiting manual review");
        }
        List<Finding> open = new ArrayList<>();
        List<Finding> pageChecks = new ArrayList<>();
        int alreadyDecided = 0;
        for (FindingId id : new java.util.LinkedHashSet<>(findingIds)) {
            Finding finding = findingRepository.findByIdAndTenantId(id, tenantId)
                    .orElseThrow(() -> new NotFoundException("Finding", id.toString()));
            if (!finding.documentId().equals(documentId) || finding.location().pageNumber() != pageNumber) {
                throw new ValidationException(LvErrorCode.REV_006, "Every value must be on the page being finished");
            }
            if (finding.status() != FindingStatus.DETECTED) {
                alreadyDecided++;
                continue;
            }
            if (finding.entityType() == EntityType.UNREAD_PAGE) {
                if (!nothingElseReadable) {
                    throw new ValidationException(LvErrorCode.REV_004, "Confirm that nothing else on the page is readable");
                }
                pageChecks.add(finding);
                continue;
            }
            if (!finding.location().hasBoundingBox()) {
                throw new ValidationException(LvErrorCode.REV_006, "A value without a place can't be covered by finishing the page");
            }
            open.add(finding);
        }
        int covered = 0;
        ReviewMode mode = reviewMode(tenantId);
        for (Finding finding : open) {
            com.securedoc.platform.application.review.model.HeldReasons.note(finding, mode);
            finding.confirm(actorId, "Covered by finishing the page");
            if (!findingRepository.saveDecisionIfPending(finding)) {
                alreadyDecided++; // decided by someone else between the read and the save (task 0023)
                continue;
            }
            covered++;
            countLabelSpelling(finding, tenantId);
            auditService.recordSuccess(tenantId, actorId, AuditAction.FINDING_CONFIRMED, "Finding",
                    finding.id().toString(), pkg.id(), correlationId,
                    "Focused review confirmed finding by finishing the page: type=" + finding.entityType());
        }
        int pagesChecked = 0;
        for (Finding page : pageChecks) {
            com.securedoc.platform.application.review.model.HeldReasons.note(page, mode);
            page.dismiss(actorId, "Page reviewed by hand");
            if (!findingRepository.saveDecisionIfPending(page)) {
                alreadyDecided++;
                continue;
            }
            pagesChecked++;
            auditService.recordSuccess(tenantId, actorId, AuditAction.REVIEW_PAGE_CHECKED, "Finding", page.id().toString(),
                    pkg.id(), correlationId, "Unreadable page checked by hand: document=" + document.id()
                            + ", page=" + pageNumber + ", boxes=0");
        }
        auditService.recordSuccess(tenantId, actorId, AuditAction.REVIEW_PAGE_FINISHED, "Document", document.id().toString(),
                pkg.id(), correlationId, "Page finished in review: document=" + document.id() + ", page=" + pageNumber
                        + ", covered=" + covered + ", pagesChecked=" + pagesChecked + ", alreadyDecided=" + alreadyDecided);
        return new FinishPageResult(pkg.id(), covered, alreadyDecided, pagesChecked,
                resumeWhenDecided(pkg, tenantId, actorId, correlationId));
    }

    /** Task 0294: the entity's review mode now, for the held reason kept with a person's decision. */
    private ReviewMode reviewMode(TenantId tenantId) {
        return tenantRedactionPolicyRepository.findByTenantId(tenantId)
                .orElseGet(() -> TenantRedactionPolicy.defaults(tenantId)).reviewMode();
    }

    /** After the last open finding the case goes on; true when it did. */
    private boolean resumeWhenDecided(DocumentPackage pkg, TenantId tenantId, ActorId actorId,
                                      CorrelationId correlationId) {
        boolean processingResumed = false;
        if (!packageHasPendingFindings(pkg.id(), tenantId)) {
            // The human decision is complete at this point. Move the package out of review immediately
            // and dispatch the potentially slow redaction/verification/export continuation separately so
            // the review HTTP response is not held open while background document work runs.
            pkg.resumeProcessingAfterReview();
            together.accept(() -> {
                if (!packageRepository.changeStatus(pkg, java.util.Set.of(PackageStatus.PENDING_REVIEW, PackageStatus.IN_REVIEW))) {
                    // Task 0071: rejected meanwhile. The rejection stands.
                    throw new ValidationException(LvErrorCode.REV_002, "Package is not awaiting manual review");
                }
                footprint.record(pkg, actorId, ReviewDecidedFootprint.Outcome.APPROVED);
            });
            auditService.recordSuccess(tenantId, actorId,
                    AuditAction.PACKAGE_PROCESSING_STARTED, "DocumentPackage", pkg.id().toString(),
                    correlationId, "Package processing resumed after final manual-review decision");

            packageProcessingDispatcher.dispatch(TriggerPackageProcessingCommand.of(
                    pkg.id(), tenantId, actorId, correlationId));
            processingResumed = true;
        }

        return processingResumed;
    }

    /** Task 0186: the entity's policy is read once per list, not once per finding. */
    private ReviewItemSummary toSummary(PackageId packageId, Document document, Finding finding,
                                        TenantRedactionPolicy policy) {
        ReviewReason reason = com.securedoc.platform.application.review.model.HeldReasons.of(finding, policy.reviewMode());
        FindingLocation.BoundingBox box = finding.location().boundingBox();
        ReviewBoundingBoxSummary boxSummary = box == null ? null : new ReviewBoundingBoxSummary(
                box.left(), box.top(), box.width(), box.height());
        return new ReviewItemSummary(
                finding.id(), packageId, document.id(), document.fileName().value(), finding.entityType(),
                finding.confidence().value(), finding.location().pageNumber(),
                finding.location().hasBoundingBox(), boxSummary, reason, null,
                finding.origin().paths().stream().map(Enum::name).toList(),
                checkKinds(finding), pageCheckReason(finding),
                finding.placement() == null ? null : finding.placement().reason(),
                finding.placement() == null ? null : finding.placement().labelWords(),
                finding.placement() == null ? null : finding.placement().reader().name(),
                finding.kind().equals(finding.entityType().name()) ? null : finding.kind(),
                finding.evidence() == null ? null : finding.evidence().encode(),
                finding.evidence() == null ? null : com.securedoc.platform.application.detection.kinds.EvidenceWords
                        .because(com.securedoc.platform.application.record.RedactionRecordService.kindName(finding),
                                finding.evidence()));
    }

    /** Task 0131: the reason of a vision page check (its detector version); null for every other item. */
    static String pageCheckReason(Finding finding) {
        if (finding.entityType() != com.securedoc.platform.domain.finding.EntityType.UNREAD_PAGE
                || finding.detectorSource() == null
                || !"vision-page-check".equals(finding.detectorSource().detectorName())) return null;
        return finding.detectorSource().version();
    }

    /** The kinds of a page a check of the finished file sent; the final check's start with FINAL (task 0099). */
    private static java.util.List<String> checkKinds(Finding finding) {
        java.util.List<String> second = com.securedoc.platform.application.secondcheck.SecondCheck.kindsOf(finding);
        if (second != null) return second;
        java.util.List<String> fin = com.securedoc.platform.application.secondcheck.FinalPatternCheck.kindsOf(finding);
        if (fin == null) return null;
        java.util.List<String> kinds = new java.util.ArrayList<>(fin.size() + 1);
        kinds.add("FINAL");
        kinds.addAll(fin);
        return kinds;
    }

    private boolean packageHasPendingFindings(PackageId packageId, TenantId tenantId) {
        return documentRepository.findByPackageIdAndTenantId(packageId, tenantId).stream()
                .flatMap(document -> findingRepository.findByDocumentIdAndTenantId(document.id(), tenantId).stream())
                .anyMatch(finding -> finding.status() == FindingStatus.DETECTED);
    }
}
