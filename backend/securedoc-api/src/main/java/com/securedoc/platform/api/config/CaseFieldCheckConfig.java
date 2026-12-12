package com.securedoc.platform.api.config;

import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.casefields.CaseFieldSettings;
import com.securedoc.platform.application.casefields.check.CaseDocumentTexts;
import com.securedoc.platform.application.casefields.check.CaseFieldCheckDecisions;
import com.securedoc.platform.application.casefields.check.CaseFieldCheckPages;
import com.securedoc.platform.application.casefields.check.CaseFieldCheckService;
import com.securedoc.platform.application.intake.batch.CaseBatchIntake;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.CaseBatchStore;
import com.securedoc.platform.application.port.out.CaseFieldCheckStore;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.ReviewPageRenderPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.service.AuditService;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import java.time.Clock;

/** Task 0107: the case-field check before export. */
@Configuration
public class CaseFieldCheckConfig {

    @Bean
    public CaseFieldCheckService caseFieldCheckService(CaseFieldService fields, CaseFieldSettings settings,
                                                       DocumentRepository documents, ArtifactRepository artifacts,
                                                       StoragePort storage, CaseBatchStore batches,
                                                       CaseFieldCheckStore store, AuditService audit,
                                                       com.securedoc.platform.application.port.out.PageRouteRepository pageRoutes,
                                                       com.securedoc.platform.application.port.out.TextExtractionPort extraction,
                                                       @org.springframework.beans.factory.annotation.Value("${securedoc.casefields.either-reader:true}") boolean eitherReader,
                                                       @org.springframework.beans.factory.annotation.Value("${securedoc.casefields.name-comparison:false}")
                                                       boolean nameComparison) {
        // Task 0156: each page's reading (typed text or OCR) decides how strictly it is compared.
        // Task 0264: a value only scans show is read again by both readers when a person opens the check.
        // Task 0268 part 6: the owner's name rules, behind an internal switch (off: names as before).
        // Task 0269a: one page reading shared by both; the either-reader rule behind its internal switch (on by default).
        var readings = new com.securedoc.platform.application.casefields.check.CaseFieldPageReadings(artifacts, storage, extraction);
        CaseFieldCheckService service = new CaseFieldCheckService(fields, settings, documents,
                new CaseDocumentTexts(artifacts, storage), batches, store, audit, Clock.systemUTC()).withPageRoutes(pageRoutes)
                .withNameComparison(nameComparison)
                .withReadersAgree(new com.securedoc.platform.application.casefields.check.CaseFieldReadersAgree(readings));
        LoggerFactory.getLogger(CaseFieldCheckConfig.class).info("CASE_FIELD_CHECK_EITHER_READER_SETTING enabled={}", eitherReader);
        return eitherReader ? service.withEitherReader(readings) : service;
    }

    @Bean
    public CaseFieldCheckDecisions caseFieldCheckDecisions(CaseFieldCheckService checks, CaseFieldCheckStore store,
                                                           CaseFieldService fields, CaseBatchStore batchStore,
                                                           CaseBatchIntake batches, PackageRepository packages,
                                                           FindingRepository findings, ArtifactRepository artifacts,
                                                           StoragePort storage, ErasurePort erasure,
                                                           @Lazy PackageProcessingDispatcher dispatcher, AuditService audit,
                                                           com.securedoc.platform.application.lifecycle.service.PackageLifecycleService lifecycle,
                                                           com.securedoc.platform.application.review.service.ReviewDecidedFootprint footprint) {
        return new CaseFieldCheckDecisions(checks, store, fields, batchStore, batches, packages, findings, artifacts,
                storage, erasure, dispatcher, audit, Clock.systemUTC()).withCancelledCases(lifecycle::recordCancelled)
                .withFootprint(footprint); // task 0311, in the decision's transaction
    }

    @Bean
    public CaseFieldCheckPages caseFieldCheckPages(CaseFieldCheckService checks, DocumentRepository documents,
                                                   ArtifactRepository artifacts, StoragePort storage,
                                                   ReviewPageRenderPort renderer,
                                                   com.securedoc.platform.application.port.out.PdfValueBoxesPort valueBoxes) {
        // Task 0156 (D20): the found value is highlighted on the page.
        return new CaseFieldCheckPages(checks, documents, artifacts, storage, renderer).withValueBoxes(valueBoxes);
    }
}
