package com.securedoc.platform.api.config.roles;

import com.securedoc.platform.api.config.AiRuntimeProperties;
import com.securedoc.platform.api.config.roles.ClerkConfig;
import com.securedoc.platform.application.port.in.RedactDocumentUseCase;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.AuditQueryPort;
import com.securedoc.platform.application.port.out.ChecksumPort;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.DomainEventPublisher;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.PdfRedactionPort;
import com.securedoc.platform.application.port.out.RedactionVerificationPort;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.redaction.service.DocumentRedactionService;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.identity.TenantId;
import java.time.Duration;
import org.springframework.context.annotation.Bean;

/**
 * Task C3 (design chat 11 Dec 19:48): the manager's wiring, moved from ApplicationServiceConfig unchanged: the redaction
 * service and its final checks (the final pattern check with the vision model, the before-review readings 0316, the
 * machine-readable zone 0323 and 0327b, the turned-line copies 0328).
 *
 * <p>Business name (owner 12 Dec 15:44): <b>the manager, the second check</b>. Its checklist (burn check, re-read,
 * patterns) is always on. Its vision mode is <b>"Full read"</b> today (every page re-read); <b>"Flagged items"</b>
 * (only the spots the clerk hands over, with its question) is to come, as an internal setting, never a customer's.
 */
@org.springframework.context.annotation.Configuration
public class ManagerConfig {

    // --- Redaction service ---

    @Bean
    public RedactDocumentUseCase redactDocumentUseCase(
            DocumentRepository documentRepository,
            PackageRepository packageRepository,
            ArtifactRepository artifactRepository,
            FindingRepository findingRepository,
            StoragePort storagePort,
            PdfRedactionPort pdfRedactionPort,
            RedactionVerificationPort redactionVerificationPort,
            ChecksumPort checksumPort,
            DomainEventPublisher eventPublisher,
            AuditService auditService,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            TextExtractionPort textExtractionPort,
            com.securedoc.platform.application.licensing.UsageMeter usageMeter,
            com.securedoc.platform.api.licensing.PlatformLicence licence,
            SensitiveContentAnalysisPort semanticAnalysisPort,
            com.securedoc.platform.application.port.out.PageImagePort pageImagePort,
            SensitiveDataDetectionPort detectionPort,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.base-url:}") String visionUrl,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.model:}") String visionModel,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.timeout-seconds:180}") int visionTimeoutSeconds,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.max-output-tokens:4096}") int visionMaxOutputTokens,
            AiRuntimeProperties ai,
            com.securedoc.platform.application.port.out.PageRouteRepository pageRouteRepository,
            com.securedoc.platform.application.port.out.AuditQueryPort auditQueryPort,
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.READING_ENGINE_VALUE) String readingEngine,
            com.securedoc.platform.application.casefields.CaseFieldService caseFields,
            org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.application.port.out.RoutingRuleRepository>
                    routingRules,
            // W10 cause 1: the final check lets business references go as detection does (the same setting).
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.OTHER_LABEL_BEATS_SHAPE_VALUE)
            boolean otherLabelBeatsShape,
            // W10 (ssn-named-kind-quote; design chat 16:41): the final check lets a released value go at its own place.
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.SSN_NAMED_KIND_QUOTE_VALUE)
            boolean ssnNamedKindQuote,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.EVIDENCE_RECORD_VALUE) boolean evidenceRecord,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.BEFORE_REVIEW_READING_VALUE) boolean beforeReviewReading,
            org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.application.port.out.BeforeReviewReadings>
                    beforeReviewReadings,
            // Owner guardrail 14 Dec 15:52: after review, every picture page is read again before keeping (default on).
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_EVERY_PAGE_VALUE)
            boolean finalCheckEveryPage,
            // Label words under a cover still name the value below them in the final check (default off).
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_LABELS_UNDER_COVERS_VALUE)
            boolean finalCheckLabelsUnderCovers,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.MRZ_HOLD_BOX_VALUE) boolean mrzHoldBox,
            // Task 0327b: the same setting and default as detection's (MrzCheckSetting); was its own copy, default off.
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.detection.ownlabel.MrzCheckSetting.VALUE) boolean mrzCheck,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.detection.ownlabel.MrzCheckSetting.OCR_TOLERANT_VALUE)
            boolean mrzOcrTolerant,
            // Task 0390: the zone's number field is the zone's own position unless a cover holds it (default off).
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.ZONE_ROW_GUARD_VALUE) boolean zoneRowGuard,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.TURNED_LINE_COPIES_VALUE) boolean turnedLineCopies,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.SAME_PAGE_COPIES_VALUE) boolean samePageCopies,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.TURNED_CARD_COVERS_VALUE) boolean turnedCardCovers,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.VISION_OTHER_NAMES_VALUE) boolean visionOtherNames,
            com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties tesseract,
            // Task 0338 (owner 12 Dec 11:25): test runs only; honoured only under a licence for tests.
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_VISION_VALUE) boolean finalCheckVision) {
        // Task 0338: with the property false and a licence for tests, the finished file is not read by the vision model
        // (asked at each check, so a licence changed while running counts). Any other licence: read as always.
        java.util.function.BooleanSupplier finalCheckVisionOff = finalCheckVisionOff(finalCheckVision, licence::testEnvironment);
        if (!finalCheckVision) {
            org.slf4j.LoggerFactory.getLogger(ManagerConfig.class).warn(
                    "FINAL_CHECK_VISION_OFF_FOR_TESTS property={} honouredOnlyUnderALicenceForTests=true",
                    com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_VISION);
        }
        // Task 0083: the second check's vision prompt, for a finished file. Not a bean: Find must never get it.
        com.securedoc.platform.ai.analysis.VisionModelAdapter finishedFileVision =
                new com.securedoc.platform.ai.analysis.VisionModelAdapter(ClerkConfig.visionLink(visionUrl, ai), visionModel,
                        ai.getApiKey(), Duration.ofSeconds(Math.max(1, visionTimeoutSeconds)), ai.isPinEnabled(),
                        com.securedoc.platform.ai.analysis.VisionModelAdapter.SECOND_CHECK_VERSION)
                .withReasoningEffort(ai.getReasoningEffort()).withMaxOutputTokens(visionMaxOutputTokens)
                .withOtherNames(visionOtherNames);
        // Task 0147 (D14, D15): the case's own field values (a Sensitive field's value is never opened here, as in
        // detection); task 0165: for the final check and the second check alike.
        java.util.function.BiFunction<com.securedoc.platform.domain.identity.TenantId,
                com.securedoc.platform.domain.identity.DocumentId, java.util.Set<String>> caseOwnValues =
                (tenantId, documentId) -> documentRepository
                        .findByIdAndTenantId(documentId, tenantId)
                        .flatMap(document -> packageRepository.findByIdAndTenantId(document.packageId(), tenantId))
                        .flatMap(com.securedoc.platform.domain.document.DocumentPackage::businessRecordId)
                        .map(record -> caseFields.get(record, tenantId).values().stream()
                                .filter(value -> !value.sensitive())
                                .map(com.securedoc.platform.application.casefields.CaseFieldSnapshot.Value::value)
                                .filter(java.util.Objects::nonNull)
                                .map(com.securedoc.platform.application.detection.service.CaseOwnValues::normalized)
                                .filter(value -> value.length() >= 4)
                                .collect(java.util.stream.Collectors.toSet()))
                        .orElse(java.util.Set.of());
        // Task 0044: the entity policy (searchable redacted pages) and the same text extraction as the detection.
        return new DocumentRedactionService(
                documentRepository, packageRepository, artifactRepository,
                findingRepository, storagePort, pdfRedactionPort, redactionVerificationPort, checksumPort,
                eventPublisher, auditService, tenantRedactionPolicyRepository, textExtractionPort)
                .withUsageMeter(usageMeter).withNonProductionMark(licence::testEnvironment)
                // Task 0343a: under a licence for tests the mark is stamped last, after every check, and checked.
                .withTestMark(new com.securedoc.platform.infrastructure.redaction.PdfBoxTestMark())
                // Task 0099: the pattern rules search the finished file again, for every entity. Task 0103: and the
                // vision model reads the pages that were pictures in the original.
                .withFinalCheck(new com.securedoc.platform.application.secondcheck.FinalPatternCheck(
                        textExtractionPort, detectionPort).withVision(pageRouteRepository, pageImagePort,
                        finishedFileVision)
                        // Task 0147 (D14, D15): the case's own field values are never a value left behind.
                        .withOwnCaseValues(caseOwnValues)
                        .withOtherLabelBeatsShape(otherLabelBeatsShape)
                        .withNamedKindRelease(ssnNamedKindQuote)
                        // Owner guardrail 14 Dec 15:52: the pages a person finished are read again before keeping.
                        .withEveryPage(finalCheckEveryPage)
                        .withLabelsUnderCovers(finalCheckLabelsUnderCovers)
                        .withMrzHoldBox(mrzHoldBox)
                        .withVisionOffForTests(finalCheckVisionOff)
                        // Every page's barcodes are decoded; one holding a value of an on kind holds its page. A
                        // page that can't be decoded is held where it has an ID kind finding, and the entity's own
                        // routing markers are never held.
                        .withBarcodeCheck((tenant, document) -> findingRepository
                                        .findByDocumentIdAndTenantId(document, tenant).stream()
                                        .filter(f -> f.entityType() == com.securedoc.platform.domain.finding.EntityType.DRIVERS_LICENSE_NUMBER
                                                || f.entityType() == com.securedoc.platform.domain.finding.EntityType.PASSPORT_NUMBER
                                                || f.entityType() == com.securedoc.platform.domain.finding.EntityType.NATIONAL_ID_NUMBER)
                                        .map(f -> f.location().pageNumber())
                                        .collect(java.util.stream.Collectors.toSet()),
                                tenant -> {
                                    var rules = routingRules.getIfAvailable();
                                    return rules == null ? java.util.Set.of() : rules.findByTenantId(tenant).stream()
                                            .map(com.securedoc.platform.domain.routing.RoutingRule::markerValue)
                                            .filter(java.util.Objects::nonNull)
                                            .collect(java.util.stream.Collectors.toSet());
                                })
                        // Task 0228 (2): a vision item the standard reading has nowhere is placed on the platform's
                        // other reading of the finished page; its holds and rules stay the standard reading's.
                        .withPlatformReading(com.securedoc.platform.application.reading.ReadingEngine.of(readingEngine)))
                // Task 0083: the same models, each with the second check's own prompt.
                .withSecondCheck(new com.securedoc.platform.application.secondcheck.SecondCheck(textExtractionPort,
                        semanticAnalysisPort, pageImagePort, finishedFileVision)
                        // Task 0165 (0160 F46): on its text path too.
                        .withOwnCaseValues(caseOwnValues)
                        .withVisionOffForTests(finalCheckVisionOff))
                // Task 0119: the pages a person finished in Review are read from the audit trail.
                .withPersonDecisions(auditQueryPort)
                // Task 0228: the covered values are read with the reading Find used (logged once by the staged worker).
                .withFindReading(com.securedoc.platform.application.reading.ReadingEngine.of(readingEngine))
                // Task 0318: the page checks and values left behind carry their evidence record.
                .withEvidenceRecord(evidenceRecord)
                // Task 0316 (LV-077): one Review stop; pages read clean before review and unchanged are not read again.
                .withBeforeReviewReadings(beforeReviewReading ? beforeReviewReadings.getIfAvailable() : null)
                // Owner guardrail 14 Dec 15:52: and with it on, the pages read clean before review are read again too.
                .withFinalCheckEveryPage(finalCheckEveryPage)
                // Task 0323: a cover in a confirmed machine-readable zone carries the zone's known lines (zone check on).
                .withMrzZone(mrzCheck, mrzOcrTolerant)
                .withZoneRowGuard(zoneRowGuard)
                // Task 0328 (R1/R3): a turned copy of a covered value, read as the final check reads, is covered too.
                .withTurnedLines(turnedLineCopies
                        ? new com.securedoc.platform.infrastructure.redaction.TesseractTurnedLines(tesseract) : null)
                // Task 0395 (group A): an exact copy of a covered value on its page, read as the check reads, too.
                .withSamePageCopies(samePageCopies)
                // T37: a card cover along a sloping line is turned with it.
                .withTurnedCardCovers(turnedCardCovers);
    }

    /** Task 0338: off only while the property is false and the licence is one for tests, asked at each check. */
    public static java.util.function.BooleanSupplier finalCheckVisionOff(boolean property,
                                                                         java.util.function.BooleanSupplier licenceForTests) {
        return () -> !property && licenceForTests.getAsBoolean();
    }
}
