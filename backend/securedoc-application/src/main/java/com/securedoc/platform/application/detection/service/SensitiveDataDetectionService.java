package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.text.LookAlikes;
import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.application.detection.ownlabel.ContextLayer;
import com.securedoc.platform.application.detection.ownlabel.Outcome;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
import com.securedoc.platform.application.detection.result.DetectSensitiveDataResult;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.pipeline.PageBatch;
import com.securedoc.platform.application.pipeline.PageBatchCommand;
import com.securedoc.platform.application.pipeline.PageBatchFiles;
import com.securedoc.platform.application.port.in.DetectSensitiveDataUseCase;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.DomainEventPublisher;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.DiscoveredSensitiveContent;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectionOutput;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.Candidate;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.ValidationEvidence;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextExtractionOutput;
import com.securedoc.platform.application.processing.service.FailureReasonSanitizer;
import com.securedoc.platform.application.resilience.TechnicalFailureClassifier;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.event.DocumentDetectionCompletedEvent;
import com.securedoc.platform.domain.event.DocumentDetectionFailedEvent;
import com.securedoc.platform.domain.event.FindingDetectedEvent;
import com.securedoc.platform.application.port.out.PageRouteRepository;
import com.securedoc.platform.application.vision.VisionPageReader;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.vision.PageRoute;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.policy.PolicyDecision;
import com.securedoc.platform.domain.vo.Confidence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * AI-first sensitive-content discovery and policy evaluation.
 *
 * <p>Every text-bearing document is independently analyzed by the semantic/AI port.
 * Deterministic recognizers run as well (one after the other) as supporting evidence and validation. The
 * two result sets are merged before confidence policy is applied; deterministic discovery
 * never gates whether AI gets a chance to find content.
 */
public final class SensitiveDataDetectionService implements DetectSensitiveDataUseCase {

    private static final Logger log = LoggerFactory.getLogger(SensitiveDataDetectionService.class);
    private static final ActorId SYSTEM_ACTOR = ActorId.of(UUID.fromString("00000000-0000-0000-0000-000000000000"));
    private static final double AGREEMENT_CONFIDENCE_BOOST = 0.05;
    /** Task 0103: below the default threshold (0.80): what only one reader found, or found without its words, waits for a person. */
    static final double AI_ALONE_CONFIDENCE = 0.75;
    /**
     * Task 0064: an audit detail is cut at 2000 characters (and the compliance appendix at 900), so routed pages are named only while there is room for a
     * whole one; every page's route is in document_page_routes.
     */
    private static final int MAX_DETAIL_FOR_ROUTED = 840;

    private final DocumentRepository documentRepository;
    private final PackageRepository packageRepository;
    private final ArtifactRepository artifactRepository;
    private final StoragePort storagePort;
    private final SensitiveContentAnalysisPort semanticAnalysisPort;
    private final SensitiveDataDetectionPort deterministicDetectionPort;
    private final SensitiveDataValidationPort deterministicValidationPort;
    private final TenantRedactionPolicyRepository tenantRedactionPolicyRepository;
    private final FindingEvidenceConfidencePolicy evidenceConfidencePolicy = new FindingEvidenceConfidencePolicy();
    private final SensitiveCandidatePlausibilityPolicy candidatePlausibilityPolicy = new SensitiveCandidatePlausibilityPolicy();
    private final OcrSensitiveFieldSafetyPolicy ocrSensitiveFieldSafetyPolicy = new OcrSensitiveFieldSafetyPolicy();
    private final TextExtractionPort textExtractionPort;
    private final FindingRepository findingRepository;
    private final DomainEventPublisher eventPublisher;
    private final AuditService auditService;
    /** Task 0049: null where page batches are not wired (they are refused there). */
    private final PageBatchFiles batchFiles;
    /** Task 0064: null where vision is not wired (then no page is routed). */
    private final Vision vision;

    /** Task 0064: the pages' routes and the reader of routed pages. */
    public record Vision(PageRouteRepository routes, VisionPageReader reader) {
        public Vision {
            Objects.requireNonNull(routes);
            Objects.requireNonNull(reader);
        }
    }

    public SensitiveDataDetectionService(DocumentRepository documentRepository,
                                         PackageRepository packageRepository,
                                         ArtifactRepository artifactRepository,
                                         StoragePort storagePort,
                                         SensitiveContentAnalysisPort semanticAnalysisPort,
                                         SensitiveDataDetectionPort deterministicDetectionPort,
                                         SensitiveDataValidationPort deterministicValidationPort,
                                         TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
                                         TextExtractionPort textExtractionPort,
                                         FindingRepository findingRepository,
                                         DomainEventPublisher eventPublisher,
                                         AuditService auditService) {
        this(documentRepository, packageRepository, artifactRepository, storagePort, semanticAnalysisPort,
                deterministicDetectionPort, deterministicValidationPort, tenantRedactionPolicyRepository,
                textExtractionPort, findingRepository, eventPublisher, auditService, null);
    }

    /** Task 0049: with the checksums of the page batch results. */
    public SensitiveDataDetectionService(DocumentRepository documentRepository,
                                         PackageRepository packageRepository,
                                         ArtifactRepository artifactRepository,
                                         StoragePort storagePort,
                                         SensitiveContentAnalysisPort semanticAnalysisPort,
                                         SensitiveDataDetectionPort deterministicDetectionPort,
                                         SensitiveDataValidationPort deterministicValidationPort,
                                         TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
                                         TextExtractionPort textExtractionPort,
                                         FindingRepository findingRepository,
                                         DomainEventPublisher eventPublisher,
                                         AuditService auditService,
                                         com.securedoc.platform.application.port.out.ChecksumPort checksumPort) {
        this(documentRepository, packageRepository, artifactRepository, storagePort, semanticAnalysisPort,
                deterministicDetectionPort, deterministicValidationPort, tenantRedactionPolicyRepository,
                textExtractionPort, findingRepository, eventPublisher, auditService, checksumPort, null);
    }

    /** Task 0064: with page routing and the vision model. */
    public SensitiveDataDetectionService(DocumentRepository documentRepository,
                                         PackageRepository packageRepository,
                                         ArtifactRepository artifactRepository,
                                         StoragePort storagePort,
                                         SensitiveContentAnalysisPort semanticAnalysisPort,
                                         SensitiveDataDetectionPort deterministicDetectionPort,
                                         SensitiveDataValidationPort deterministicValidationPort,
                                         TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
                                         TextExtractionPort textExtractionPort,
                                         FindingRepository findingRepository,
                                         DomainEventPublisher eventPublisher,
                                         AuditService auditService,
                                         com.securedoc.platform.application.port.out.ChecksumPort checksumPort,
                                         Vision vision) {
        this.vision = vision;
        this.documentRepository = Objects.requireNonNull(documentRepository);
        this.packageRepository = Objects.requireNonNull(packageRepository);
        this.artifactRepository = Objects.requireNonNull(artifactRepository);
        this.storagePort = Objects.requireNonNull(storagePort);
        this.semanticAnalysisPort = Objects.requireNonNull(semanticAnalysisPort);
        this.deterministicDetectionPort = Objects.requireNonNull(deterministicDetectionPort);
        this.deterministicValidationPort = Objects.requireNonNull(deterministicValidationPort);
        this.tenantRedactionPolicyRepository = Objects.requireNonNull(tenantRedactionPolicyRepository);
        this.textExtractionPort = Objects.requireNonNull(textExtractionPort);
        this.findingRepository = Objects.requireNonNull(findingRepository);
        this.eventPublisher = Objects.requireNonNull(eventPublisher);
        this.auditService = Objects.requireNonNull(auditService);
        this.batchFiles = checksumPort == null ? null
                : new PageBatchFiles(artifactRepository, storagePort, checksumPort);
    }

    /** Task 0140: when the AI's "nothing found" on a page is not believed. */
    private EmptyAnswerCheck emptyAnswerCheck = EmptyAnswerCheck.defaults();

    public SensitiveDataDetectionService withEmptyAnswerCheck(EmptyAnswerCheck check) {
        this.emptyAnswerCheck = Objects.requireNonNull(check);
        return this;
    }

    /**
     * Task 0313 (a): an SSN-shaped value whose only label beside it is a business's own reference is no finding
     * ({@link BusinessLabelHolds}; {@code securedoc.detection.other-label-beats-shape.enabled}, default off).
     */
    private boolean otherLabelBeatsShape;

    /**
     * Task 0313 (b): a date with a role label beside it is never a date of birth or a licence number
     * ({@code securedoc.detection.date-role.enabled}, default off; the AI's answers here, the final check's vision in
     * {@link VisionFindings}).
     */
    private boolean dateRole;

    public SensitiveDataDetectionService withDateRole(boolean on) {
        this.dateRole = on;
        VisionFindings.dateRole(on);
        return this;
    }

    /** Check 1, work10c cause 2 ({@code securedoc.detection.final-cover-spends.enabled}, default off): see OwnLabelRule#coverBeside. */
    public SensitiveDataDetectionService withFinalCoverSpends(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.finalCoverSpends(on);
        return this;
    }

    /** Check 1 ({@code securedoc.detection.above-caption-only.enabled}, default on since round 24): see OwnLabelRule#aboveCaptionOnly. */
    public SensitiveDataDetectionService withAboveCaptionOnly(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.aboveCaptionOnly(on);
        return this;
    }

    /** {@code securedoc.detection.column-header-words.enabled} (default on): see OwnLabelRule#columnHeaderWords. */
    public SensitiveDataDetectionService withColumnHeaderWords(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.columnHeaderWords(on);
        return this;
    }

    /** {@code securedoc.detection.score-by-its-bureau.enabled} (default on since M1 batch 5): see OwnLabelRule#scoreByItsBureau. */
    public SensitiveDataDetectionService withScoreByItsBureau(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.scoreByItsBureau(on);
        return this;
    }

    /** {@code securedoc.detection.score-column-rows.enabled} (default on): see OwnLabelRule#scoreColumnRows. */
    public SensitiveDataDetectionService withScoreColumnRows(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.scoreColumnRows(on);
        return this;
    }

    /** {@code securedoc.detection.letter-pair-misreads.enabled} (default on since M1 batch 5): see OwnLabelRule#letterPairMisreads. */
    public SensitiveDataDetectionService withLetterPairMisreads(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.letterPairMisreads(on);
        return this;
    }

    /** {@code securedoc.detection.box-on-letters-to-person.enabled} (default on since M1 batch 5): see VisionFindings#boxOnLettersOnly. */
    public SensitiveDataDetectionService withBoxOnLettersToPerson(boolean on) {
        VisionFindings.boxOnLettersToPerson(on);
        return this;
    }

    /** {@code securedoc.detection.context-row-placement.enabled} (default on since M1 batch 6): see ContextRowPlace. */
    public SensitiveDataDetectionService withContextRowPlacement(boolean on) {
        ContextRowPlace.on(on);
        return this;
    }

    /** {@code securedoc.detection.label-inside-caption.enabled} (default on): see OwnLabelRule#labelInsideCaption. */
    public SensitiveDataDetectionService withLabelInsideCaption(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.labelInsideCaption(on);
        return this;
    }

    /** {@code securedoc.detection.slashed-label-after-value.enabled} (default on): see OwnLabelRule#slashedLabelAfterValue. */
    public SensitiveDataDetectionService withSlashedLabelAfterValue(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.slashedLabelAfterValue(on);
        return this;
    }

    /** W10 ({@code securedoc.detection.washington-licence.enabled}, default off): see OwnLabelRule#shapeOf. */
    public SensitiveDataDetectionService withWashingtonLicence(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.washingtonLicence(on);
        return this;
    }

    /** W10 ({@code securedoc.detection.two-digit-birth-year.enabled}, default off): {@link ValueShapes#birthCentury}. */
    public SensitiveDataDetectionService withTwoDigitBirthYear(boolean on) {
        ValueShapes.twoDigitBirthYear(on);
        return this;
    }

    /** {@code securedoc.detection.held-cover-whole-value.enabled}, default off: see {@code VisionFindings#fromItem}. */
    public SensitiveDataDetectionService withHeldCoverWholeValue(boolean on) {
        VisionFindings.heldCoverWholeValue(on);
        return this;
    }

    /** {@code securedoc.detection.held-box-onto-row-value.enabled} (default on): see VisionFindings#heldBoxOntoRowValue. */
    public SensitiveDataDetectionService withHeldBoxOntoRowValue(boolean on) {
        VisionFindings.heldBoxOntoRowValue(on);
        return this;
    }

    /** {@code securedoc.detection.look-alike-digits-to-person.enabled} (default on): see VisionFindings#lookAlikeDigitsToPerson. */
    public SensitiveDataDetectionService withLookAlikeDigitsToPerson(boolean on) {
        VisionFindings.lookAlikeDigitsToPerson(on);
        return this;
    }

    /** {@code securedoc.detection.value-across-marks.enabled}, default off: see {@code OcrSensitiveFieldSafetyPolicy#valueLength}. */
    public SensitiveDataDetectionService withValueAcrossMarks(boolean on) {
        OcrSensitiveFieldSafetyPolicy.valueAcrossMarks(on);
        return this;
    }

    /** {@code securedoc.detection.id-date-forms.enabled}, default off: see {@code OwnLabelRule#idDateForms}. */
    public SensitiveDataDetectionService withIdDateForms(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.idDateForms(on);
        return this;
    }

    /** {@code securedoc.detection.glued-label-value.enabled}, default off: see {@code PageWords#gluedLabelValue}. */
    public SensitiveDataDetectionService withGluedLabelValue(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.PageWords.gluedLabelValue(on);
        return this;
    }

    /** {@code securedoc.detection.title-number.enabled}, default off: see {@code OwnLabelRule#titleNumber}. */
    public SensitiveDataDetectionService withTitleNumber(boolean on) {
        OwnLabelRule.titleNumber(on);
        return this;
    }

    /** {@code securedoc.detection.licence-word-on-licence.enabled}, default off: see {@code OwnLabelRule#licenceWordOnLicence}. */
    public SensitiveDataDetectionService withLicenceWordOnLicence(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.licenceWordOnLicence(on);
        return this;
    }

    /** {@code securedoc.detection.field-number-vouches.enabled}, default on since M1 batch 5: see {@code OwnLabelRule#fieldNumberVouches}. */
    public SensitiveDataDetectionService withFieldNumberVouches(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.fieldNumberVouches(on);
        return this;
    }

    /** {@code securedoc.detection.last-four-forms.enabled}, default off: see {@code OwnLabelRule#lastFourForms}. */
    public SensitiveDataDetectionService withLastFourForms(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.lastFourForms(on);
        return this;
    }

    /** Check 1 ({@code securedoc.detection.date-stray-mark.enabled}, default on since round 24): see {@link SensitiveCandidatePlausibilityPolicy}. */
    public SensitiveDataDetectionService withDateStrayMark(boolean on) {
        SensitiveCandidatePlausibilityPolicy.strayMarkAfterMonth(on);
        return this;
    }

    /** W10 ({@code securedoc.detection.masked-card-own-text.enabled}, default off): {@link VisionFindings#maskedCardOwnText}. */
    public SensitiveDataDetectionService withMaskedCardOwnText(boolean on) {
        VisionFindings.maskedCardOwnText(on);
        return this;
    }

    /** W10 ({@code securedoc.detection.card-digits-agree.enabled}, default off): {@link VisionFindings#cardDigitsAgree}. */
    public SensitiveDataDetectionService withCardDigitsAgree(boolean on) {
        VisionFindings.cardDigitsAgree(on);
        return this;
    }

    /** {@code securedoc.detection.month-name-dash-date.enabled}, default off: see {@code OwnLabelRule#monthNameDashDate}. */
    public SensitiveDataDetectionService withMonthNameDashDate(boolean on) {
        OwnLabelRule.monthNameDashDate(on);
        return this;
    }

    /** {@code securedoc.detection.score-model-number.enabled}, default off: see {@code OwnLabelRule#scoreModelNumber}. */
    public SensitiveDataDetectionService withScoreModelNumber(boolean on) {
        OwnLabelRule.scoreModelNumber(on);
        return this;
    }

    /** {@code securedoc.detection.caption-value-not-read.enabled}, default on: see OcrSensitiveFieldSafetyPolicy. */
    public SensitiveDataDetectionService withCaptionValueNotRead(boolean on) {
        OcrSensitiveFieldSafetyPolicy.captionValueNotRead(on);
        return this;
    }

    /** {@code securedoc.detection.id-two-readers.enabled}, default on: see {@link IdTwoReaders}. */
    public SensitiveDataDetectionService withIdTwoReaders(boolean on) {
        IdTwoReaders.on(on);
        return this;
    }

    /** {@code securedoc.detection.final-check-other-date.enabled}, default on: {@link VisionFindings#dateUnderAnotherDatesLabel}. */
    public SensitiveDataDetectionService withFinalCheckOtherDate(boolean on) {
        VisionFindings.finalCheckOtherDate(on);
        return this;
    }

    /** W10 ({@code securedoc.detection.card-context-proposals.enabled}, default off): see OwnLabelRule#cardContextProposal. */
    public SensitiveDataDetectionService withCardContextProposals(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.cardContextProposals(on);
        return this;
    }

    /** W10 ({@code securedoc.detection.vision-card-box-trim.enabled}, default off): see VisionFindings#cardOnItsWords. */
    public SensitiveDataDetectionService withVisionCardBoxTrim(boolean on) {
        VisionFindings.cardBoxTrim(on);
        return this;
    }

    /**
     * Task 0344 ({@code securedoc.detection.checksum-run.enabled}, default off): a card or routing number vision proposes
     * where the page's words show no valid shape is kept when the model's own characters pass the checksum and share a
     * run with the page's words; covered with an own label, a person's without ({@link VisionFindings#byChecksum}).
     */

    public SensitiveDataDetectionService withChecksumRun(boolean on) {
        VisionFindings.checksumRun(on);
        return this;
    }

    /** Task 0313 (b): the kinds a dated value is never. */
    static boolean datedKind(EntityType type) {
        return type == EntityType.DATE_OF_BIRTH || type == EntityType.DRIVERS_LICENSE_NUMBER;
    }

    /**
     * Task 0313 (a): the keyed fingerprints of an SSN's or ITIN's digits (platform-core's Fingerprinter); null without
     * keys (a local development start): then the business-reference holds are decided within the document.
     */
    private CaseBusinessNumbers.Fingerprints valueFingerprints;

    public SensitiveDataDetectionService withValueFingerprints(CaseBusinessNumbers.Fingerprints fingerprints) {
        this.valueFingerprints = fingerprints;
        return this;
    }

    /** Task 0318 fix: with the evidence record on and keys set, every text finding's value fingerprint for {@code rep}. */
    private CaseBusinessNumbers.Fingerprints repeatFingerprints;

    public SensitiveDataDetectionService withRepeatFingerprints(CaseBusinessNumbers.Fingerprints fingerprints) {
        this.repeatFingerprints = fingerprints;
        return this;
    }

    /** Task 0318 fix: the keyed fingerprint the case gate compares for {@code rep}; 0313's own one is kept when set. */
    private void repeatFingerprint(Finding finding, Document document, PageText page, int start, int end) {
        if (!evidenceRecord || repeatFingerprints == null || page == null || finding.valueFingerprint() != null) return;
        finding.applyValueFingerprint(CaseRepeats.fingerprint(repeatFingerprints, document.tenantId(), page.text(),
                start, end));
    }

    private boolean idPagesToPerson;

    /**
     * Owner 14 Dec 08:51 (design chat 09:10): every page showing an identity document's signs ({@link IdPages}) gets a
     * page check for a person, reason {@link IdPages#REASON}. Wired from
     * {@code securedoc.detection.id-pages-to-person.enabled} (default on); off here, so a service built in a test acts
     * as before.
     */
    public SensitiveDataDetectionService withIdPagesToPerson(boolean on) {
        this.idPagesToPerson = on;
        return this;
    }

    /**
     * A page whose reading shows text set at a slant ({@link SlantedPages}) gets a page check for a person, reason
     * {@link SlantedPages#REASON}; the reading looks for slanted text only while this is on. Wired from
     * {@code securedoc.detection.slanted-text-to-person.enabled} (default on).
     */
    public SensitiveDataDetectionService withSlantedTextToPerson(boolean on) {
        SlantedPages.on(on);
        return this;
    }

    /**
     * A page read with doubtful confidence ({@link DoubtfulReadings}) gets a page check for a person, reason
     * {@link DoubtfulReadings#REASON}. Wired from {@code securedoc.detection.doubtful-reading-to-person.enabled}
     * (default on since M1 batch 5).
     */
    public SensitiveDataDetectionService withDoubtfulReadingToPerson(boolean on) {
        DoubtfulReadings.on(on);
        return this;
    }

    /**
     * A scanned page with ink on it and no words read ({@link InkWithoutWords}) gets a page check for a person, reason
     * {@link InkWithoutWords#REASON}. Wired from {@code securedoc.detection.ink-without-words-to-person.enabled}
     * (default on since M1 batch 6).
     */
    public SensitiveDataDetectionService withInkWithoutWordsToPerson(boolean on) {
        InkWithoutWords.on(on);
        return this;
    }

    /**
     * A sideways line holding a long number no finder recognised ({@link TurnedDigitLines}) goes to a person, boxed
     * whole. Wired from {@code securedoc.detection.turned-digits-to-person.enabled} (default on).
     */
    public SensitiveDataDetectionService withTurnedDigitsToPerson(boolean on) {
        TurnedDigitLines.on(on);
        return this;
    }

    public SensitiveDataDetectionService withOtherLabelBeatsShape(boolean on) {
        this.otherLabelBeatsShape = on;
        return this;
    }

    /**
     * Task 0317: the kinds list and the entities' data-only kind settings, set only with the kinds-list switch on; null
     * (off): no data-only kind is looked for, as before 0317.
     */
    private com.securedoc.platform.domain.kinds.KindsList listKinds;
    private com.securedoc.platform.application.port.out.ListKindSettings listKindSettings;

    /** Task 0318: with the evidence-record switch on, every finding of the text path carries its evidence record. */
    private boolean evidenceRecord;

    /** Task 0318: the list the evidence record reads shapes and proofs from: the list in use, else the shipped one. */
    private com.securedoc.platform.domain.kinds.KindsList evidenceKinds() {
        return listKinds != null ? listKinds : com.securedoc.platform.domain.kinds.KindsList.builtIn();
    }

    public SensitiveDataDetectionService withEvidenceRecord(boolean on) {
        this.evidenceRecord = on;
        return this;
    }

    /** Task 0317: the detector name of a data-only kind's finding; its version is the list's. */
    static final String LIST_KIND_DETECTOR = "kinds-list-pattern";
    /**
     * Task 0317: a data-only kind's value with its shape, its own label and its proofs passed (or none to prove). The
     * labelled rule values' band (0.85-0.95, task 0131); 0319's score replaces it.
     */
    static final double LIST_KIND_CONFIDENCE = 0.90;

    public SensitiveDataDetectionService withListKinds(com.securedoc.platform.domain.kinds.KindsList list,
                                                       com.securedoc.platform.application.port.out.ListKindSettings settings) {
        return withListKinds(list, settings,
                com.securedoc.platform.application.detection.ownlabel.LanguagePacks.builtIn()::list);
    }

    /** Task 0317: as above, with the language-pack lists (labels, page words) by key from {@code labels}. */
    public SensitiveDataDetectionService withListKinds(com.securedoc.platform.domain.kinds.KindsList list,
                                                       com.securedoc.platform.application.port.out.ListKindSettings settings,
                                                       java.util.function.Function<String, List<List<String>>> labels) {
        this.listKinds = Objects.requireNonNull(list);
        this.listKindSettings = Objects.requireNonNull(settings);
        this.listKindLabels = Objects.requireNonNull(labels);
        return this;
    }

    private java.util.function.Function<String, List<List<String>>> listKindLabels;

    /** Task 0317: {@link #withListKinds} when {@code on} and the settings are there; otherwise unchanged (off). */
    public SensitiveDataDetectionService withListKindsWhen(boolean on, com.securedoc.platform.domain.kinds.KindsList list,
                                                           com.securedoc.platform.application.port.out.ListKindSettings settings) {
        return on && settings != null ? withListKinds(list, settings) : this;
    }

    /** Task 0317: as above, with a kind's label phrases from {@code labels}. */
    public SensitiveDataDetectionService withListKindsWhen(boolean on, com.securedoc.platform.domain.kinds.KindsList list,
                                                           com.securedoc.platform.application.port.out.ListKindSettings settings,
                                                           java.util.function.Function<String, List<List<String>>> labels) {
        return on && settings != null ? withListKinds(list, settings, labels) : this;
    }

    /**
     * Task 0295 (R3): the context layer's confirm step ({@code securedoc.detection.context-layer.enabled}, default off):
     * a held value whose context (its sentence, or its column's header) names its kind and whose own check passes is
     * covered. Off: as before 0295.
     */
    private boolean contextLayer;

    /** Whether the text AI may let go a held SSN-shaped value it proves to be a business number: {@link #namedKindOutcome}. */
    private boolean ssnNamedKindQuote;

    public SensitiveDataDetectionService withSsnNamedKindQuote(boolean on) {
        this.ssnNamedKindQuote = on;
        return this;
    }

    public SensitiveDataDetectionService withContextLayer(boolean on) {
        this.contextLayer = on;
        return this;
    }

    /**
     * Task 0295 (Source A; owner 9 Dec 08:50): the table cells of a page with a held value, from a layout model
     * ({@code securedoc.detection.context-layer.regions=docling}; default {@code reader-lines}: null, the page's lines
     * only). Used only with the context layer on.
     */
    private com.securedoc.platform.application.port.out.PageRegionsPort pageRegions;

    public SensitiveDataDetectionService withPageRegions(com.securedoc.platform.application.port.out.PageRegionsPort regions) {
        this.pageRegions = regions;
        return this;
    }

    /** Task 0130 (owner decision 6): null where it is not wired (then no value is a case's own). */
    private CaseOwnValues ownCaseValues;

    public SensitiveDataDetectionService withOwnCaseValues(CaseOwnValues values) {
        this.ownCaseValues = Objects.requireNonNull(values);
        return this;
    }

    /** Task 0298: every other copy of a found value is a finding too (switch securedoc.detection.same-value.enabled). */
    private boolean sameValueCopies;

    public SensitiveDataDetectionService withSameValueCopies(boolean enabled) {
        this.sameValueCopies = enabled;
        return this;
    }

    /** Task 0380: a near copy of a proven card on its page is a finding too (securedoc.detection.near-card-copy.enabled). */
    private boolean nearCardCopies;

    public SensitiveDataDetectionService withNearCardCopies(boolean enabled) {
        this.nearCardCopies = enabled;
        return this;
    }

    /**
     * Task 0378 ({@code securedoc.detection.partial-date-of-birth.enabled}, default off): a partial date under its own
     * date-of-birth label is covered ({@code OwnLabelRule.partialDateUnderItsLabel}).
     */
    public SensitiveDataDetectionService withPartialDateOfBirth(boolean on) {
        com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.partialDateOfBirth(on);
        return this;
    }

    /** Nothing to prepare: the document summary for the names search went with person name (R25-A3). */
    @Override
    public void prepareBatch(DetectSensitiveDataCommand command) {
    }

    @Override
    public DetectSensitiveDataResult execute(DetectSensitiveDataCommand command) {
        Objects.requireNonNull(command, "Command must not be null");
        CorrelationId correlationId = command.correlationId();

        try {
            // Check 1 phase 1: the find step (the phase-1 label switches act only inside it; C's must 15 Dec 08:20).
            return com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.inFindStep(() -> doDetection(command, correlationId, Map.of()));
        } catch (ValidationException | NotFoundException e) {
            throw e;
        } catch (Exception e) {
            handleFailure(command, correlationId, e);
            throw e;
        }
    }

    /**
     * Task 0049: the same search as {@link #execute}, for one batch's pages. Nothing is decided here: the document's
     * state, findings, events and audit are written once, when the batches are gathered.
     */
    @Override
    public void detectBatch(PageBatchCommand command) {
        Objects.requireNonNull(command, "Command must not be null");
        DetectSensitiveDataCommand whole = DetectSensitiveDataCommand.of(command.documentId(), command.packageId(),
                command.tenantId(), command.correlationId());
        try {
            Document document = loadDetecting(whole);
            TenantRedactionPolicy policy = policyOf(command.tenantId());
            Map<Integer, PageText> pages = extractPagePositions(document, command.tenantId(), command.batch().pages());
            PageFindings found = com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.inFindStep(() -> findOnPages(whole, document, policy, pages));
            batchFiles().save(com.securedoc.platform.domain.artifact.ArtifactType.FINDINGS_BATCH, command, out ->
                    PageBatchFindings.write(out, new PageBatchFindings.Result(policyStamp(policy),
                            found.unlocatedSemantic(),
                            found.findings().stream().map(PageBatchFindings.Candidate::of).toList(),
                            found.models(), found.releases())));
        } catch (ValidationException | NotFoundException e) {
            throw e;
        } catch (RuntimeException e) {
            handleFailure(whole, command.correlationId(), e);
            throw e;
        }
    }

    @Override
    public DetectSensitiveDataResult completeFromBatches(DetectSensitiveDataCommand command, List<PageBatch> batches) {
        return completeFromBatches(command, batches, List.of());
    }

    @Override
    public List<Integer> pagesForVision(DetectSensitiveDataCommand command) {
        // Switched off: nothing to wait for; the completion sends the routed pages to a person.
        if (vision == null || !policyOf(command.tenantId()).vision().enabled()) return List.of();
        return vision.routes().findByDocument(command.tenantId(), command.documentId()).stream()
                .filter(PageRoute::vision).map(PageRoute::page).toList();
    }

    @Override
    public VisionPageResult readVisionPage(DetectSensitiveDataCommand command, int page) {
        Document document = loadDetecting(command);
        TenantRedactionPolicy policy = policyOf(command.tenantId());
        return vision().reader().read(document, policy.vision(), VisionKinds.asked(policy.enabledEntityTypes()), page);
    }

    @Override
    public void saveVisionPage(PageBatchCommand command, VisionPageResult result) {
        vision();
        if (command.batch().from() != result.page() || command.batch().to() != result.page()) {
            throw new IllegalArgumentException("A vision job has one page");
        }
        batchFiles().save(ArtifactType.VISION_PAGE, command, out -> VisionFindings.write(out, result));
    }

    private Vision vision() {
        if (vision == null) throw new UnsupportedOperationException("Vision is not supported");
        return vision;
    }

    @Override
    public DetectSensitiveDataResult completeFromBatches(DetectSensitiveDataCommand command, List<PageBatch> batches,
                                                         List<PageBatch> visionPages) {
        Objects.requireNonNull(command, "Command must not be null");
        CorrelationId correlationId = command.correlationId();
        try {
            long startedNanos = System.nanoTime();
            Document document = loadDetecting(command);
            TenantRedactionPolicy policy = policyOf(command.tenantId());
            requireEveryPage(batches, document.pageCount());
            List<PageBatchFindings.Result> results = batchFiles().load(
                    com.securedoc.platform.domain.artifact.ArtifactType.FINDINGS_BATCH, command.documentId(),
                    command.tenantId(), batches, PageBatchFindings::read);
            Map<Integer, VisionPageResult> pagesRead = new HashMap<>();
            if (!visionPages.isEmpty()) {
                for (VisionPageResult page : batchFiles().load(ArtifactType.VISION_PAGE, command.documentId(),
                        command.tenantId(), visionPages, VisionFindings::read)) {
                    pagesRead.put(page.page(), page);
                }
            }
            DetectSensitiveDataResult result;
            String stamp = policyStamp(policy);
            if (results.stream().anyMatch(r -> !r.policyStamp().equals(stamp))) {
                // The entity's policy changed between the batches: one policy must decide for the whole document.
                log.info("DETECTION_BATCHES_SEARCHED_AGAIN document={} reasonCode=POLICY_CHANGED",
                        command.documentId());
                result = com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.inFindStep(() -> doDetection(command, correlationId, pagesRead));
            } else {
                int unlocated = results.stream().mapToInt(PageBatchFindings.Result::unlocatedSemantic).max().orElse(0);
                List<AiModel> textModels = results.stream().flatMap(r -> r.models().stream()).distinct().toList();
                // Check 1 phase 1: the vision items are decided in the find step too.
                AllFindings all = com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.inFindStep(() -> withVision(document, policy,
                        PageBatchFindings.merge(batches, results), pagesRead, textModels, null, ownValuesOf(command, document)));
                result = com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.inFindStep(() -> complete(command, document, policy, all, unlocated, startedNanos, correlationId));
                keepReleases(command, document, results.stream().flatMap(r -> r.releases().stream()).toList());
            }
            if (!visionPages.isEmpty()) {
                batchFiles().discard(ArtifactType.VISION_PAGE, command.documentId(), command.tenantId());
            }
            batchFiles().discard(com.securedoc.platform.domain.artifact.ArtifactType.FINDINGS_BATCH,
                    command.documentId(), command.tenantId());
            return result;
        } catch (ValidationException | NotFoundException e) {
            throw e;
        } catch (RuntimeException e) {
            handleFailure(command, correlationId, e);
            throw e;
        }
    }

    private static void requireEveryPage(List<PageBatch> batches, int pageCount) {
        for (int page = 1; page <= pageCount; page++) {
            int wanted = page;
            if (batches.stream().noneMatch(batch -> batch.covers(wanted))) {
                throw new IllegalStateException("The page batches do not cover every page");
            }
        }
    }

    private PageBatchFiles batchFiles() {
        if (batchFiles == null) throw new UnsupportedOperationException("Page batches are not supported");
        return batchFiles;
    }

    /** What a batch searched for: a policy change between batches is noticed. Names of kinds only. */
    private static String policyStamp(TenantRedactionPolicy policy) {
        return policy.enabledEntityTypes().stream().map(Enum::name).sorted()
                .collect(java.util.stream.Collectors.joining(",")) + ";maskSsnLastFour=" + policy.maskSsnLastFour();
    }

    private TenantRedactionPolicy policyOf(com.securedoc.platform.domain.identity.TenantId tenantId) {
        return tenantRedactionPolicyRepository.findByTenantId(tenantId)
                .orElseGet(() -> TenantRedactionPolicy.defaults(tenantId));
    }

    private DetectSensitiveDataResult doDetection(DetectSensitiveDataCommand command, CorrelationId correlationId,
                                                  Map<Integer, VisionPageResult> pagesRead) {
        long startedNanos = System.nanoTime();
        Document document = loadDetecting(command);
        TenantRedactionPolicy tenantPolicy = policyOf(command.tenantId());

        // Trusted positional text is the common normalization layer for both semantic discovery
        // and deterministic recognition. Unit 17 will feed OCR text/coordinates into the same shape.
        Map<Integer, PageText> pagesByNumber = extractPagePositions(document, command.tenantId(), null);
        PageFindings found = findOnPages(command, document, tenantPolicy, pagesByNumber);
        AllFindings all = vision == null
                ? new AllFindings(found.findings(), List.of(), Map.of(), found.models())
                : withVision(document, tenantPolicy,
                        found.findings().stream().map(PageBatchFindings.Candidate::of).toList(), pagesRead,
                        found.models(), pagesByNumber, ownValuesOf(command, document));
        DetectSensitiveDataResult result = complete(command, document, tenantPolicy, all, found.unlocatedSemantic(),
                startedNanos, correlationId);
        keepReleases(command, document, found.releases());
        return result;
    }

    /**
     * Design chat 16:41: the document's releases are kept for the final check, replacing any kept before, so a release
     * of an earlier detection never outlives a new one. Kept only with ssn-named-kind-quote on; without page-batch
     * files (no staged processing) nothing is kept and the final check holds every such value as before (fail closed).
     */
    private void keepReleases(DetectSensitiveDataCommand command, Document document,
                              List<ReleasedValues.Release> releases) {
        if (!ssnNamedKindQuote || batchFiles == null) return;
        batchFiles.discard(ArtifactType.RELEASED_VALUES, command.documentId(), command.tenantId());
        if (releases.isEmpty()) return;
        batchFiles.save(ArtifactType.RELEASED_VALUES, new com.securedoc.platform.application.pipeline.PageBatchCommand(
                new com.securedoc.platform.application.pipeline.PageBatch(java.util.UUID.randomUUID(), 1,
                        Math.max(1, document.pageCount())), command.documentId(), command.packageId(),
                command.tenantId(), command.correlationId()), out -> ReleasedValues.write(out, releases));
        log.info("RELEASED_VALUES_KEPT document={} count={}", command.documentId(), releases.size());
    }

    /** Findings before the confidence policy, how many semantic findings have no place, and the AI models asked. */
    private record PageFindings(List<Finding> findings, int unlocatedSemantic, List<AiModel> models,
                                List<ReleasedValues.Release> releases) { }

    /**
     * Every path's findings, before the confidence policy.
     *
     * @param notRead the routed pages the vision model did not read, with why (a code or an internal code)
     */
    private record AllFindings(List<Finding> findings, List<PageRoute> routes, Map<Integer, String> notRead,
                               List<AiModel> models) { }

    /**
     * Task 0064: the text path's findings with the signature detector's and the vision model's. Every routed page is
     * read here if no job read it, or goes to a person: a page never passes unread.
     */
    private AllFindings withVision(Document document, TenantRedactionPolicy policy,
                                   List<PageBatchFindings.Candidate> text, Map<Integer, VisionPageResult> pagesRead,
                                   List<AiModel> textModels, Map<Integer, PageText> pageTexts, Set<String> ownValues) {
        List<PageRoute> routes = vision == null ? List.of() : routesOf(document, policy);
        List<PageBatchFindings.Candidate> others = new ArrayList<>();
        Map<Integer, String> notRead = new java.util.TreeMap<>();
        Set<AiModel> models = new java.util.LinkedHashSet<>(textModels);
        // Task 0131: the words of the vision pages, to check what each box holds and whether an SSN may be on the page.
        Map<Integer, PageText> words = pageTexts != null ? pageTexts : visionPageWords(document, routes);
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        for (PageRoute route : routes) {
            if (!route.vision()) continue;
            // A reading kept from before the entity's kinds changed holds no kind that is off now.
            Set<VisionPageResult.Kind> asked = VisionKinds.asked(policy.enabledEntityTypes());
            VisionPageResult result = pagesRead.get(route.page());
            result = result == null ? vision.reader().read(document, policy.vision(), asked, route.page())
                    : result.onlyOf(asked);
            if (result.read()) {
                models.add(result.model());
                // Task 0100: OCR could not read it at all; the model's reading alone does not pass it.
                if (route.reasons().contains(PageRoute.Reason.NOT_READABLE)) {
                    others.add(VisionFindings.untrusted(route.page(), List.of(result.model())));
                }
            } else {
                notRead.put(route.page(), result.code() == null ? result.reason() : result.code());
            }
            PageText page = words.get(route.page());
            // Task 0193 B1: an unlabelled text proposal the vision model read under its own label is covered.
            text = VisionFindings.agreedWithVision(text, result, page, policy, today);
            List<PageBatchFindings.Candidate> read = VisionFindings.notOwnNorWithoutBank(VisionFindings.of(result, policy,
                    page, route.reasons().contains(PageRoute.Reason.HANDWRITING), today), page, ownValues);
            others.addAll(read);
            if (DebugTrace.on()) traceVision(route, result, read);
        }
        List<Finding> findings = new ArrayList<>();
        for (PageBatchFindings.Candidate candidate : PageCheckNets.oneCheckPerPage(
                VisionFindings.merge(text, others, words))) {
            Finding finding = Finding.create(document.tenantId(), document.id(), candidate.type(), candidate.location(),
                    Confidence.of(candidate.confidence()), candidate.source(), candidate.origin());
            finding.applyPlacement(candidate.placement());
            finding.applyValueFingerprint(candidate.valueFingerprint());
            if (candidate.kindKey() != null) finding.applyKindKey(candidate.kindKey());
            finding.applyEvidence(candidate.evidence());
            findings.add(finding);
        }
        return new AllFindings(findings, routes, notRead, List.copyOf(models));
    }

    /**
     * Task 0131: the vision pages' text with word places, read as the find step read it. None when it can't be read: the
     * vision items then stay as the model gave them and a page check is not spared (fail closed).
     */
    private Map<Integer, PageText> visionPageWords(Document document, List<PageRoute> routes) {
        Set<Integer> pages = routes.stream().filter(PageRoute::vision).map(PageRoute::page)
                .collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
        if (pages.isEmpty()) return Map.of();
        try {
            return extractPagePositions(document, document.tenantId(), pages);
        } catch (RuntimeException e) {
            if (com.securedoc.platform.application.processing.service.ReadingOutage.outageKind(e)) throw e; /* 0270: waits */ log.warn("VISION_PAGE_WORDS_NOT_READ document={} pages={} reasonCode={}", document.id(), pages.size(),
                    e.getClass().getSimpleName());
            return Map.of();
        }
    }

    /** The routes stored when the text was read. A page without one (read before task 0064) is routed now. */
    private List<PageRoute> routesOf(Document document, TenantRedactionPolicy policy) {
        Map<Integer, PageRoute> byPage = new java.util.TreeMap<>();
        for (PageRoute route : vision.routes().findByDocument(document.tenantId(), document.id())) {
            byPage.put(route.page(), route);
        }
        Set<Integer> missing = new java.util.TreeSet<>();
        for (int page = 1; page <= document.pageCount(); page++) if (!byPage.containsKey(page)) missing.add(page);
        if (!missing.isEmpty()) {
            List<PageRoute> added = new ArrayList<>();
            try (InputStream stream = storagePort.retrieve(original(document, document.tenantId()).storageReference())) {
                for (PageRoute route : textExtractionPort.extractRouted(stream, "application/pdf", missing,
                        policy.vision().ocrThreshold()).routes()) {
                    if (missing.remove(route.page())) added.add(route);
                }
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Failed to read the original document", e);
            }
            // A page the checks say nothing about is a hard page (fail closed).
            for (int page : missing) {
                added.add(new PageRoute(page, PageRoute.Path.VISION, Set.of(PageRoute.Reason.CHECK_FAILED), null,
                        List.of()));
            }
            vision.routes().save(document.tenantId(), document.id(), added);
            added.forEach(route -> byPage.put(route.page(), route));
        }
        // Only this document's pages count.
        return byPage.values().stream().filter(route -> route.page() <= document.pageCount()).toList();
    }

    private Document loadDetecting(DetectSensitiveDataCommand command) {
        Document document = documentRepository
                .findByIdAndTenantId(command.documentId(), command.tenantId())
                .orElseThrow(() -> new NotFoundException("Document", command.documentId().toString()));

        if (!document.packageId().equals(command.packageId())) {
            throw new ValidationException(LvErrorCode.PRC_009, "Document does not belong to the specified package");
        }

        DocumentPackage parentPackage = packageRepository
                .findByIdAndTenantId(command.packageId(), command.tenantId())
                .orElseThrow(() -> new NotFoundException("DocumentPackage", command.packageId().toString()));
        if (parentPackage.status() != PackageStatus.PROCESSING) {
            throw new ValidationException(LvErrorCode.PRC_009, "Package is not in PROCESSING status");
        }
        if (document.status() != DocumentStatus.DETECTING) {
            throw new ValidationException(LvErrorCode.PRC_009, "Document is not in DETECTING status");
        }

        return document;
    }

    private PageFindings findOnPages(DetectSensitiveDataCommand command, Document document,
                                     TenantRedactionPolicy tenantPolicy, Map<Integer, PageText> pagesByNumber) {
        Set<EntityType> enabledTypes = tenantPolicy.enabledEntityTypes();
        List<PageInput> deterministicInputs = buildDeterministicInputs(pagesByNumber);
        List<SensitiveContentAnalysisPort.PageContent> semanticInputs = buildSemanticInputs(pagesByNumber);

        // AI-first: semantic analysis always runs independently for every text-bearing document.
        // Truly blank pages were already safely inspected by native extraction/OCR and do not need
        // a meaningless model call.
        boolean hasTextBearingPage = pagesByNumber.values().stream().anyMatch(page -> !page.text().isBlank());
        // Task 0103 (owner's rule 3, replaces 0043's "pattern kinds from the rules only"): the AI is a second reader for
        // every enabled and locked kind found in text; the locked items are always in the enabled set.
        Set<EntityType> semanticTypes = java.util.EnumSet.noneOf(EntityType.class);
        semanticTypes.addAll(enabledTypes);
        semanticTypes.retainAll(com.securedoc.platform.domain.business.RedactionCatalog.askedOfAi());
        SensitiveContentAnalysisPort.AnalysisPolicy analysisPolicy =
                new SensitiveContentAnalysisPort.AnalysisPolicy(semanticTypes, tenantPolicy.maskSsnLastFour());
        SensitiveContentAnalysisPort.AnalysisOutput semanticOutput = new SensitiveContentAnalysisPort.AnalysisOutput(List.of());
        String aiNotRead = null;
        if (hasTextBearingPage && !semanticTypes.isEmpty()) {
            try {
                semanticOutput = semanticAnalysisPort.analyze(new SensitiveContentAnalysisPort.AnalysisRequest(
                        command.tenantId(), semanticInputs, analysisPolicy));
            } catch (com.securedoc.platform.application.exception.TechnicalDependencyException failure) {
                // Task 0139 (owner): an AI answer of the wrong shape (after its retries), or no AI set up, sends the
                // pages to a person; the rule readers' findings stay. An outage still waits (it is thrown on).
                aiNotRead = aiPagesForAPerson(failure);
                if (aiNotRead == null) throw failure;
                log.warn("AI_PAGES_TO_PERSON document={} reasonCode={} pages={}", command.documentId(),
                        failure.failureCode(), semanticInputs.size());
            }
        }
        DetectionOutput deterministicOutput = hasTextBearingPage
                ? deterministicDetectionPort.detect(deterministicInputs)
                : new DetectionOutput(List.of());

        if (DebugTrace.on()) {
            traceProposals(semanticOutput.findings());
            traceEntities("rules.found", deterministicOutput.entities(), pagesByNumber);
        }
        SemanticResolution semanticResolution = resolveSemanticDiscoveries(semanticOutput.findings(), pagesByNumber, enabledTypes, tenantPolicy.maskSsnLastFour());
        // Task 0162 (E4): a labelled last four of an SSN is a finding only with "Treat labeled last-four SSNs as sensitive".
        List<DetectedEntity> deterministicEntities = deterministicOutput.entities().stream()
                .filter(e -> tenantPolicy.maskSsnLastFour()
                        || !SensitiveDataDetectionPort.SSN_LAST_FOUR_DETECTOR.equals(e.detectorName()))
                .toList();
        // The places where a rule's cover was kept over the AI's hold, to be counted and marked on their findings.
        List<DetectedEntity> keptCovers = new ArrayList<>();
        List<DetectedEntity> mergedEntities = mergeEvidence(semanticResolution.located(), deterministicEntities, enabledTypes,
                pagesByNumber, keptCovers);

        // OCR fail-safe: a strong structured field label must not silently disappear between OCR
        // and policy evaluation. Exact OCR credit-score values become normal located findings;
        // unresolved non-empty sensitive fields become review-only signals that block export.
        OcrSensitiveFieldSafetyPolicy.Evaluation ocrSafety = ocrSensitiveFieldSafetyPolicy.evaluate(
                pagesByNumber, mergedEntities, enabledTypes);
        mergedEntities = mergeEvidence(mergedEntities, ocrSafety.locatedEntities(), enabledTypes, pagesByNumber, keptCovers);
        mergedEntities = mergeEvidence(ninesAreItins(mergedEntities, pagesByNumber, enabledTypes), List.of(), enabledTypes,
                pagesByNumber, keptCovers);
        if (!keptCovers.isEmpty()) {
            // How often the AI was overruled, with no value: the places counted once, and their kinds.
            log.info("MERGE_KEPT_COVER document={} count={} kinds={}", command.documentId(),
                    keptCovers.stream().map(e -> List.of(e.entityType(), e.pageNumber(), e.startOffset(), e.endOffset()))
                            .distinct().count(),
                    keptCovers.stream().map(DetectedEntity::entityType).distinct().sorted().toList());
        }
        mergedEntities = new ArrayList<>(itinWinsOverSsn(mergedEntities));
        mergedEntities = notAnotherKindWhereCovered(mergedEntities, tenantPolicy, pagesByNumber);
        List<DetectedEntity> beforeOwnValues = mergedEntities;
        mergedEntities = notTheCasesOwnValues(mergedEntities, pagesByNumber, ownValuesOf(command, document));
        // Round 13: the context layer confirms first; what it lets go gives no copies.
        if (contextLayer) mergedEntities = contextConfirmed(mergedEntities, pagesByNumber,
                pages -> tableCells(document, command.tenantId(), pages));
        // W10 (owner 14 Dec 14:30): a held SSN-shaped value the text AI proves to be a business number is let go.
        // Design chat 16:41: what it lets go is kept as data (page, box, kind, detector) for the final check.
        List<ReleasedValues.Release> releases = List.of();
        if (ssnNamedKindQuote) {
            NamedKindOutcome outcome = namedKindOutcome(semanticAnalysisPort, mergedEntities, pagesByNumber,
                    command.tenantId(), String.valueOf(command.documentId()));
            mergedEntities = outcome.kept();
            releases = releasesOf(outcome.released(), pagesByNumber);
        }
        // Task 0298 with 0313: a value held as a business number gives no copies; the copies are then judged by their own
        // labels like any value, in the business-reference step below.
        if (sameValueCopies) {
            Set<DetectedEntity> noSource = otherLabelBeatsShape
                    ? BusinessLabelHolds.businessNumbers(mergedEntities, pagesByNumber,
                            java.time.LocalDate.now(java.time.ZoneOffset.UTC))
                    : Set.of();
            Map<Integer, String> texts = new java.util.HashMap<>();
            pagesByNumber.forEach((n, page) -> texts.put(n, page.text()));
            mergedEntities = new ArrayList<>(com.securedoc.platform.application.detection.samevalue.SameValueCopies.add(
                    mergedEntities, texts, kind -> enabledTypes.contains(parseEntityType(kind)),
                    value -> !noSource.contains(value)));
        }
        // Task 0380 (switch; ts1w-13): a card's copy read with one digit wrong (a sideways margin copy) is that card,
        // covered with it; only next to a card proven by its own label or a zone, on the same page.
        if (nearCardCopies && enabledTypes.contains(EntityType.CREDIT_CARD_NUMBER)) {
            Map<Integer, String> texts = new java.util.HashMap<>();
            pagesByNumber.forEach((n, page) -> texts.put(n, page.text()));
            mergedEntities = new ArrayList<>(
                    com.securedoc.platform.application.detection.samevalue.NearCardCopies.add(mergedEntities, texts));
        }
        // Task 0313 (a): with keys, the business-reference holds are marked and the case gate decides them over the whole
        // case (CaseBusinessNumbers); without keys (a local development start), they are let go here, within the document.
        Set<DetectedEntity> businessHolds = Set.of();
        if (otherLabelBeatsShape) {
            java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
            if (valueFingerprints != null) {
                businessHolds = BusinessLabelHolds.businessNumbers(mergedEntities, pagesByNumber, today);
                if (DebugTrace.on() && !businessHolds.isEmpty()) {
                    traceEntities("marked.businessNumber", List.copyOf(businessHolds), pagesByNumber);
                }
            } else {
                List<DetectedEntity> beforeBusiness = mergedEntities;
                mergedEntities = BusinessLabelHolds.withoutBusinessNumbers(mergedEntities, pagesByNumber, today);
                if (DebugTrace.on() && mergedEntities.size() != beforeBusiness.size()) {
                    List<DetectedEntity> business = new ArrayList<>(beforeBusiness);
                    business.removeAll(mergedEntities);
                    traceEntities("dropped.businessNumber", business, pagesByNumber);
                }
            }
        }
        if (DebugTrace.on()) {
            traceEntities("ocrSafety.found", ocrSafety.locatedEntities(), pagesByNumber);
            traceEntities("merged", mergedEntities, pagesByNumber);
            List<DetectedEntity> ownValues = new ArrayList<>(beforeOwnValues);
            ownValues.removeAll(mergedEntities);
            traceEntities("dropped.caseOwnValue", ownValues, pagesByNumber);
        }

        Set<String> aiNames = semanticOutput.findings().stream().map(DiscoveredSensitiveContent::analyzerName)
                .collect(java.util.stream.Collectors.toCollection(java.util.HashSet::new));
        // Task 0163 (D1): the AI-alone cap (task 0103) is gone; the own-label rule decides every value (byRule).
        List<AiModel> models = new ArrayList<>(semanticOutput.models());
        List<Finding> findings = createFindings(new DetectionOutput(mergedEntities), document, pagesByNumber,
                enabledTypes, aiNames, models, semanticResolution.matched(), businessHolds, semanticTypes,
                aiNotRead != null, keptCovers);
        findings.addAll(createUnlocatedSemanticFindings(semanticResolution.unlocated(), document, models, pagesByNumber));
        findings.addAll(listKindFindings(document, pagesByNumber));
        findings.addAll(createOcrSafetyReviewFindings(ocrSafety.reviewSignals(), document, pagesByNumber));
        if (DebugTrace.on()) {
            for (UnlocatedSemanticFinding u : semanticResolution.unlocated()) {
                DebugTrace.record(u.pageNumber(), "ai.notPlaced", DebugTrace.data("kind", u.entityType().name(),
                        "confidence", u.confidence(), "detector", u.detectorName(), "decision", "PERSON"));
            }
            if (aiNotRead != null) {
                DebugTrace.record(DebugTrace.DOCUMENT, "ai.notRead", DebugTrace.data("reason", aiNotRead));
            }
        }
        if (aiNotRead != null) {
            for (SensitiveContentAnalysisPort.PageContent page : semanticInputs) {
                if (!page.text().isBlank()) findings.add(pageForAPerson(document, page.pageNumber(), aiNotRead));
            }
        } else if (hasTextBearingPage && !semanticTypes.isEmpty()) {
            // Task 0140 (LV-009): "nothing found" on a long page or a page with words written to a model goes to a
            // person; the page may have told the model to find nothing.
            Set<Integer> answered = new java.util.HashSet<>();
            semanticOutput.findings().forEach(f -> answered.add(f.pageNumber()));
            int suspicious = 0;
            for (SensitiveContentAnalysisPort.PageContent page : semanticInputs) {
                if (page.text().isBlank() || answered.contains(page.pageNumber())) continue;
                String why = emptyAnswerCheck.reason(page.text());
                if (why == null) continue;
                findings.add(pageForAPerson(document, page.pageNumber(), why));
                suspicious++;
            }
            if (suspicious > 0) {
                log.warn("AI_EMPTY_ANSWER_TO_PERSON document={} pages={}", command.documentId(), suspicious);
            }
        }

        if (idPagesToPerson) findings.addAll(idPagesForAPerson(document, pagesByNumber, findings));
        if (SlantedPages.on()) findings.addAll(slantedPagesForAPerson(document, pagesByNumber, findings));
        findings.addAll(doubtfulReadingsForAPerson(document, pagesByNumber, findings));
        findings.addAll(inkWithoutWordsForAPerson(document, pagesByNumber, findings));
        findings.addAll(turnedDigitsForAPerson(document, pagesByNumber, findings, enabledTypes));

        log.info("FINDING_EVIDENCE_SUMMARY document={} semanticRaw={} semanticLocated={} semanticUnlocated={} semanticDroppedByRule={} deterministic={} ocrGuardLocated={} ocrGuardReview={} ocrGuardStrongLabels={} ocrGuardSpatialScoreCandidates={} ocrGuardBlankFields={} merged={} semanticByType={} deterministicByType={} semanticLocatedByPageType={} deterministicByPageType={}",
                command.documentId(), semanticOutput.findings().size(), semanticResolution.located().size(),
                semanticResolution.unlocated().size(), semanticResolution.droppedByRule(),
                deterministicOutput.entities().size(),
                ocrSafety.locatedEntities().size(), ocrSafety.reviewSignals().size(),
                ocrSafety.strongLabelCount(), ocrSafety.spatialScoreCandidateCount(), ocrSafety.blankFields(),
                mergedEntities.size(),
                buildDiscoveryCounts(semanticOutput.findings()), buildDetectedEntityCounts(deterministicOutput.entities()),
                buildDetectedEntityPageTypeCounts(semanticResolution.located(), enabledTypes),
                buildDetectedEntityPageTypeCounts(deterministicOutput.entities(), enabledTypes));
        return new PageFindings(findings, semanticResolution.unlocated().size(), models, releases);
    }

    /**
     * Task 0130 (owner decision 6): the kinds a case's own number can be taken for. Task 0163 (audit bug 4): ITIN too;
     * {@code itinWinsOverSsn} runs first, so an SSN folded into an ITIN must not escape this drop.
     */
    private static final Set<EntityType> ID_LIKE = java.util.EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER,
            EntityType.BANK_ROUTING_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER, EntityType.SSN,
            EntityType.ITIN, EntityType.NATIONAL_ID_NUMBER);

    /**
     * Task 0130 (owner decision 6): a value equal to one of the case's own field values (letters and digits, dashes and
     * spaces ignored, at least 4 characters) is never a finding of an ID-like kind, on the rules and the AI paths. A
     * Sensitive field's value is not among them, so it is still found. Task 0147 (D14, D15): matched loosely in the page
     * text ({@link CaseValuePlaces}); the vision path and the final check use the same places. Task 0147 (D16): a bank
     * number with no bank words on its page is dropped too.
     */
    /** Task 0295: the holds the context layer may decide (the value is read; only its label was missing or unclear). */
    private static final Set<String> CONTEXT_DECIDES = Set.of(ReasonCode.STRONG_SHAPE_NO_LABEL.name(),
            ReasonCode.NO_OWN_LABEL.name(), ReasonCode.OTHER_LABEL_CLAIMS.name());

    /**
     * Task 0295 (design {@code docs/work/0295-design.md} step 5): a held value is covered when two separate sources agree:
     * its context names its kind and no other ({@link ContextLayer#of}) and its own check passes ({@link
     * ContextLayer#valueCheckPasses}). Every other finding, and a hold of any other reason, is unchanged; the layer never
     * removes a cover.
     */
    static List<DetectedEntity> contextConfirmed(List<DetectedEntity> entities, Map<Integer, PageText> pages,
            java.util.function.Function<Set<Integer>, Map<Integer, List<com.securedoc.platform.application.port.out.PageRegionsPort.TableCell>>> cellsOf) {
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        Map<Integer, PageWords> words = new java.util.HashMap<>();
        Set<Integer> held = new java.util.TreeSet<>();
        for (DetectedEntity e : entities) {
            if (contextKind(e, pages) != null) held.add(e.pageNumber());
        }
        // Source A: the cells of the pages with a held value only, asked once (none: the pages' lines only).
        Map<Integer, List<com.securedoc.platform.application.port.out.PageRegionsPort.TableCell>> cells =
                held.isEmpty() ? Map.of() : cellsOf.apply(held);
        List<DetectedEntity> out = new ArrayList<>(entities.size());
        for (DetectedEntity e : entities) {
            EntityType kind = contextKind(e, pages);
            if (kind == null) {
                out.add(e);
                continue;
            }
            PageText page = pages.get(e.pageNumber());
            PageWords pageWords = words.computeIfAbsent(e.pageNumber(), n -> PageWords.fromPageText(page));
            ContextLayer.Context context = ContextLayer.of(pageWords, ValuePlace.ofText(e.startOffset(), e.endOffset()),
                    cells.getOrDefault(e.pageNumber(), List.of()));
            String value = page.text().substring(e.startOffset(), e.endOffset());
            boolean confirmed = ContextLayer.confirms(kind, value, context, today);
            if (DebugTrace.on()) {
                DebugTrace.record(e.pageNumber(), "context", DebugTrace.data("kind", e.entityType(), "reason",
                        e.reasonCode(), "region", context.region().name(), "kinds", context.kinds().toString(),
                        "otherLabel", context.otherLabel(), "label", context.labelText(), "cells",
                        cells.getOrDefault(e.pageNumber(), List.of()).size(), "confirmed", confirmed));
            }
            out.add(!confirmed ? e : new DetectedEntity(e.entityType(), e.pageNumber(), e.startOffset(), e.endOffset(),
                    Math.max(e.confidence(), OcrLabelBinding.LABEL_BOUND_CONFIDENCE), e.detectorName(),
                    e.detectorVersion(), null, context.labelText()));
        }
        return out;
    }

    /** What {@link #namedKindOutcome} keeps, and what it let go (by identity, in order). */
    record NamedKindOutcome(List<DetectedEntity> kept, List<DetectedEntity> released) { }

    /**
     * Design chat 16:41: each release as data for the final check: its page, its box on this reading, its kind and its
     * detector; a release whose place has no box is not carried (the final check then holds it as before: fail closed).
     */
    static List<ReleasedValues.Release> releasesOf(List<DetectedEntity> released, Map<Integer, PageText> pages) {
        List<ReleasedValues.Release> out = new ArrayList<>();
        for (DetectedEntity e : released) {
            PageText page = pages.get(e.pageNumber());
            EntityType kind = parseEntityType(e.entityType());
            if (page == null || kind == null) continue;
            FindingLocationMapper.resolveBoundingBox(page, e.startOffset(), e.endOffset(), e.detectorName())
                    .ifPresent(box -> out.add(new ReleasedValues.Release(e.pageNumber(), kind, box, e.detectorName())));
        }
        return out;
    }

    /**
     * Each SSN or ITIN held for a person for want of its own label ({@link #CONTEXT_DECIDES}) is put to the text AI
     * with its page, one request each. It is let go (not covered, no person) only when {@link NamedKindQuote#releases}
     * holds for the answer; every release logs its quote with the digits masked. No answer, an unusable answer or a
     * failure keeps every hold.
     */
    static NamedKindOutcome namedKindOutcome(SensitiveContentAnalysisPort semanticAnalysisPort,
            List<DetectedEntity> entities, Map<Integer, PageText> pages,
            com.securedoc.platform.domain.identity.TenantId tenantId, String documentId) {
        List<DetectedEntity> held = new ArrayList<>();
        List<SensitiveContentAnalysisPort.PageContent> asks = new ArrayList<>();
        for (DetectedEntity e : entities) {
            EntityType kind = contextKind(e, pages);
            if (kind != EntityType.SSN && kind != EntityType.ITIN) continue;
            String value = pages.get(e.pageNumber()).text().substring(e.startOffset(), e.endOffset());
            if (value.replaceAll("\\D", "").length() != 9) continue;
            held.add(e);
            asks.add(new SensitiveContentAnalysisPort.PageContent(held.size(),
                    value.replace('\n', ' ') + "\n" + pages.get(e.pageNumber()).text()));
        }
        if (held.isEmpty()) return new NamedKindOutcome(entities, List.of());
        SensitiveContentAnalysisPort.AnalysisOutput output;
        try {
            output = semanticAnalysisPort.analyze(new SensitiveContentAnalysisPort.AnalysisRequest(tenantId, asks,
                    SensitiveContentAnalysisPort.AnalysisPolicy.of(SensitiveContentAnalysisPort.AnalysisPolicy.Ask.NAMED_KIND)));
        } catch (RuntimeException failure) {
            log.warn("SSN_NAMED_KIND_FAILED document={} held={} type={}", documentId, held.size(),
                    failure.getClass().getSimpleName());
            return new NamedKindOutcome(entities, List.of());
        }
        Set<DetectedEntity> released = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (DiscoveredSensitiveContent answer : output.findings()) {
            int i = answer.pageNumber() - 1;
            if (i < 0 || i >= held.size()) continue;
            DetectedEntity e = held.get(i);
            String pageText = pages.get(e.pageNumber()).text();
            if (!NamedKindQuote.releases(answer.entityType(), answer.matchedText(), pageText, e.startOffset(),
                    e.endOffset())) continue;
            released.add(e);
            // Design chat 15:23: the product log holds the phrase, the quote's length and the place, never the quote's
            // words (they can hold names or values); the test trace (test builds only) holds the quote, digits masked.
            log.info("SSN_NAMED_KIND_RELEASED document={} page={} at={} kind={} phrase=\"{}\" quoteLength={}", documentId,
                    e.pageNumber(), e.startOffset(), e.entityType(), NamedKindQuote.phrase(answer.matchedText()),
                    answer.matchedText().length());
            if (DebugTrace.on()) {
                DebugTrace.record(e.pageNumber(), "ssnNamedKind", DebugTrace.data("kind", e.entityType(), "at",
                        e.startOffset(), "released", true, "quote", NamedKindQuote.masked(answer.matchedText())));
            }
        }
        log.info("SSN_NAMED_KIND_ASKED document={} held={} released={}", documentId, held.size(), released.size());
        if (released.isEmpty()) return new NamedKindOutcome(entities, List.of());
        List<DetectedEntity> out = new ArrayList<>(entities.size());
        List<DetectedEntity> let = new ArrayList<>();
        for (DetectedEntity e : entities) {
            if (released.contains(e)) let.add(e); else out.add(e);
        }
        return new NamedKindOutcome(out, let);
    }

    /** The held finding's kind when the context layer decides it (its reason and a place in its page's text), else null. */
    private static EntityType contextKind(DetectedEntity e, Map<Integer, PageText> pages) {
        PageText page = pages.get(e.pageNumber());
        if (e.reasonCode() == null || !CONTEXT_DECIDES.contains(e.reasonCode()) || page == null) return null;
        if (e.startOffset() < 0 || e.endOffset() > page.text().length() || e.endOffset() <= e.startOffset()) return null;
        return parseEntityType(e.entityType());
    }

    /**
     * Task 0295: the table cells of {@code pages} from the layout model, or none when it is not set or fails (counts
     * and the failure's type only are logged: the layer then reads the pages' lines).
     */
    private Map<Integer, List<com.securedoc.platform.application.port.out.PageRegionsPort.TableCell>> tableCells(
            Document document, com.securedoc.platform.domain.identity.TenantId tenantId, Set<Integer> pages) {
        if (pageRegions == null) return Map.of();
        try (InputStream stream = storagePort.retrieve(original(document, tenantId).storageReference())) {
            var cells = pageRegions.tableCells(stream, pages);
            log.info("CONTEXT_REGIONS pages={} withCells={}", pages.size(), cells.size());
            return cells;
        } catch (Exception e) {
            log.warn("CONTEXT_REGIONS_FAILED pages={} type={}", pages.size(), e.getClass().getSimpleName());
            return Map.of();
        }
    }

    private List<DetectedEntity> notTheCasesOwnValues(List<DetectedEntity> entities,
                                                             Map<Integer, PageText> pages, Set<String> ownValues) {
        List<DetectedEntity> out = new ArrayList<>(entities.size());
        int dropped = 0;
        int noBank = 0;
        Map<Integer, List<int[]>> places = new java.util.HashMap<>();
        Map<Integer, Boolean> bank = new java.util.HashMap<>();
        for (DetectedEntity e : entities) {
            PageText page = pages.get(e.pageNumber());
            EntityType type = parseEntityType(e.entityType());
            // Task 0147 (D14, D15): the case's own value wherever OCR put it (split, one character off), not only an
            // exact span; an ID-like finding over it is dropped.
            if (page != null && ID_LIKE.contains(type) && !ownValues.isEmpty() && e.startOffset() < e.endOffset()
                    && CaseValuePlaces.overlaps(places.computeIfAbsent(e.pageNumber(),
                            n -> CaseValuePlaces.in(page.text(), ownValues)), e.startOffset(), e.endOffset())) {
                dropped++;
                continue;
            }
            // Task 0147 (D16): a bank number needs bank words on its page (the rules readers check this themselves;
            // here for the AI's).
            if (page != null && BankContext.bankKind(type)
                    && (!bank.computeIfAbsent(e.pageNumber(), n -> BankContext.present(page.text()))
                    || BankContext.phoneLike(page.text(), e.startOffset(), e.endOffset()))) {
                noBank++;
                continue;
            }
            out.add(e);
        }
        if (dropped > 0 || noBank > 0) {
            log.info("CASE_OWN_VALUES_NOT_FOUND dropped={} noBankContext={}", dropped, noBank); // counts only, never a value
        }
        return out;
    }

    /** The case's own values, normalized; none when not wired or when they cannot be read (nothing is then dropped). */
    private Set<String> ownValuesOf(DetectSensitiveDataCommand command, Document document) {
        if (ownCaseValues == null) return Set.of();
        try {
            Set<String> values = new java.util.HashSet<>();
            for (String value : ownCaseValues.of(command.tenantId(), document.packageId())) {
                String normalized = CaseOwnValues.normalized(value);
                if (normalized.length() >= 4) values.add(normalized);
            }
            return values;
        } catch (RuntimeException e) {
            log.warn("CASE_OWN_VALUES_UNAVAILABLE document={} error={}", command.documentId(), e.getClass().getSimpleName());
            return Set.of();
        }
    }

    /** Task 0130: in an AI finding's detector version, the value is bound to its own label on its line and checks out. */
    static final String OWN_LABEL_MARK = ";label=OWN";

    /** Task 0150: the longest tail {@link #aiFindingVersion} adds to the analyzer's version. */
    static final int AI_VERSION_TAIL_MAX = (";validation=NOT_APPLICABLE;plausibility=HOLD" + OWN_LABEL_MARK).length();

    /**
     * Task 0150 (D21): an AI finding's detector version, {@code <analyzer version>;validation=…;plausibility=PASS|HOLD}
     * and {@link #OWN_LABEL_MARK} when its own label owns it. The analyzer's part is cut to leave room for the tail, so
     * the whole always fits {@code findings.detector_version} and the marks are never cut off.
     */
    public static String aiFindingVersion(String analyzerVersion,
                                          SensitiveDataValidationPort.ValidationOutcome validation,
                                          boolean hold, boolean ownLabel) {
        String head = DetectorSource.fitted(String.valueOf(analyzerVersion),
                DetectorSource.MAX_VERSION_LENGTH - AI_VERSION_TAIL_MAX);
        return head + ";validation=" + validation + ";plausibility=" + (hold ? "HOLD" : "PASS")
                + (ownLabel ? OWN_LABEL_MARK : "");
    }

    /** Task 0130 (owner decision 2): the least such a value keeps: the default line for automatic redaction. */
    static final double OWN_LABEL_FLOOR = 0.80;

    /**
     * Whether a finding is covered without a person: {@link #coversWithoutAPerson}, with the reason on its placement
     * (the own-label rule's, or a placement step's such as {@code MODEL_BOX_IMPLAUSIBLE}).
     */
    static boolean autoConfirms(Finding finding, TenantRedactionPolicy tenantPolicy) {
        return coversWithoutAPerson(finding.entityType(), finding.location().hasBoundingBox(),
                finding.placement() != null && finding.placement().reason() != null, tenantPolicy);
    }

    /**
     * The one cover test: review mode "uncertain only", not a kind a person always decides (names), a box to cover, and
     * no reason that sends it to a person. The score is never compared: the reason decides; the entity's auto-redact
     * threshold stays stored, unused.
     */
    static boolean coversWithoutAPerson(EntityType kind, boolean hasBox, boolean hasReason, TenantRedactionPolicy policy) {
        return policy.reviewMode() == ReviewMode.UNCERTAIN_ONLY
                && !com.securedoc.platform.domain.business.RedactionCatalog.alwaysReviewed().contains(kind)
                && hasBox
                && !hasReason;
    }

    /**
     * Every page check detection ends the document with, once, in the development trace: its page, reason (a fixed
     * NO_REASON when it has none) and the step that made it, so a replay compare counts a page held for a person whatever
     * made the check; then one document marker that page checks were traced. Nothing when tracing is off.
     */
    static void tracePageChecks(List<Finding> findings) {
        if (!DebugTrace.on()) return;
        int count = 0;
        for (Finding f : findings) {
            if (f.entityType() != EntityType.UNREAD_PAGE) continue;
            String reason = f.placement() != null && f.placement().reason() != null ? f.placement().reason() : "NO_REASON";
            DebugTrace.record(f.location().pageNumber(), "pageCheck", DebugTrace.data("reason", reason,
                    "detector", f.detectorSource().detectorName()));
            count++;
        }
        // One marker per document, page checks or none, so a record tells "none" from "not traced by this tree".
        DebugTrace.record(DebugTrace.DOCUMENT, "pageChecksTraced", DebugTrace.data("pageChecks", count));
    }

    /** Policy, findings, state, events and audit of the document (whole document or gathered batches). */
    private DetectSensitiveDataResult complete(DetectSensitiveDataCommand command, Document document,
                                               TenantRedactionPolicy tenantPolicy, AllFindings all,
                                               int unlocatedSemantic, long startedNanos,
                                               CorrelationId correlationId) {
        List<Finding> findings = all.findings();
        Set<EntityType> enabledTypes = tenantPolicy.enabledEntityTypes();
        // Task 0168 part 3: 3 or more proposals with a label the rules do not know on a page are one page item; their
        // label spellings are logged per entity (words only).
        LabelsNotRecognised.markAndLog(findings, String.valueOf(document.tenantId()));
        // The reason code decides, not the score (autoConfirms): a finding is confirmed automatically only when the review
        // mode allows it, its kind is not always reviewed, it has a box and no reason sends it to a person. Every other
        // finding stays DETECTED for review.
        for (Finding finding : findings) {
            // Task 0105: never without a reader.
            if (finding.placement() == null) finding.applyPlacement(FindingPlacements.fallback(finding));
            // Task 0318: a finding with no text record (vision, an unplaced AI answer, a page for a person) gets the
            // record of what it carries: its reader, its label, the AI; shape and proof unknown (no text to check).
            if (evidenceRecord && finding.evidence() == null) finding.applyEvidence(EvidenceOf.placed(finding));
            // Task 0318 fix: the label slots as the own-label rule decided, now that every reason is final.
            if (evidenceRecord) finding.applyEvidence(EvidenceOf.verdict(finding.evidence(), finding.placement()));
            // Task 0062: the style of this moment goes with the finding, so a later change reaches new documents only.
            // Task 0064: what the page image showed has no reliable place in the text: it is always removed in full.
            finding.applyStyle(finding.origin().paths().contains(DetectionPath.VISION)
                    ? com.securedoc.platform.domain.business.RedactionStyle.REMOVE_FULLY
                    : tenantPolicy.styleOf(finding.entityType()));
            if (autoConfirms(finding, tenantPolicy)) {
                // Task 0294: recorded as decided by AUTO:CONFIDENCE_POLICY.
                finding.confirmAutomatically("CONFIDENCE_POLICY", "Auto-confirmed by tenant confidence policy");
            }
        }
        tracePageChecks(findings);
        if (!findings.isEmpty()) {
            findingRepository.saveAll(findings);
        }

        boolean requiresReview = findings.stream().anyMatch(f -> f.status() == FindingStatus.DETECTED);
        boolean requiresRedaction = findings.stream().anyMatch(f -> f.status() == FindingStatus.CONFIRMED);

        PolicyDecision overallDecision = requiresReview
                ? PolicyDecision.REVIEW
                : (requiresRedaction ? PolicyDecision.REDACT : PolicyDecision.ALLOW);

        // REDACTING is also the safe-output preparation state. With no findings, the redaction
        // engine burn-flattens the PDF with zero targets so the customer still receives output.
        // With review findings, the document remains here until only confirmed/dismissed items remain.
        document.startRedaction();
        documentRepository.save(document);

        Map<String, Integer> findingsByType = buildFindingsByType(findings);
        Map<String, List<Integer>> findingPagesByType = buildFindingPagesByType(findings);
        Map<String, Integer> finalPageTypeCounts = buildFindingPageTypeCounts(findings);
        Map<String, Integer> multiFindingPageTypes = finalPageTypeCounts.entrySet().stream()
                .filter(entry -> entry.getValue() > 1)
                .collect(java.util.stream.Collectors.toMap(
                        Map.Entry::getKey, Map.Entry::getValue,
                        (left, right) -> left, java.util.TreeMap::new));
        long autoConfirmedCount = findings.stream().filter(f -> f.status() == FindingStatus.CONFIRMED).count();
        log.info("DOCUMENT_DETECTION_COMPLETED document={} package={} findings={} byType={} pagesByType={} pageTypeCounts={} multiFindingPageTypes={} autoConfirmed={} reviewRequired={} decision={} enabledTypes={} maskSsnLastFour={} durationMs={}",
                command.documentId(), command.packageId(), findings.size(), findingsByType, findingPagesByType,
                finalPageTypeCounts, multiFindingPageTypes, autoConfirmedCount, requiresReview, overallDecision,
                enabledTypes, tenantPolicy.maskSsnLastFour(), elapsedMillis(startedNanos));

        eventPublisher.publish(DocumentDetectionCompletedEvent.of(
                command.documentId(), command.packageId(), command.tenantId(),
                findings.size(), requiresRedaction, correlationId));

        for (Finding finding : findings) {
            eventPublisher.publish(FindingDetectedEvent.of(
                    finding.id(), finding.documentId(), command.tenantId(),
                    finding.entityType(), finding.confidence(), correlationId));
        }

        auditService.recordSuccess(
                command.tenantId(), SYSTEM_ACTOR,
                AuditAction.DOCUMENT_DETECTION_COMPLETED,
                "Document", command.documentId().toString(), command.packageId(), correlationId,
                withPagePaths("Detection completed: findings=" + findings.size()
                        + ", autoConfirmed=" + findings.stream().filter(f -> f.status() == FindingStatus.CONFIRMED).count()
                        + ", requiresReview=" + requiresReview
                        + ", threshold=" + tenantPolicy.autoRedactThreshold()
                        + ", reviewMode=" + tenantPolicy.reviewMode()
                        + ", enabledTypes=" + enabledTypes.size()
                        + ", unlocatedSemantic=" + unlocatedSemantic
                        + ", decision=" + overallDecision
                        + ", types=" + findingsByType, all));

        return DetectSensitiveDataResult.of(
                command.documentId(), document.status(), findings.size(),
                findingsByType, requiresRedaction, overallDecision);
    }

    /**
     * Task 0064: how the pages were read and the AI models that took part (page numbers, reason names, OCR confidence,
     * codes, model names and digests; never a value). Nothing when neither is known, so older details stay as they were.
     */
    private static String withPagePaths(String base, AllFindings all) {
        StringBuilder detail = new StringBuilder(base);
        List<PageRoute> vision = all.routes().stream().filter(PageRoute::vision).toList();
        if (!all.routes().isEmpty()) {
            detail.append(", textPages=").append(all.routes().size() - vision.size())
                    .append(", signaturePages=").append(all.routes().stream()
                            .filter(r -> r.path() == PageRoute.Path.FAST_SIGNATURE).count())
                    .append(", visionPages=").append(vision.size() - all.notRead().size())
                    .append(", visionPagesToPerson=").append(all.notRead().size());
        }
        if (!all.models().isEmpty()) {
            detail.append(", aiModels=[").append(FindingOrigin.encodeModels(all.models())).append(']');
        }
        if (!vision.isEmpty()) {
            detail.append(", routed=[");
            for (int i = 0; i < vision.size(); i++) {
                PageRoute route = vision.get(i);
                if (detail.length() > MAX_DETAIL_FOR_ROUTED) {
                    detail.append(" +").append(vision.size() - i);
                    break;
                }
                if (i > 0) detail.append(' ');
                detail.append('p').append(route.page()).append(':')
                        .append(route.reasons().stream().map(Enum::name)
                                .collect(java.util.stream.Collectors.joining("+")));
                if (route.ocrConfidence() != null) {
                    detail.append("@ocr").append(String.format(java.util.Locale.ROOT, "%.2f", route.ocrConfidence()));
                }
                String why = all.notRead().get(route.page());
                if (why != null) detail.append("->PERSON(").append(why).append(')');
            }
            detail.append(']');
        }
        return detail.toString();
    }

    private SemanticResolution resolveSemanticDiscoveries(List<DiscoveredSensitiveContent> discoveries,
                                                          Map<Integer, PageText> pagesByNumber,
                                                          Set<EntityType> enabledTypes,
                                                          boolean maskSsnLastFour) {
        List<DetectedEntity> located = new ArrayList<>();
        List<UnlocatedSemanticFinding> unlocated = new ArrayList<>();
        Set<String> matched = new java.util.HashSet<>();
        // Task 0163 (D2): the AI proposes; the own-label rule decides each value at its place on the page.
        Map<Integer, PageWords> words = new HashMap<>();
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        int[] dropped = {0};

        for (DiscoveredSensitiveContent discovery : discoveries) {
            EntityType type = parseEntityType(discovery.entityType());
            // Task 0188 (owner 3 Dec 15:25): a 9xx value is an ITIN whatever the AI named it; the ITIN switch decides.
            EntityType byValue = OwnLabelRule.kindOfValue(type, discovery.matchedText());
            if (byValue != type) {
                discovery = new DiscoveredSensitiveContent(byValue.name(), discovery.pageNumber(),
                        discovery.matchedText(), discovery.contextText(), discovery.confidence(),
                        discovery.analyzerName(), discovery.analyzerVersion());
                type = byValue;
            }
            if (!enabledTypes.contains(type)) {
                continue;
            }
            boolean ssnLastFour = type == EntityType.SSN && isSsnLastFourDiscovery(discovery);
            if (type == EntityType.SSN && !isExposedSsnValue(discovery)) {
                // Model contract guardrail: a conceptual mention such as "Social Security number"
                // contains no exposed SSN value and therefore has nothing to redact.
                continue;
            }
            if (ssnLastFour && !maskSsnLastFour) {
                continue;
            }
            String matchedText = ssnLastFour
                    ? discovery.matchedText().replaceAll("[^0-9]", "")
                    : discovery.matchedText();
            PageText page = pagesByNumber.get(discovery.pageNumber());
            if (page == null || page.text().isBlank()) {
                continue;
            }

            int[] offsets = resolveOffsets(page.text(), matchedText, discovery.contextText());
            String trustedContext = trustedContext(page.text(), offsets, discovery.contextText());
            ValidationEvidence validation = deterministicValidationPort.validate(new Candidate(
                    discovery.entityType(), matchedText, trustedContext));
            SensitiveCandidatePlausibilityPolicy.Evaluation plausibility = candidatePlausibilityPolicy.evaluate(
                    type, matchedText, trustedContext, maskSsnLastFour, validation.outcome());
            // Task 0313 (b): a date with a role label beside it (expiry, issue, validity; 4a/4b on a card) is never a
            // date of birth or a licence number, whatever the AI named it.
            if (dateRole && plausibility.plausible() && offsets != null && datedKind(type)
                    && com.securedoc.platform.application.detection.ownlabel.DateRole.hasRole(
                    com.securedoc.platform.application.detection.ownlabel.PageWords.fromPageText(page),
                    com.securedoc.platform.application.detection.ownlabel.ValuePlace.ofText(offsets[0], offsets[1]))) {
                plausibility = SensitiveCandidatePlausibilityPolicy.Evaluation.reject("DATE_ROLE");
            }
            // W10 cause 3: a date the AI alone calls a date of birth, on a card row and nowhere under a birth label.
            if (plausibility.plausible() && type == EntityType.DATE_OF_BIRTH
                    && CardRowDates.cardRowDate(page.text(), matchedText)) {
                plausibility = SensitiveCandidatePlausibilityPolicy.Evaluation.reject("CARD_ROW_DATE");
            }
            // Task 0325 (b): the same date printed elsewhere under a label of something else is no date of birth here.
            // A proposal the page holds more than once with no context to tell the copies apart is judged at each.
            if (plausibility.plausible() && type == EntityType.DATE_OF_BIRTH
                    && labelledOtherwiseElsewhere(page, offsets != null ? List.<int[]>of(offsets)
                    : ValuePlaces.of(page.text(), matchedText))) {
                plausibility = SensitiveCandidatePlausibilityPolicy.Evaluation.reject("DATE_COPY_LABELLED");
            }
            if (!plausibility.plausible()) {
                // Do not persist impossible/contradictory classifications as low-confidence review
                // clutter. Log only type/page/reason; never the candidate value or surrounding text.
                log.info("AI_FINDING_REJECTED type={} page={} reason={} validation={}",
                        type, discovery.pageNumber(), plausibility.reasonCode(), validation.outcome());
                DebugTrace.record(discovery.pageNumber(), "ai.rejected", DebugTrace.data("kind", type.name(),
                        "value", matchedText, "reason", plausibility.reasonCode(), "validation",
                        String.valueOf(validation.outcome())));
                if (!passedOnForAPerson(type, plausibility.reasonCode())) continue;
                // Task 0187 (design chat 14:12, the v6d-06 leak): an SSN read with a digit too few or too many is not
                // dropped here; the own-label rule decides it at its place. Under its own label, or read unsurely, it
                // goes to a person; read clearly with no label of its own, it is dropped there (D1). Never covered.
                List<int[]> places = offsets != null ? List.<int[]>of(offsets) : ValuePlaces.of(page.text(), matchedText);
                String heldVersion = aiFindingVersion(discovery.analyzerVersion(), validation.outcome(), true, false);
                for (int[] place : places) {
                    DetectedEntity e = heldForAPerson(type, page, words, today, maskSsnLastFour, new DetectedEntity(
                            discovery.entityType(), discovery.pageNumber(), place[0], place[1],
                            Math.min(discovery.confidence(), AI_ALONE_CONFIDENCE), discovery.analyzerName(), heldVersion));
                    if (e == null) {
                        dropped[0]++;
                        continue;
                    }
                    if (offsets == null) matched.add(placeKey(discovery.pageNumber(), place[0], place[1]));
                    located.add(e);
                }
                continue;
            }

            double effectiveConfidence = evidenceConfidencePolicy.effectiveSemanticConfidence(
                    discovery.confidence(), validation.outcome());
            // Task 0103: the shape fits, the words around it do not say so: kept, for a person.
            if (plausibility.review()) effectiveConfidence = Math.min(effectiveConfidence, AI_ALONE_CONFIDENCE);
            // Task 0130 (owner decision 2): placed once, its kind's check supports it, nothing around it points
            // elsewhere, and a label of its own kind owns it on its line: as sure as the rules' bound value, so it is
            // not held at the AI-alone 0.75 and keeps at least the default line. Names stay a person's decision.
            boolean ownLabel = offsets != null && type != EntityType.PERSON_NAME && !plausibility.review()
                    && validation.outcome() == SensitiveDataValidationPort.ValidationOutcome.SUPPORTS
                    && deterministicValidationPort.ownLabelOnLine(type.name(), page.text(), offsets[0], offsets[1]);
            if (ownLabel) {
                effectiveConfidence = Math.max(effectiveConfidence, OWN_LABEL_FLOOR);
            }
            String analyzerVersion = aiFindingVersion(discovery.analyzerVersion(), validation.outcome(),
                    plausibility.review(), ownLabel);

            if (type == EntityType.PERSON_NAME) {
                // Task 0072: the same written name on the page is the same person, so each place is found.
                List<int[]> places = wholeWords(page.text(), matchedText);
                if (places.isEmpty()) {
                    unlocated.add(new UnlocatedSemanticFinding(type, discovery.pageNumber(), effectiveConfidence,
                            discovery.analyzerName(), analyzerVersion));
                }
                for (int[] place : places) {
                    located.add(new DetectedEntity(discovery.entityType(), discovery.pageNumber(), place[0], place[1],
                            effectiveConfidence, discovery.analyzerName(), analyzerVersion));
                }
                continue;
            }

            if (offsets == null) {
                // Task 0105, step 2b: a value that is not on the page exactly once is placed at every place it
                // stands, or where it stands as OCR reads it. Only a value found nowhere goes to a person.
                List<int[]> places = ValuePlaces.of(page.text(), matchedText);
                // A value OCR misread is placed by its context's neighbour line, for a person only.
                int[] byContext = places.isEmpty() ? ContextRowPlace.of(page, matchedText, discovery.contextText()) : null;
                if (byContext != null) {
                    // Always a person's: without this place the value would go to a person with no place, so no rule
                    // drops it here (a label of another kind on the line above is the very line that placed it). The
                    // place is a guess, so the value also stays not placed below: a wrong guess never hides it.
                    located.add(new DetectedEntity(discovery.entityType(), discovery.pageNumber(), byContext[0],
                            byContext[1], Math.min(effectiveConfidence, AI_ALONE_CONFIDENCE), discovery.analyzerName(),
                            analyzerVersion, ReasonCode.CHARACTERS_UNSURE.name(), null));
                }
                if (places.isEmpty()) {
                    unlocated.add(new UnlocatedSemanticFinding(
                            type, discovery.pageNumber(), effectiveConfidence,
                            discovery.analyzerName(), analyzerVersion));
                }
                for (int[] place : places) {
                    DetectedEntity e = byRule(type, page, words, today, maskSsnLastFour, new DetectedEntity(discovery.entityType(),
                            discovery.pageNumber(), place[0], place[1], effectiveConfidence, discovery.analyzerName(),
                            analyzerVersion));
                    if (e == null) {
                        dropped[0]++;
                        continue;
                    }
                    matched.add(placeKey(discovery.pageNumber(), place[0], place[1]));
                    located.add(e);
                }
                continue;
            }

            DetectedEntity e = byRule(type, page, words, today, maskSsnLastFour, new DetectedEntity(
                    discovery.entityType(), discovery.pageNumber(), offsets[0], offsets[1],
                    effectiveConfidence, discovery.analyzerName(), analyzerVersion));
            if (e == null) dropped[0]++;
            else located.add(e);
        }
        return new SemanticResolution(located, unlocated, matched, dropped[0]);
    }

    /**
     * Task 0187: a plausibility reject that says only that the characters read have the wrong number of digits for the
     * kind. OCR or the AI dropping or adding a digit is no evidence that it isn't one, so the own-label rule decides it,
     * and at most a person. Every other reject (another kind's shape, a contradicting check, a policy) still drops it.
     */
    /** Task 0325 (b): at one of these places the date has no birth label and a copy elsewhere a label of something else. */
    static boolean labelledOtherwiseElsewhere(PageText page, List<int[]> places) {
        if (page == null || places == null || places.isEmpty()) return false;
        com.securedoc.platform.application.detection.ownlabel.PageWords words =
                com.securedoc.platform.application.detection.ownlabel.PageWords.fromPageText(page);
        return places.stream().anyMatch(o -> com.securedoc.platform.application.detection.ownlabel.DateCopies
                .labelledOtherwiseElsewhere(words, com.securedoc.platform.application.detection.ownlabel.ValuePlace.ofText(o[0], o[1])));
    }

    static boolean passedOnForAPerson(EntityType type, String rejectReason) {
        return type == EntityType.SSN && "SSN_VALUE_NOT_NINE_DIGITS".equals(rejectReason);
    }

    /**
     * Task 0187: such a proposal through the own-label rule ({@link #byRule}): null when the rule drops it, otherwise kept
     * for a person with the rule's reason. The rule can't cover a value of the wrong number of digits; if it ever did,
     * a person decides it anyway ({@code SHAPE_NOT_VALID}). Task 0193 A1 (design chat 3 Dec 23:48): except an SSN under
     * its own label that OCR read with one digit added or missing ({@link OwnLabelRule#ssnOneDigitOff}): covered as read.
     */
    static DetectedEntity heldForAPerson(EntityType type, PageText page, Map<Integer, PageWords> words,
                                         java.time.LocalDate today, boolean maskSsnLastFour, DetectedEntity e) {
        DetectedEntity ruled = byRule(type, page, words, today, maskSsnLastFour, e);
        if (ruled == null) return null;
        int end = Math.min(ruled.endOffset(), page.text().length());
        boolean oneDigitOff = ruled.reasonCode() == null && type == EntityType.SSN
                && OwnLabelRule.ssnOneDigitOff(page.text().substring(Math.min(ruled.startOffset(), end), end));
        if (oneDigitOff) {
            log.info("AI_FINDING_COVERED type={} page={} reason=SSN_ONE_DIGIT_OFF", type, e.pageNumber());
            return ruled;
        }
        String reason = ruled.reasonCode() != null ? ruled.reasonCode() : ReasonCode.SHAPE_NOT_VALID.name();
        log.info("AI_FINDING_FOR_A_PERSON type={} page={} reason={}", type, e.pageNumber(), reason);
        return new DetectedEntity(ruled.entityType(), ruled.pageNumber(), ruled.startOffset(), ruled.endOffset(),
                ruled.confidence(), ruled.detectorName(), ruled.detectorVersion(), reason, ruled.labelWords());
    }

    /**
     * Task 0163 (D1, D2): an AI value checked with the own-label rule at its place on the page. Own label and valid shape:
     * kept with no reason (covered); one of the two: kept with the rule's reason and label words (a person decides);
     * neither: a person, LABEL_NOT_RECOGNISED (task 0168 part 3); dropped (null) only when masked or under the label of
     * something else. Never a value in the reason or the label words.
     */
    static DetectedEntity byRule(EntityType type, PageText page, Map<Integer, PageWords> words, java.time.LocalDate today,
                                 DetectedEntity e) {
        return byRule(type, page, words, today, false, e);
    }

    /**
     * Task 0176: as {@link #byRule(EntityType, PageText, Map, java.time.LocalDate, DetectedEntity)}, with "Treat labeled
     * last-four SSNs as sensitive": on, the four digits of an SSN masked to its last four are the labelled last four,
     * never dropped for the mask ({@link OwnLabelRule#evaluateProposal(EntityType, PageWords, ValuePlace,
     * java.time.LocalDate, OwnLabelRule.LastFour)}).
     */
    static DetectedEntity byRule(EntityType type, PageText page, Map<Integer, PageWords> words, java.time.LocalDate today,
                                 boolean maskSsnLastFour, DetectedEntity e) {
        PageWords pageWords = words.computeIfAbsent(e.pageNumber(), n -> PageWords.fromPageText(page));
        // Task 0168 part 3, task 0172: an AI value is a proposal; with a valid shape it is never dropped for want of a
        // label the rules know (LABEL_NOT_RECOGNISED); with neither its own label nor a valid shape it is dropped (D1).
        ValuePlace place = ValuePlace.ofText(e.startOffset(), e.endOffset());
        Outcome outcome = OwnLabelRule.evaluateProposal(type, pageWords, place, today,
                OwnLabelRule.LastFour.detect(maskSsnLastFour));
        if (DebugTrace.on()) {
            int end = Math.min(e.endOffset(), page.text().length());
            DebugTrace.record(e.pageNumber(), "ownLabel.proposal", DebugTrace.data("kind", type.name(),
                    "value", page.text().substring(Math.min(e.startOffset(), end), end),
                    "at", List.of(e.startOffset(), e.endOffset()), "detector", e.detectorName(),
                    "confidence", e.confidence(), "outcome", String.valueOf(outcome),
                    "shape", String.valueOf(OwnLabelRule.shapeOf(type,
                            page.text().substring(Math.min(e.startOffset(), end), end), today)),
                    "dropReason", outcome.dropped()
                            ? String.valueOf(OwnLabelRule.proposalDropReason(type, pageWords, place, today)) : null));
        }
        if (outcome.dropped()) {
            log.info("PROPOSAL_DROPPED path=AI kind={} page={} reason={}", type, e.pageNumber(),
                    OwnLabelRule.proposalDropReason(type, pageWords, place, today));
            return null;
        }
        return new DetectedEntity(e.entityType(), e.pageNumber(), e.startOffset(), e.endOffset(), e.confidence(),
                e.detectorName(), e.detectorVersion(), outcome.forAPerson() ? outcome.reason().name() : null,
                outcome.labelWords());
    }

    /** Task 0181: a vision page's items as the model gave them and as decided, with their boxes, in the debug trace. */
    private static void traceVision(PageRoute route, VisionPageResult result, List<PageBatchFindings.Candidate> kept) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (VisionPageResult.Item item : result.items()) {
            var b = item.box();
            // Task 0190: the model's own characters and label words too, so a recorded replay can run 0184's lift.
            items.add(DebugTrace.data("kind", item.kind().name(), "checkLine", item.checkLine(),
                    "box", b == null ? null : List.of(b.left(), b.top(), b.width(), b.height()),
                    "text", item.text(), "labelWords", item.labelWords()));
            if (b != null) {
                DebugTrace.box(route.page(), "vision", item.kind().name(), b.left(), b.top(), b.width(), b.height());
            }
        }
        List<Map<String, Object>> decided = new ArrayList<>();
        for (PageBatchFindings.Candidate c : kept) {
            var b = c.location().boundingBox();
            decided.add(DebugTrace.data("kind", c.type().name(), "confidence", c.confidence(),
                    "detector", c.source() == null ? null : c.source().toString(),
                    "reason", c.placement() == null ? null : c.placement().reason(),
                    "labelWords", c.placement() == null ? null : c.placement().labelWords(),
                    "box", b == null ? null : List.of(b.left(), b.top(), b.width(), b.height())));
        }
        DebugTrace.record(route.page(), "vision.decided", DebugTrace.data("read", result.read(), "code", result.code(),
                "reason", result.reason(), "incomplete", result.incomplete(), "items", items, "kept", decided));
    }

    /** Task 0181: the AI's proposals as it answered them, in the debug trace (values included). */
    private static void traceProposals(List<DiscoveredSensitiveContent> discoveries) {
        Map<Integer, List<Map<String, Object>>> byPage = new java.util.TreeMap<>();
        for (DiscoveredSensitiveContent d : discoveries) {
            byPage.computeIfAbsent(d.pageNumber(), p -> new ArrayList<>()).add(DebugTrace.data(
                    "kind", d.entityType(), "value", d.matchedText(), "context", d.contextText(),
                    "confidence", d.confidence(), "detector", d.analyzerName(), "version", d.analyzerVersion()));
        }
        byPage.forEach((page, list) -> DebugTrace.record(page, "ai.proposals", DebugTrace.data("proposals", list)));
    }

    /** Task 0181: readings of values, per page, in the debug trace (values included). */
    private static void traceEntities(String step, List<DetectedEntity> entities, Map<Integer, PageText> pages) {
        Map<Integer, List<Map<String, Object>>> byPage = new java.util.TreeMap<>();
        for (DetectedEntity e : entities) {
            PageText page = pages.get(e.pageNumber());
            String value = null;
            if (page != null) {
                int end = Math.min(e.endOffset(), page.text().length());
                value = page.text().substring(Math.min(e.startOffset(), end), end);
            }
            byPage.computeIfAbsent(e.pageNumber(), p -> new ArrayList<>()).add(DebugTrace.data(
                    "kind", e.entityType(), "value", value, "at", List.of(e.startOffset(), e.endOffset()),
                    "confidence", e.confidence(), "detector", e.detectorName(), "version", e.detectorVersion(),
                    "reason", e.reasonCode(), "labelWords", e.labelWords()));
        }
        byPage.forEach((page, list) -> DebugTrace.record(page, step, DebugTrace.data("values", list)));
    }

    /** Task 0181: one finding as decided (covered, or a person), with its box, in the debug trace. */
    private static void traceFinding(DetectedEntity e, PageText page, FindingLocation location, double confidence) {
        String value = null;
        if (page != null) {
            int end = Math.min(e.endOffset(), page.text().length());
            value = page.text().substring(Math.min(e.startOffset(), end), end);
        }
        String decision = e.reasonCode() == null ? "COVER" : "PERSON";
        var box = location.boundingBox();
        DebugTrace.record(e.pageNumber(), "finding", DebugTrace.data("kind", e.entityType(), "value", value,
                "decision", decision, "reason", e.reasonCode(), "labelWords", e.labelWords(),
                "detector", e.detectorName(), "version", e.detectorVersion(), "confidence", confidence,
                "box", box == null ? null : List.of(box.left(), box.top(), box.width(), box.height())));
        if (box != null) {
            DebugTrace.box(e.pageNumber(), e.reasonCode() == null ? "covered" : "person",
                    e.entityType() + (e.reasonCode() == null ? "" : " " + e.reasonCode()),
                    box.left(), box.top(), box.width(), box.height());
        }
    }

    /** Task 0105: a place on a page, to tell which findings were placed by matching (step 2b). */
    private static String placeKey(int page, int start, int end) {
        return page + ":" + start + ":" + end;
    }

    static boolean isExposedSsnValue(DiscoveredSensitiveContent discovery) {
        String digits = discovery.matchedText().replaceAll("[^0-9]", "");
        // Task 0187 (v6d-06): 8 or 10 digits is a value read with a digit missing or added, not a mention; the
        // plausibility check rejects it for its digits and the own-label rule decides it (passedOnForAPerson).
        if (digits.length() >= 8 && digits.length() <= 10) {
            return true;
        }
        return digits.length() == 4 && isSsnLastFourDiscovery(discovery);
    }

    /** Tenant policy can disable last-four-only SSN masking without disabling full SSN masking. */
    static boolean isSsnLastFourDiscovery(DiscoveredSensitiveContent discovery) {
        String digits = discovery.matchedText().replaceAll("[^0-9]", "");
        if (digits.length() != 4) {
            return false;
        }
        // Task 0176: "XXX-XX-1234" is an SSN's last four by its mask, whatever context the model gave; the own-label
        // rule then decides it at its place on the page (never dropped for the mask).
        if (com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.ssnMaskedLastFour(discovery.matchedText())) {
            return true;
        }
        String context = discovery.contextText() == null
                ? ""
                : discovery.contextText().toLowerCase(java.util.Locale.ROOT);
        return context.matches("(?s).*\\b(?:ssn|social\\s+security(?:\\s+number)?)\\b.*");
    }

    private List<Finding> createUnlocatedSemanticFindings(List<UnlocatedSemanticFinding> unlocated,
                                                           Document document, List<AiModel> models,
                                                           Map<Integer, PageText> pagesByNumber) {
        List<Finding> findings = new ArrayList<>(unlocated.size());
        for (UnlocatedSemanticFinding candidate : unlocated) {
            Finding finding = Finding.create(
                    document.tenantId(), document.id(), candidate.entityType(),
                    FindingLocation.unlocated(candidate.pageNumber()),
                    Confidence.of(candidate.confidence()),
                    new DetectorSource(candidate.detectorName(), candidate.detectorVersion()),
                    FindingOrigin.of(DetectionPath.TEXT, models));
            // Task 0105: steps 2b failed: the value stands nowhere on the page, exactly or as OCR reads it.
            finding.applyPlacement(com.securedoc.platform.domain.finding.FindingPlacement.forPerson(
                    FindingPlacements.reader(pagesByNumber.get(candidate.pageNumber())),
                    com.securedoc.platform.domain.finding.FindingPlacement.Method.AI_MODEL,
                    com.securedoc.platform.domain.finding.FindingPlacement.How.NONE,
                    com.securedoc.platform.domain.finding.FindingPlacement.NO_PLACE));
            findings.add(finding);
        }
        return findings;
    }

    /** Task 0139: the reason a page goes to a person when the AI could not read it; null when the failure is thrown on. */
    static String aiPagesForAPerson(com.securedoc.platform.application.exception.TechnicalDependencyException failure) {
        return switch (failure.failureCode()) {
            case AI_INVALID_RESPONSE -> "AI_ANSWER_NOT_USABLE";
            case AI_NOT_CONFIGURED -> "AI_NOT_CONFIGURED";
            default -> null;
        };
    }

    /**
     * Owner 14 Dec 08:51: a page check for each page with an identity document's signs, unless the page already has
     * one. Logs the counts and the kinds of sign only.
     */
    private static List<Finding> idPagesForAPerson(Document document, Map<Integer, PageText> pagesByNumber,
                                                   List<Finding> findings) {
        Set<Integer> checked = new java.util.HashSet<>();
        for (Finding f : findings) {
            if (f.entityType() == EntityType.UNREAD_PAGE) checked.add(f.location().pageNumber());
        }
        List<Finding> out = new ArrayList<>();
        Map<IdPages.Sign, Integer> bySign = new java.util.EnumMap<>(IdPages.Sign.class);
        for (Map.Entry<Integer, PageText> page : new java.util.TreeMap<>(pagesByNumber).entrySet()) {
            Set<IdPages.Sign> signs = IdPages.signs(page.getValue() == null ? null : page.getValue().text());
            if (signs.isEmpty()) continue;
            signs.forEach(s -> bySign.merge(s, 1, Integer::sum));
            if (DebugTrace.on()) {
                DebugTrace.record(page.getKey(), "idPage.held", DebugTrace.data("signs", signs.toString(),
                        "reason", IdPages.REASON));
            }
            if (checked.add(page.getKey())) out.add(pageForAPerson(document, page.getKey(), IdPages.REASON, IdPages.DETECTOR));
        }
        if (!bySign.isEmpty()) {
            log.info("ID_PAGES_TO_PERSON document={} pages={} signs={}", document.id(), out.size(), bySign);
        }
        return out;
    }

    /** A page check for each page with text set at a slant, unless the page already has one. Logs the count only. */
    static List<Finding> slantedPagesForAPerson(Document document, Map<Integer, PageText> pagesByNumber,
                                                List<Finding> findings) {
        Set<Integer> checked = new java.util.HashSet<>();
        for (Finding f : findings) {
            if (f.entityType() == EntityType.UNREAD_PAGE) checked.add(f.location().pageNumber());
        }
        List<Finding> out = new ArrayList<>();
        for (Map.Entry<Integer, PageText> page : new java.util.TreeMap<>(pagesByNumber).entrySet()) {
            if (!SlantedPages.slanted(page.getValue())) continue;
            if (DebugTrace.on()) {
                DebugTrace.record(page.getKey(), "slantedPage.held", DebugTrace.data("reason", SlantedPages.REASON));
            }
            if (checked.add(page.getKey())) {
                out.add(pageForAPerson(document, page.getKey(), SlantedPages.REASON, SlantedPages.DETECTOR));
            }
        }
        if (!out.isEmpty()) log.info("SLANTED_PAGES_TO_PERSON document={} pages={}", document.id(), out.size());
        return out;
    }

    /**
     * A page check for each page read with doubtful confidence ({@link DoubtfulReadings}), unless the page already has
     * one; none while the switch is off. Logs the count only.
     */
    static List<Finding> doubtfulReadingsForAPerson(Document document, Map<Integer, PageText> pagesByNumber,
                                                    List<Finding> findings) {
        if (!DoubtfulReadings.on()) return List.of();
        Set<Integer> checked = new java.util.HashSet<>();
        for (Finding f : findings) {
            if (f.entityType() == EntityType.UNREAD_PAGE) checked.add(f.location().pageNumber());
        }
        List<Finding> out = new ArrayList<>();
        for (Map.Entry<Integer, PageText> page : new java.util.TreeMap<>(pagesByNumber).entrySet()) {
            if (!DoubtfulReadings.doubtful(page.getValue())) continue;
            if (DebugTrace.on()) {
                DebugTrace.record(page.getKey(), "doubtfulReading.held", DebugTrace.data("reason", DoubtfulReadings.REASON));
            }
            if (checked.add(page.getKey())) {
                out.add(pageForAPerson(document, page.getKey(), DoubtfulReadings.REASON, DoubtfulReadings.DETECTOR));
            }
        }
        if (!out.isEmpty()) log.info("DOUBTFUL_READINGS_TO_PERSON document={} pages={}", document.id(), out.size());
        return out;
    }

    /** Task 0139: a page the AI did not read, for a person (the same kind of item as a page the vision model missed). */
    /**
     * A page check for each scanned page with ink and no words read ({@link InkWithoutWords}), unless the page already
     * has one.
     */
    static List<Finding> inkWithoutWordsForAPerson(Document document, Map<Integer, PageText> pagesByNumber,
                                                   List<Finding> findings) {
        if (!InkWithoutWords.on()) return List.of();
        Set<Integer> checked = new java.util.HashSet<>();
        for (Finding f : findings) {
            if (f.entityType() == EntityType.UNREAD_PAGE) checked.add(f.location().pageNumber());
        }
        List<Finding> out = new ArrayList<>();
        for (Map.Entry<Integer, PageText> page : new java.util.TreeMap<>(pagesByNumber).entrySet()) {
            if (!InkWithoutWords.held(page.getValue())) continue;
            if (DebugTrace.on()) {
                DebugTrace.record(page.getKey(), "inkWithoutWords.held", DebugTrace.data("reason", InkWithoutWords.REASON));
            }
            if (checked.add(page.getKey())) {
                out.add(pageForAPerson(document, page.getKey(), InkWithoutWords.REASON, InkWithoutWords.DETECTOR));
            }
        }
        if (!out.isEmpty()) log.info("INK_WITHOUT_WORDS_TO_PERSON document={} pages={}", document.id(), out.size());
        return out;
    }

    /**
     * For each sideways line holding a value no finding takes ({@link TurnedDigitLines}; a label counts for the kinds in
     * {@code on}), an item for a person with a box over the whole line. It covers nothing by itself: the person decides.
     * None while the switch is off. Logs the count only.
     */
    static List<Finding> turnedDigitsForAPerson(Document document, Map<Integer, PageText> pagesByNumber,
                                                List<Finding> findings, Set<EntityType> on) {
        if (!TurnedDigitLines.on()) return List.of();
        Map<Integer, List<FindingLocation>> found = new java.util.HashMap<>();
        for (Finding f : findings) {
            found.computeIfAbsent(f.location().pageNumber(), p -> new ArrayList<>()).add(f.location());
        }
        String why = com.securedoc.platform.domain.finding.FindingPlacement.TURNED_DIGITS_UNREAD;
        List<Finding> out = new ArrayList<>();
        for (Map.Entry<Integer, PageText> page : new java.util.TreeMap<>(pagesByNumber).entrySet()) {
            for (TurnedDigitLines.Line line : TurnedDigitLines.unaccounted(page.getValue(),
                    found.getOrDefault(page.getKey(), List.of()), on)) {
                if (DebugTrace.on()) {
                    DebugTrace.record(page.getKey(), "turnedDigits.held", DebugTrace.data("digits", line.digits(),
                            "group", line.group(), "labels", line.labels().toString(), "left", line.left(),
                            "top", line.top(), "width", line.width(), "height", line.height()));
                }
                double left = Math.max(0, line.left()), top = Math.max(0, line.top());
                FindingLocation.BoundingBox box = FindingLocation.BoundingBox.of(left, top,
                        Math.min(line.width(), 1 - left), Math.min(line.height(), 1 - top));
                Finding finding = Finding.create(document.tenantId(), document.id(), EntityType.CUSTOM,
                        FindingLocation.withBounds(page.getKey(), 0, 0, box), Confidence.of(0.0),
                        new DetectorSource(TurnedDigitLines.DETECTOR, why),
                        FindingOrigin.of(DetectionPath.TEXT, List.of()));
                finding.applyPlacement(com.securedoc.platform.domain.finding.FindingPlacement.forPerson(
                        com.securedoc.platform.domain.finding.FindingPlacement.Reader.OCR,
                        com.securedoc.platform.domain.finding.FindingPlacement.Method.CHECK,
                        com.securedoc.platform.domain.finding.FindingPlacement.How.READER_WORDS, why));
                out.add(finding);
            }
        }
        if (!out.isEmpty()) log.info("TURNED_DIGITS_TO_PERSON document={} lines={}", document.id(), out.size());
        return out;
    }

    private static Finding pageForAPerson(Document document, int pageNumber, String why) {
        return pageForAPerson(document, pageNumber, why, "ai-page-check");
    }

    private static Finding pageForAPerson(Document document, int pageNumber, String why, String detector) {
        Finding finding = Finding.create(document.tenantId(), document.id(), EntityType.UNREAD_PAGE,
                FindingLocation.unlocated(pageNumber), Confidence.of(0.0), new DetectorSource(detector, why),
                FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));
        finding.applyPlacement(com.securedoc.platform.domain.finding.FindingPlacement.forPerson(
                com.securedoc.platform.domain.finding.FindingPlacement.Reader.PAGE_CHECK,
                com.securedoc.platform.domain.finding.FindingPlacement.Method.CHECK,
                com.securedoc.platform.domain.finding.FindingPlacement.How.PAGE, why));
        return finding;
    }

    private List<Finding> createOcrSafetyReviewFindings(
            List<OcrSensitiveFieldSafetyPolicy.ReviewSignal> reviewSignals,
            Document document, Map<Integer, PageText> pagesByNumber) {
        List<Finding> findings = new ArrayList<>(reviewSignals.size());
        for (OcrSensitiveFieldSafetyPolicy.ReviewSignal signal : reviewSignals) {
            // Task 0105, steps 2b to 2d: the value's own words, else the field area beside its label; a person checks it.
            FindingPlacements.Placed placed = FindingPlacements.ofUnsureField(pagesByNumber.get(signal.pageNumber()),
                    signal.pageNumber(), signal.valueStart(), signal.valueEnd(), signal.labelStart(), signal.labelEnd(),
                    signal.marks());
            Finding finding = Finding.create(
                    document.tenantId(), document.id(), signal.entityType(),
                    placed.location(),
                    Confidence.of(signal.confidence()),
                    new DetectorSource("ocr-sensitive-field-guard", "1.4.0;unresolved-field"),
                    FindingOrigin.of(DetectionPath.TEXT, List.of()));
            finding.applyPlacement(unreadableDateOfBirthCovered(unreadableDateOfBirth, signal.entityType(), placed));
            // C's review (22:24): logged only where 0377 changed the placement, whatever ofUnsureField gives later.
            if (finding.placement().reason() == null && placed.placement().reason() != null) {
                log.info("OCR_FIELD_COVERED type={} page={} reason={}", signal.entityType(), signal.pageNumber(),
                        com.securedoc.platform.domain.finding.FindingPlacement.UNREADABLE_AFTER_LABEL);
            }
            findings.add(finding);
        }
        return findings;
    }

    /**
     * Task 0377 ({@code securedoc.detection.unreadable-date-of-birth.enabled}, default off; spec DOB-ADR-003; PoC
     * {@code queue/docs/0377-poc}): a date of birth under its clear label that OCR could not read, boxed at the value's own
     * words or at the ink of the field ({@code UNREADABLE_AFTER_LABEL}), is covered at that box without a person. The
     * guessed field area ({@code LABEL_WITHOUT_VALUE}) and a field with no place stay with a person; other kinds as before.
     */
    static com.securedoc.platform.domain.finding.FindingPlacement unreadableDateOfBirthCovered(
            boolean on, EntityType type, FindingPlacements.Placed placed) {
        com.securedoc.platform.domain.finding.FindingPlacement p = placed.placement();
        if (!on || type != EntityType.DATE_OF_BIRTH || !placed.location().hasBoundingBox()
                || !com.securedoc.platform.domain.finding.FindingPlacement.UNREADABLE_AFTER_LABEL.equals(p.reason())) {
            return p;
        }
        return com.securedoc.platform.domain.finding.FindingPlacement.automatic(p.reader(), p.method(), p.how());
    }

    /** Task 0377: see {@link #unreadableDateOfBirthCovered}. */
    private boolean unreadableDateOfBirth;

    public SensitiveDataDetectionService withUnreadableDateOfBirth(boolean on) {
        this.unreadableDateOfBirth = on;
        return this;
    }

    /**
     * Task 0394 ({@code securedoc.detection.cover-margin-trim.enabled}, default off): a cover's glyph margin stops at a
     * word of another row ({@link FindingLocationMapper#marginCut}).
     */
    public SensitiveDataDetectionService withCoverMarginTrim(boolean on) {
        FindingLocationMapper.coverMarginTrim(on);
        return this;
    }

    /** {@code droppedByRule}: task 0163, AI values the own-label rule dropped (neither own label nor valid shape). */
    private record SemanticResolution(List<DetectedEntity> located,
                                      List<UnlocatedSemanticFinding> unlocated, Set<String> matched, int droppedByRule) {
        private SemanticResolution {
            located = List.copyOf(located);
            unlocated = List.copyOf(unlocated);
            matched = Set.copyOf(matched);
        }
    }

    private record UnlocatedSemanticFinding(EntityType entityType, int pageNumber, double confidence,
                                             String detectorName, String detectorVersion) {
    }

    private String trustedContext(String pageText, int[] offsets, String groundedModelContext) {
        if (offsets != null) {
            int radius = 220;
            int start = Math.max(0, offsets[0] - radius);
            int end = Math.min(pageText.length(), offsets[1] + radius);
            String window = pageText.substring(start, end);
            if (groundedModelContext != null && !groundedModelContext.isBlank()
                    && !window.contains(groundedModelContext)) {
                return window + "\n" + groundedModelContext;
            }
            return window;
        }
        // SensitiveContentResponseParser keeps contextText only when it is an exact quote from the
        // declared page and contains matchedText, so it is safe as trusted context for an unlocated
        // repeated value. An empty string intentionally makes context-dependent types fail closed.
        return groundedModelContext == null ? "" : groundedModelContext;
    }

    /** Resolves an AI text discovery against trusted page text; never trusts model X/Y coordinates. */
    private int[] resolveOffsets(String pageText, String matchedText, String contextText) {
        if (contextText != null && !contextText.isBlank()) {
            int contextStart = uniqueIndexOf(pageText, contextText);
            int inside = contextText.indexOf(matchedText);
            if (contextStart >= 0 && inside >= 0) {
                int start = contextStart + inside;
                return new int[]{start, start + matchedText.length()};
            }
        }

        int matchStart = uniqueIndexOf(pageText, matchedText);
        if (matchStart >= 0) {
            return new int[]{matchStart, matchStart + matchedText.length()};
        }
        return null;
    }

    /** Every place of the words, in capitals or not; inside a longer word it is another word. */
    private static List<int[]> wholeWords(String text, String words) {
        List<int[]> places = new ArrayList<>();
        var matcher = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(words),
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE).matcher(text);
        while (matcher.find()) {
            int at = matcher.start();
            int end = matcher.end();
            boolean before = at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1));
            boolean after = end == text.length() || !Character.isLetterOrDigit(text.charAt(end));
            if (before && after) places.add(new int[]{at, end});
        }
        return places;
    }

    /** Returns the index only when the needle occurs exactly once. */
    private int uniqueIndexOf(String text, String needle) {
        int first = text.indexOf(needle);
        if (first < 0) {
            return -1;
        }
        return text.indexOf(needle, first + 1) < 0 ? first : -1;
    }

    /**
     * Merges semantic and deterministic evidence for the same page/type/span. AI-only and
     * deterministic-only findings remain valid. Agreement provides a small confidence boost.
     */
    /** Without the pages: no two readers' characters can be compared, so no unsure value is settled (task 0179). */
    static List<DetectedEntity> mergeEvidence(List<DetectedEntity> semantic,
                                               List<DetectedEntity> deterministic,
                                               Set<EntityType> enabledTypes) {
        return mergeEvidence(semantic, deterministic, enabledTypes, Map.of());
    }

    static List<DetectedEntity> mergeEvidence(List<DetectedEntity> semantic,
                                               List<DetectedEntity> deterministic,
                                               Set<EntityType> enabledTypes,
                                               Map<Integer, PageText> pages) {
        return mergeEvidence(semantic, deterministic, enabledTypes, pages, new ArrayList<>());
    }

    /** As above; each rule's cover kept over an AI-only hold is added to {@code keptCovers}. */
    static List<DetectedEntity> mergeEvidence(List<DetectedEntity> semantic,
                                               List<DetectedEntity> deterministic,
                                               Set<EntityType> enabledTypes,
                                               Map<Integer, PageText> pages,
                                               List<DetectedEntity> keptCovers) {
        List<DetectedEntity> all = new ArrayList<>();
        all.addAll(semantic);
        deterministic.stream()
                .filter(e -> enabledTypes.contains(parseEntityType(e.entityType())))
                .forEach(all::add);

        all.sort(Comparator
                .comparingInt(DetectedEntity::pageNumber)
                .thenComparingInt(DetectedEntity::startOffset)
                .thenComparingInt(DetectedEntity::endOffset));

        // Which entries a rule read, so an AI-only hold can be told from a rule's (a merged entry keeps either's).
        Map<DetectedEntity, Boolean> ruleRead = new java.util.IdentityHashMap<>();
        semantic.forEach(e -> ruleRead.put(e, false));
        deterministic.forEach(e -> ruleRead.put(e, true));
        List<DetectedEntity> merged = new ArrayList<>();
        for (DetectedEntity candidate : all) {
            int existingIndex = findOverlappingSameType(merged, candidate);
            if (existingIndex < 0) {
                merged.add(candidate);
                continue;
            }

            DetectedEntity existing = merged.get(existingIndex);
            boolean independentAgreement = !Objects.equals(existing.detectorName(), candidate.detectorName());
            double confidence = Math.max(existing.confidence(), candidate.confidence());
            if (independentAgreement) {
                confidence = Math.min(1.0, confidence + AGREEMENT_CONFIDENCE_BOOST);
            }

            String sourceName = independentAgreement
                    ? existing.detectorName() + "+" + candidate.detectorName()
                    : existing.detectorName();
            // Task 0163 (audit bug 1, 0160 O21): one reader's two readings of a value stay that reader's, with its
            // marks; the own-label one wins, so a labelled value never loses its label in a merge.
            String version = independentAgreement ? "merged-v1" : ownLabelFirst(existing, candidate);

            // Task 0163 (D1): a reader that sends the value to a person wins (fail closed), with its reason and label.
            DetectedEntity decides = existing.reasonCode() != null || candidate.reasonCode() == null ? existing : candidate;
            // Task 0169 follow-up (design chat 12:58): on a place the rules read as a labelled last four, an SSN the AI
            // proposed there is that last four. Judged as a full SSN it fails the shape check (SHAPE_NOT_VALID), which
            // says nothing against the last four: the rules' cover decides. Any other reason still sends it to a person.
            DetectedEntity lastFour = coveringLastFour(existing, candidate);
            if (lastFour != null) decides = lastFour;
            // Task 0178 (E2): the check's MICR line is the value's label; an AI reading of the same value finds no label
            // on that line (LABEL_NOT_RECOGNISED, STRONG_SHAPE_NO_LABEL), which says nothing against the line's fields.
            if (MicrLine.placed(existing)) decides = existing;
            else if (MicrLine.placed(candidate)) decides = candidate;
            // An AI may add a cover or a reason to look, never take a cover away alone: where a rule covers the place
            // and only the AI would send it to a person, the rule's cover stays and the AI's reason is recorded with it.
            DetectedEntity ruleCover = mergeKeepsCover ? ruleCoverOverAiHold(existing, candidate, ruleRead) : null;
            if (ruleCover != null) {
                DetectedEntity aiHold = ruleCover == existing ? candidate : existing;
                if (DebugTrace.on()) {
                    DebugTrace.record(existing.pageNumber(), "merge.keepsCover", DebugTrace.data(
                            "kind", existing.entityType(), "aiReason", aiHold.reasonCode()));
                }
                decides = ruleCover;
                keptCovers.add(ruleCover);
            }
            // Task 0179 (owner option A, 3 Dec 09:10): an unsure character is settled when two readers read the same
            // value under its own label, with a valid shape: covered.
            String reason = decides.reasonCode();
            if (READERS_AGREE && independentAgreement
                    && readersAgree(existing, candidate, pages.get(existing.pageNumber()), java.time.LocalDate.now(java.time.ZoneOffset.UTC))) {
                reason = null;
                log.info("READERS_AGREE kind={} page={}", existing.entityType(), existing.pageNumber());
            }
            String labelWords = decides.labelWords() != null ? decides.labelWords()
                    : (decides == existing ? candidate : existing).labelWords();
            DetectedEntity joined = new DetectedEntity(
                    existing.entityType(), existing.pageNumber(),
                    Math.min(existing.startOffset(), candidate.startOffset()),
                    Math.max(existing.endOffset(), candidate.endOffset()),
                    confidence, sourceName, version, reason, labelWords);
            ruleRead.put(joined, Boolean.TRUE.equals(ruleRead.get(existing)) || Boolean.TRUE.equals(ruleRead.get(candidate)));
            merged.set(existingIndex, joined);
        }
        return intoMicrValues(merged);
    }

    /** A kept cover of the entity's kind on its page overlaps it: the finding stands where the AI was overruled. */
    static boolean overrules(List<DetectedEntity> keptCovers, DetectedEntity entity) {
        return keptCovers.stream().anyMatch(k -> k.entityType().equals(entity.entityType())
                && k.pageNumber() == entity.pageNumber()
                && k.startOffset() < entity.endOffset() && entity.startOffset() < k.endOffset());
    }

    /** The side a rule covers (no reason to look) when the other side is the AI's alone and sends it to a person. */
    private static DetectedEntity ruleCoverOverAiHold(DetectedEntity a, DetectedEntity b, Map<DetectedEntity, Boolean> ruleRead) {
        if (ruleCovers(a, ruleRead) && aiOnlyHold(b, ruleRead)) return a;
        if (ruleCovers(b, ruleRead) && aiOnlyHold(a, ruleRead)) return b;
        return null;
    }

    private static boolean ruleCovers(DetectedEntity e, Map<DetectedEntity, Boolean> ruleRead) {
        return Boolean.TRUE.equals(ruleRead.get(e)) && e.reasonCode() == null;
    }

    private static boolean aiOnlyHold(DetectedEntity e, Map<DetectedEntity, Boolean> ruleRead) {
        return Boolean.FALSE.equals(ruleRead.get(e)) && e.reasonCode() != null;
    }

    /** A rule's cover is kept where only the AI would send the same place to a person (default off). */
    private static volatile boolean mergeKeepsCover =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.MERGE_KEEPS_COVER_DEFAULT);

    /**
     * Where a rule covers a value and the AI alone holds the same place for a person, the merge keeps the rule's
     * cover ({@code securedoc.detection.merge-keeps-cover.enabled}, default off).
     */
    public SensitiveDataDetectionService withMergeKeepsCover(boolean on) {
        mergeKeepsCover(on);
        return this;
    }

    static void mergeKeepsCover(boolean on) {
        mergeKeepsCover = on;
    }

    /**
     * Task 0178 (item 2): a reading of another kind that lies within a value the MICR line placed is that value (a routing
     * number the AI called an account): it joins the MICR finding, which keeps its kind and place. A reading that reaches
     * past the MICR value stays a finding of its own (fail closed).
     */
    static List<DetectedEntity> intoMicrValues(List<DetectedEntity> merged) {
        List<DetectedEntity> micr = merged.stream().filter(MicrLine::placed).toList();
        if (micr.isEmpty()) return merged;
        List<DetectedEntity> kept = new ArrayList<>(merged.size());
        for (DetectedEntity e : merged) {
            boolean joins = !MicrLine.placed(e) && micr.stream().anyMatch(m -> m.pageNumber() == e.pageNumber()
                    && !m.entityType().equals(e.entityType())
                    && m.startOffset() <= e.startOffset() && e.endOffset() <= m.endOffset());
            if (joins) {
                log.info("PROPOSAL_MERGED path=TEXT kind={} page={} into=MICR", e.entityType(), e.pageNumber());
                continue;
            }
            kept.add(e);
        }
        return kept;
    }

    /**
     * Task 0179: option A as written (design chat 10:30: A1; the shared benchmark proves it). The text AI and the OCR
     * rule reader read the same OCR words: their agreement confirms the label and the shape; the final check re-reads the
     * finished copy and holds anything left readable.
     */
    static final boolean READERS_AGREE = true;

    /**
     * Task 0179: two readings by different readers settle {@code CHARACTERS_UNSURE}: one of them is unsure and the other
     * covers or is unsure too, both name the same kind, each has its own label (label words), and the characters at the
     * two places are the same (separators out, OCR's O, I, l and | read as digits) with a valid shape for the kind. A
     * reading of another reason (a label of something else, two labels, a shape that fails) is never settled.
     */
    static boolean readersAgree(DetectedEntity a, DetectedEntity b, PageText page, java.time.LocalDate today) {
        String unsure = com.securedoc.platform.application.detection.ownlabel.ReasonCode.CHARACTERS_UNSURE.name();
        boolean oneUnsure = unsure.equals(a.reasonCode()) || unsure.equals(b.reasonCode());
        boolean noOther = (a.reasonCode() == null || unsure.equals(a.reasonCode()))
                && (b.reasonCode() == null || unsure.equals(b.reasonCode()));
        if (!oneUnsure || !noOther || page == null || !a.entityType().equals(b.entityType())) return false;
        if (a.labelWords() == null || a.labelWords().isBlank() || b.labelWords() == null || b.labelWords().isBlank()) {
            return false;
        }
        if (!java.util.Collections.disjoint(java.util.Arrays.asList(String.valueOf(a.detectorName()).split("\\+")),
                java.util.Arrays.asList(String.valueOf(b.detectorName()).split("\\+")))) return false;
        String x = agreedCharacters(page.text(), a.startOffset(), a.endOffset());
        String y = agreedCharacters(page.text(), b.startOffset(), b.endOffset());
        if (x == null || y == null || letters(x).isEmpty() || !letters(x).equals(letters(y))) return false;
        EntityType kind;
        try {
            kind = EntityType.valueOf(a.entityType());
        } catch (IllegalArgumentException unknown) {
            return false;
        }
        com.securedoc.platform.application.detection.ownlabel.ValueShape shape =
                com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.shapeOf(kind, x, today);
        return shape == com.securedoc.platform.application.detection.ownlabel.ValueShape.VALID
                || shape == com.securedoc.platform.application.detection.ownlabel.ValueShape.STRONG;
    }

    /** Task 0179: the characters at a place, OCR's O/I/l/| read as digits; two readings agree on its letters and digits. */
    static String agreedCharacters(String text, int start, int end) {
        if (text == null || start < 0 || end > text.length() || start >= end) return null;
        String raw = text.substring(start, end);
        String mapped = LookAlikes.narrow(raw);
        // Separators stay for the shape check (a date, a 3-2-4 SSN); the comparison takes letters and digits only.
        return mapped.strip().replaceAll("\\s+", " ");
    }

    private static String letters(String characters) {
        return characters.replaceAll("[^A-Za-z0-9]", "");
    }

    /**
     * Task 0169 follow-up: of two overlapping SSN readings, the rules' labelled last four that covers, when the other one
     * goes to a person only for its shape as a full SSN; else null.
     */
    private static DetectedEntity coveringLastFour(DetectedEntity a, DetectedEntity b) {
        for (DetectedEntity[] pair : new DetectedEntity[][]{{a, b}, {b, a}}) {
            DetectedEntity rule = pair[0];
            DetectedEntity other = pair[1];
            boolean lastFour = rule.detectorName() != null && java.util.Arrays.asList(rule.detectorName().split("\\+"))
                    .contains(SensitiveDataDetectionPort.SSN_LAST_FOUR_DETECTOR);
            if (lastFour && rule.reasonCode() == null && EntityType.SSN.name().equals(rule.entityType())
                    && com.securedoc.platform.application.detection.ownlabel.ReasonCode.SHAPE_NOT_VALID.name()
                    .equals(other.reasonCode())) {
                return rule;
            }
        }
        return null;
    }

    /** The version of the reading its own label owns, else the first one's. */
    private static String ownLabelFirst(DetectedEntity existing, DetectedEntity candidate) {
        boolean candidateOwn = candidate.detectorVersion() != null && candidate.detectorVersion().contains(OWN_LABEL_MARK);
        boolean existingOwn = existing.detectorVersion() != null && existing.detectorVersion().contains(OWN_LABEL_MARK);
        return candidateOwn && !existingOwn ? candidate.detectorVersion() : existing.detectorVersion();
    }

    /**
     * Task 0047, item 3 (owner, 0044 answers 5): a value found both as an SSN and as an ITIN ("SSN or ITIN:
     * 9NN-NN-NNNN") is one finding, the ITIN: an ITIN finding is only made for a 9NN value in the ITIN groups. The
     * ITIN keeps the union of both spans, so the box never covers less than either. An ITIN finding exists only when
     * the entity has ITIN on, so with ITIN off the SSN stays as it was. Task 0138 (owner 2026-11-30: an ITIN is treated
     * as an SSN, so a 9NN value is an SSN too): the ITIN keeps the higher of the two confidences, so folding never
     * sends to a person a value the SSN rules cover.
     */
    /**
     * Task 0188 (owner 3 Dec 15:25, replaces 0138): every finding, whichever reader made it, whose value is a 9xx number
     * ({@link OwnLabelRule#kindOfValue}) is an ITIN: with ITIN on it becomes one, with ITIN off it is no finding (never
     * covered, never offered to a person as an SSN or another kind).
     */
    static List<DetectedEntity> ninesAreItins(List<DetectedEntity> entities, Map<Integer, PageText> pages,
                                              Set<EntityType> enabledTypes) {
        List<DetectedEntity> out = new ArrayList<>(entities.size());
        for (DetectedEntity e : entities) {
            EntityType type = parseEntityType(e.entityType());
            PageText page = pages.get(e.pageNumber());
            String text = page == null || page.text() == null || e.startOffset() < 0
                    || e.endOffset() > page.text().length() || e.startOffset() >= e.endOffset()
                    ? null : page.text().substring(e.startOffset(), e.endOffset());
            if (type == null || type == EntityType.ITIN || OwnLabelRule.kindOfValue(type, text) != EntityType.ITIN) {
                out.add(e);
                continue;
            }
            log.info("NINE_HUNDREDS_ARE_ITINS kind={} page={} itinOn={}", type, e.pageNumber(),
                    enabledTypes.contains(EntityType.ITIN));
            if (!enabledTypes.contains(EntityType.ITIN)) continue;
            out.add(new DetectedEntity(EntityType.ITIN.name(), e.pageNumber(), e.startOffset(), e.endOffset(),
                    e.confidence(), e.detectorName(), e.detectorVersion(), e.reasonCode(), e.labelWords()));
        }
        return out;
    }

    /**
     * A value held for a person because the label of something else claims it ({@code OTHER_LABEL_CLAIMS}: a driver's
     * licence number with a routing number's check digit, under "Driver License") is not
     * offered when a finding of another kind covers the same place without a person: that kind's own label already
     * decided it, and the value stays covered. "Covers" is the same test as the cover itself ({@link
     * #coversWithoutAPerson}), so a covering finding with no box, of a kind a person always decides, or under a review
     * mode that covers nothing on its own keeps the hold. Codes only in the log.
     */
    static List<DetectedEntity> notAnotherKindWhereCovered(List<DetectedEntity> entities, TenantRedactionPolicy policy,
                                                           Map<Integer, PageText> pages) {
        List<DetectedEntity> out = new ArrayList<>(entities.size());
        for (DetectedEntity e : entities) {
            boolean redundant = ReasonCode.OTHER_LABEL_CLAIMS.name().equals(e.reasonCode())
                    && entities.stream().anyMatch(c -> c != e && covers(c, policy, pages)
                    && !c.entityType().equals(e.entityType()) && c.pageNumber() == e.pageNumber()
                    && c.startOffset() <= e.startOffset() && e.endOffset() <= c.endOffset());
            if (redundant) {
                log.info("OTHER_KIND_HOLD_DROPPED kind={} page={} reason=COVERED_AS_ITS_LABELS_KIND", e.entityType(),
                        e.pageNumber());
                continue;
            }
            out.add(e);
        }
        return out;
    }

    private static boolean covers(DetectedEntity e, TenantRedactionPolicy policy, Map<Integer, PageText> pages) {
        PageText page = pages.get(e.pageNumber());
        boolean hasBox = page != null && FindingLocationMapper.resolveBoundingBox(page, e.startOffset(), e.endOffset(),
                e.detectorName()).isPresent();
        return coversWithoutAPerson(parseEntityType(e.entityType()), hasBox, e.reasonCode() != null, policy);
    }

    private List<DetectedEntity> itinWinsOverSsn(List<DetectedEntity> entities) {
        List<DetectedEntity> itins = new ArrayList<>();
        for (DetectedEntity e : entities) {
            if (parseEntityType(e.entityType()) == EntityType.ITIN) itins.add(e);
        }
        if (itins.isEmpty()) return entities;
        java.util.Map<DetectedEntity, int[]> itinSpans = new java.util.IdentityHashMap<>();
        java.util.Map<DetectedEntity, Double> itinConfidence = new java.util.IdentityHashMap<>();
        java.util.Set<DetectedEntity> foldedSsns = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (DetectedEntity ssn : entities) {
            if (parseEntityType(ssn.entityType()) != EntityType.SSN) continue;
            for (DetectedEntity itin : itins) {
                if (itin.pageNumber() != ssn.pageNumber()
                        || itin.startOffset() >= ssn.endOffset() || ssn.startOffset() >= itin.endOffset()) continue;
                int[] span = itinSpans.computeIfAbsent(itin, i -> new int[]{i.startOffset(), i.endOffset()});
                span[0] = Math.min(span[0], ssn.startOffset());
                span[1] = Math.max(span[1], ssn.endOffset());
                itinConfidence.merge(itin, Math.max(itin.confidence(), ssn.confidence()), Math::max);
                foldedSsns.add(ssn);
                break;
            }
        }
        if (foldedSsns.isEmpty()) return entities;
        List<DetectedEntity> result = new ArrayList<>();
        for (DetectedEntity e : entities) {
            if (foldedSsns.contains(e)) continue;
            int[] span = itinSpans.get(e);
            result.add(span == null ? e : new DetectedEntity(e.entityType(), e.pageNumber(), span[0], span[1],
                    itinConfidence.get(e), e.detectorName(), e.detectorVersion(), e.reasonCode(), e.labelWords()));
        }
        return result;
    }

    private static int findOverlappingSameType(List<DetectedEntity> entities, DetectedEntity candidate) {
        EntityType candidateType = parseEntityType(candidate.entityType());
        for (int i = 0; i < entities.size(); i++) {
            DetectedEntity existing = entities.get(i);
            if (existing.pageNumber() != candidate.pageNumber()) {
                continue;
            }
            if (parseEntityType(existing.entityType()) != candidateType) {
                continue;
            }
            boolean overlaps = existing.startOffset() < candidate.endOffset()
                    && candidate.startOffset() < existing.endOffset();
            if (overlaps) {
                return i;
            }
        }
        return -1;
    }

    private List<Finding> createFindings(DetectionOutput output, Document document,
                                         Map<Integer, PageText> pagesByNumber,
                                         Set<EntityType> enabledTypes, Set<String> aiNames,
                                         List<AiModel> models, Set<String> matched,
                                         Set<DetectedEntity> businessHolds, Set<EntityType> aiAsked,
                                         boolean aiNotRead, List<DetectedEntity> keptCovers) {
        List<Finding> findings = new ArrayList<>();
        // Task 0131: per OCR page, the values bound to their own label on their row (OcrLabelBinding).
        Map<Integer, List<DetectedEntity>> labelled = new HashMap<>();
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        for (DetectedEntity entity : output.entities()) {
            EntityType entityType = parseEntityType(entity.entityType());
            if (!enabledTypes.contains(entityType)) {
                continue;
            }

            FindingLocation location = FindingLocation.textOnly(
                    entity.pageNumber(), entity.startOffset(), entity.endOffset());
            PageText page = pagesByNumber.get(entity.pageNumber());
            if (page != null) {
                var box = FindingLocationMapper.resolveBoundingBox(
                        page, entity.startOffset(), entity.endOffset(), entity.detectorName());
                if (box.isPresent()) {
                    location = FindingLocation.withBounds(
                            entity.pageNumber(), entity.startOffset(), entity.endOffset(), box.get());
                }
            }

            double effectiveConfidence = entity.confidence();
            if (page != null && page.source() == ExtractionSource.OCR) {
                // OCR recognition quality is trusted evidence about whether the located glyphs
                // actually represent the text the AI/deterministic layer analyzed. Low OCR
                // confidence must be able to force focused review instead of irreversible redaction.
                // Task 0131 (item 4): a value bound to its own label in a valid format keeps its score: word
                // confidence alone sinks correct, labelled values on noisy scans. Unlabelled values are still lowered.
                List<DetectedEntity> bound = labelled.computeIfAbsent(entity.pageNumber(),
                        p -> OcrLabelBinding.find(page, enabledTypes, today));
                if (!OcrLabelBinding.bound(bound, entityType, entity.startOffset(), entity.endOffset())) {
                    double locationConfidence = FindingLocationMapper.resolveSpanConfidence(
                                    page, entity.startOffset(), entity.endOffset())
                            .orElse(page.sourceConfidence());
                    effectiveConfidence = Math.min(effectiveConfidence, locationConfidence);
                }
            }

            boolean byModel = aiNames.stream().anyMatch(entity.detectorName()::contains);
            Finding finding = Finding.create(
                    document.tenantId(), document.id(), entityType, location,
                    Confidence.of(effectiveConfidence),
                    new DetectorSource(entity.detectorName(), entity.detectorVersion()),
                    FindingOrigin.of(DetectionPath.TEXT, byModel ? models : List.of()));
            // Task 0105: what read it, how it was found and how it was placed.
            // Task 0163 (D1): the own-label rule's decision (no reason: covered; a reason: a person decides).
            finding.applyPlacement(FindingPlacements.ofText(page, entity.startOffset(), entity.endOffset(), byModel,
                    location.hasBoundingBox(), matched.contains(placeKey(entity.pageNumber(), entity.startOffset(),
                            entity.endOffset()))).decided(entity.reasonCode(), entity.labelWords()));
            if (otherLabelBeatsShape && valueFingerprints != null && page != null
                    && CaseBusinessNumbers.KINDS.contains(entityType)) {
                finding.applyValueFingerprint(CaseBusinessNumbers.fingerprint(valueFingerprints, document.tenantId(),
                        page.text(), entity.startOffset(), entity.endOffset(), businessHolds.contains(entity)));
            }
            if (evidenceRecord) {
                // A rule's cover kept over the AI's hold records the AI as disagreeing, not agreeing.
                boolean aiOverruled = overrules(keptCovers, entity);
                finding.applyEvidence(EvidenceOf.text(evidenceKinds(), new EvidenceOf.Known(entityType.name(), page,
                        entity.startOffset(), entity.endOffset(), finding.placement(), entity.detectorVersion(),
                        byModel && !aiOverruled, aiAsked.contains(entityType) || aiOverruled, aiNotRead,
                        businessHolds.contains(entity)), today));
            }
            repeatFingerprint(finding, document, page, entity.startOffset(), entity.endOffset());
            findings.add(finding);
            if (DebugTrace.on()) traceFinding(entity, page, location, effectiveConfidence);
        }
        return findings;
    }

    /**
     * Task 0317: the values of the data-only kinds this entity has on (kinds-list switch on only), found by their shape
     * after their own label ({@link com.securedoc.platform.application.detection.kinds.ListKindFinder}). Each is a CUSTOM
     * finding carrying its kind's key; covered, or held for a person when its proof failed or it has no place.
     */
    List<Finding> listKindFindings(Document document, Map<Integer, PageText> pagesByNumber) {
        if (listKinds == null) return List.of();
        Set<String> on = listKindSettings.enabled(document.tenantId());
        if (on.isEmpty()) return List.of();
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        List<Finding> findings = new ArrayList<>();
        for (PageText page : pagesByNumber.values()) {
            for (var hit : com.securedoc.platform.application.detection.kinds.ListKindFinder.find(listKinds, on,
                    listKindLabels, page.text(), today)) {
                FindingLocation location = FindingLocation.textOnly(page.pageNumber(), hit.start(), hit.end());
                var box = FindingLocationMapper.resolveBoundingBox(page, hit.start(), hit.end(), LIST_KIND_DETECTOR);
                if (box.isPresent()) {
                    location = FindingLocation.withBounds(page.pageNumber(), hit.start(), hit.end(), box.get());
                }
                Finding finding = Finding.create(document.tenantId(), document.id(), EntityType.CUSTOM, location,
                        Confidence.of(LIST_KIND_CONFIDENCE), new DetectorSource(LIST_KIND_DETECTOR, listKinds.version()),
                        FindingOrigin.of(DetectionPath.TEXT, List.of()));
                finding.applyKindKey(hit.kindKey());
                if (evidenceRecord) {
                    finding.applyEvidence(EvidenceOf.text(listKinds, new EvidenceOf.Known(hit.kindKey(), page,
                            hit.start(), hit.end(), finding.placement(), null, false, false, false, false), today));
                }
                repeatFingerprint(finding, document, page, hit.start(), hit.end());
                finding.applyPlacement(FindingPlacements.ofText(page, hit.start(), hit.end(), false,
                        location.hasBoundingBox(), false).decided(
                        hit.proofFailed() ? com.securedoc.platform.domain.finding.FindingPlacement.KIND_UNSURE : null,
                        hit.labelWords()));
                findings.add(finding);
            }
        }
        return findings;
    }

    private Map<Integer, PageText> extractPagePositions(Document document,
                                                        com.securedoc.platform.domain.identity.TenantId tenantId,
                                                        Set<Integer> onlyPages) {
        Artifact originalArtifact = original(document, tenantId);

        Map<Integer, PageText> byNumber = new LinkedHashMap<>();
        try (InputStream stream = storagePort.retrieve(originalArtifact.storageReference())) {
            // Task 0064: a page the text reader cannot read is routed to vision and fails nothing here.
            TextExtractionOutput output = vision != null
                    ? textExtractionPort.extractReadable(stream, "application/pdf", onlyPages)
                    : onlyPages == null
                    ? textExtractionPort.extract(stream, "application/pdf")
                    : textExtractionPort.extractPages(stream, "application/pdf", onlyPages);
            output.pages().stream()
                    .sorted(Comparator.comparingInt(PageText::pageNumber))
                    .forEach(page -> byNumber.put(page.pageNumber(), page));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to extract positional page data", e);
        }
        return byNumber;
    }

    private Artifact original(Document document, com.securedoc.platform.domain.identity.TenantId tenantId) {
        return artifactRepository
                .findByDocumentIdAndTenantId(document.id(), tenantId)
                .stream()
                .filter(a -> a.artifactType() == ArtifactType.ORIGINAL && a.isAvailable())
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Original artifact for document",
                        document.id().toString()));
    }

    private static EntityType parseEntityType(String type) {
        if (type == null) {
            return EntityType.CUSTOM;
        }
        String normalized = type.trim().toUpperCase();
        if ("CREDIT_CARD".equals(normalized)) {
            return EntityType.CREDIT_CARD_NUMBER;
        }
        try {
            return EntityType.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            return EntityType.CUSTOM;
        }
    }

    private List<PageInput> buildDeterministicInputs(Map<Integer, PageText> pagesByNumber) {
        List<PageInput> inputs = new ArrayList<>(pagesByNumber.size());
        pagesByNumber.values().forEach(page -> inputs.add(new PageInput(page.pageNumber(), page.text(), page.spans())));
        if (inputs.isEmpty()) {
            inputs.add(new PageInput(1, ""));
        }
        return inputs;
    }

    private List<SensitiveContentAnalysisPort.PageContent> buildSemanticInputs(Map<Integer, PageText> pagesByNumber) {
        List<SensitiveContentAnalysisPort.PageContent> inputs = new ArrayList<>(pagesByNumber.size());
        pagesByNumber.values().forEach(page -> inputs.add(
                new SensitiveContentAnalysisPort.PageContent(page.pageNumber(), page.text())));
        if (inputs.isEmpty()) {
            inputs.add(new SensitiveContentAnalysisPort.PageContent(1, ""));
        }
        return inputs;
    }

    private Map<String, List<Integer>> buildFindingPagesByType(List<Finding> findings) {
        Map<String, java.util.TreeSet<Integer>> pages = new java.util.TreeMap<>();
        for (Finding finding : findings) {
            pages.computeIfAbsent(finding.entityType().name(), ignored -> new java.util.TreeSet<>())
                    .add(finding.location().pageNumber());
        }
        Map<String, List<Integer>> result = new java.util.LinkedHashMap<>();
        pages.forEach((type, pageNumbers) -> result.put(type, List.copyOf(pageNumbers)));
        return result;
    }

    private long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000L;
    }

    private Map<String, Integer> buildFindingsByType(List<Finding> findings) {
        Map<String, Integer> map = new HashMap<>();
        for (Finding finding : findings) {
            map.merge(finding.entityType().name(), 1, Integer::sum);
        }
        return map;
    }

    private Map<String, Integer> buildDiscoveryCounts(List<DiscoveredSensitiveContent> discoveries) {
        Map<String, Integer> map = new java.util.TreeMap<>();
        for (DiscoveredSensitiveContent discovery : discoveries) {
            map.merge(parseEntityType(discovery.entityType()).name(), 1, Integer::sum);
        }
        return map;
    }

    private Map<String, Integer> buildDetectedEntityCounts(List<DetectedEntity> entities) {
        Map<String, Integer> map = new java.util.TreeMap<>();
        for (DetectedEntity entity : entities) {
            map.merge(parseEntityType(entity.entityType()).name(), 1, Integer::sum);
        }
        return map;
    }

    private Map<String, Integer> buildDetectedEntityPageTypeCounts(List<DetectedEntity> entities,
                                                                    Set<EntityType> enabledTypes) {
        Map<String, Integer> map = new java.util.TreeMap<>();
        for (DetectedEntity entity : entities) {
            EntityType type = parseEntityType(entity.entityType());
            if (!enabledTypes.contains(type)) {
                continue;
            }
            map.merge("p" + entity.pageNumber() + ":" + type.name(), 1, Integer::sum);
        }
        return map;
    }

    private Map<String, Integer> buildFindingPageTypeCounts(List<Finding> findings) {
        Map<String, Integer> map = new java.util.TreeMap<>();
        for (Finding finding : findings) {
            map.merge("p" + finding.location().pageNumber() + ":" + finding.entityType().name(),
                    1, Integer::sum);
        }
        return map;
    }

    private void handleFailure(DetectSensitiveDataCommand command, CorrelationId correlationId, Throwable failure) {
        String safeReason = TechnicalFailureClassifier.safeAuditDetail(
                failure, FailureReasonSanitizer.sensitiveDataDetectionFailed());
        bestEffort("DOCUMENT_MARKED_FAILED", command, () ->
                documentRepository.findByIdAndTenantId(command.documentId(), command.tenantId())
                        .ifPresent(doc -> {
                            doc.fail();
                            documentRepository.save(doc);
                        }));
        bestEffort("DETECTION_FAILED_EVENT", command, () ->
                eventPublisher.publish(DocumentDetectionFailedEvent.of(
                        command.documentId(), command.packageId(), command.tenantId(),
                        safeReason, correlationId)));
        bestEffort("AUDIT_NOT_WRITTEN", command, () ->
                auditService.recordFailure(
                        command.tenantId(), SYSTEM_ACTOR,
                        AuditAction.DOCUMENT_PROCESSING_FAILED,
                        "Document", command.documentId().toString(), command.packageId(), correlationId, safeReason));
    }

    /**
     * P1-B audit sweep, must 3: the steps after a detection failure stay best effort (the failure itself is already
     * being handled), but a step that fails is never silent: IT sees which step, for which document, and the kind of
     * failure (its class only; a message can hold page text).
     */
    static void bestEffort(String step, DetectSensitiveDataCommand command, Runnable work) {
        try {
            work.run();
        } catch (Exception failed) {
            log.error("DETECTION_FAILURE_STEP_FAILED step={} document={} package={} tenant={} type={}", step,
                    command.documentId(), command.packageId(), command.tenantId(), failed.getClass().getSimpleName());
        }
    }
}
