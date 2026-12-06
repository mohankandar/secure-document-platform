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
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck;
import org.springframework.beans.factory.annotation.Value;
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
                                                       @Value("${securedoc.case-field-check.close-rule:CONFIRMED_BY_ANOTHER_FIELD}")
                                                       String closeRule) {
        // Task 0156: each page's reading (typed text or OCR) decides how strictly it is compared.
        // Task 0257 (Q1): how a Close is treated, an internal platform setting; an unknown value refuses to start.
        return new CaseFieldCheckService(fields, settings, documents, new CaseDocumentTexts(artifacts, storage), batches,
                store, audit, Clock.systemUTC()).withPageRoutes(pageRoutes)
                .withCloseRule(CaseFieldDocumentCheck.CloseRule.valueOf(closeRule.trim()));
    }

    @Bean
    public CaseFieldCheckDecisions caseFieldCheckDecisions(CaseFieldCheckService checks, CaseFieldCheckStore store,
                                                           CaseFieldService fields, CaseBatchStore batchStore,
                                                           CaseBatchIntake batches, PackageRepository packages,
                                                           FindingRepository findings, ArtifactRepository artifacts,
                                                           StoragePort storage, ErasurePort erasure,
                                                           @Lazy PackageProcessingDispatcher dispatcher, AuditService audit,
                                                           com.securedoc.platform.application.lifecycle.service.PackageLifecycleService lifecycle) {
        return new CaseFieldCheckDecisions(checks, store, fields, batchStore, batches, packages, findings, artifacts,
                storage, erasure, dispatcher, audit, Clock.systemUTC()).withCancelledCases(lifecycle::recordCancelled);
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
