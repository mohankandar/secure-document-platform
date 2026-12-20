package com.securedoc.platform.application.routing.service;

import com.securedoc.platform.application.port.in.ProcessDerivedRoutingUseCase;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.observability.StructuredLogContext;
import com.securedoc.platform.domain.artifact.*;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.routing.*;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.MimeType;

import java.io.InputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Builds and attempts independent derived routing outputs after master delivery succeeds. */
public final class DerivedRoutingService implements ProcessDerivedRoutingUseCase {
    private static final Logger log = LoggerFactory.getLogger(DerivedRoutingService.class);
    /** Task 0023 (C4) routing attention codes, kept in the delivery row's failure category and in the audit. */
    public static final String MASTER_UNAVAILABLE = "ROUTING_MASTER_UNAVAILABLE";
    public static final String DOCUMENT_ROUTING_FAILED = "ROUTING_FAILED";
    public static final String BUILD_FAILED = "DERIVED_DOCUMENT_BUILD_FAILED";
    private static final ActorId SYSTEM_ACTOR=ActorId.of(UUID.fromString("00000000-0000-0000-0000-000000000000"));
    private final RoutingRuleRepository rules; private final DerivedDeliveryRepository deliveries;
    private final IntegrationConnectionRepository connections; private final DocumentRepository documents;
    private final ArtifactRepository artifacts; private final StoragePort storage; private final RoutingMarkerDetectionPort detector;
    private final DerivedPdfBuilderPort pdfBuilder; private final DerivedDeliveryService deliveryService; private final AuditService audit;
    /** Task 0027: set, each split document is a SPLIT_EXPORT job (task 0121: always, in the app); null (tests only) sends it at once. */
    private final com.securedoc.platform.application.pipeline.SplitExportScheduler splitExportScheduler;
    public DerivedRoutingService(RoutingRuleRepository rules, DerivedDeliveryRepository deliveries, IntegrationConnectionRepository connections,
                                 DocumentRepository documents, ArtifactRepository artifacts, StoragePort storage,
                                 RoutingMarkerDetectionPort detector, DerivedPdfBuilderPort pdfBuilder,
                                 DerivedDeliveryService deliveryService, AuditService audit){
        this(rules,deliveries,connections,documents,artifacts,storage,detector,pdfBuilder,deliveryService,audit,null);
    }
    public DerivedRoutingService(RoutingRuleRepository rules, DerivedDeliveryRepository deliveries, IntegrationConnectionRepository connections,
                                 DocumentRepository documents, ArtifactRepository artifacts, StoragePort storage,
                                 RoutingMarkerDetectionPort detector, DerivedPdfBuilderPort pdfBuilder,
                                 DerivedDeliveryService deliveryService, AuditService audit,
                                 com.securedoc.platform.application.pipeline.SplitExportScheduler splitExportSchedulerOrNull){
        this.splitExportScheduler=splitExportSchedulerOrNull;
        this.rules=Objects.requireNonNull(rules);this.deliveries=Objects.requireNonNull(deliveries);this.connections=Objects.requireNonNull(connections);
        this.documents=Objects.requireNonNull(documents);this.artifacts=Objects.requireNonNull(artifacts);this.storage=Objects.requireNonNull(storage);
        this.detector=Objects.requireNonNull(detector);this.pdfBuilder=Objects.requireNonNull(pdfBuilder);this.deliveryService=Objects.requireNonNull(deliveryService);this.audit=Objects.requireNonNull(audit);
    }
    private com.securedoc.platform.application.port.out.CaseBatchScope batches=com.securedoc.platform.application.port.out.CaseBatchScope.singleBatch();
    /** Task 0104: a case of several batches routes the current batch's documents only; one batch: every document, as before. */
    public DerivedRoutingService withBatches(com.securedoc.platform.application.port.out.CaseBatchScope batches){
        this.batches=Objects.requireNonNull(batches);return this;
    }
    private com.securedoc.platform.application.port.out.CaseIntakeTypes intakeTypes=com.securedoc.platform.application.port.out.CaseIntakeTypes.allLive();
    /** Task 0307 (R12): a case routes only under the rules that apply to its intake type; unset, every case is LIVE. */
    public DerivedRoutingService withIntakeTypes(com.securedoc.platform.application.port.out.CaseIntakeTypes intakeTypes){
        this.intakeTypes=Objects.requireNonNull(intakeTypes);return this;
    }
    private List<Document> currentBatch(PackageId packageId,TenantId tenantId){
        List<Document> all=documents.findByPackageIdAndTenantId(packageId,tenantId);
        return batches.currentBatchDocuments(tenantId,packageId).map(ids->all.stream().filter(d->ids.contains(d.id().value())).toList()).orElse(all);
    }
    @Override public void processPackage(PackageId packageId, TenantId tenantId, int exportCycle, CorrelationId correlationId){
        long startedNanos=System.nanoTime();
        List<RoutingRule> enabled=rules.findEnabledByTenantId(tenantId);
        // Task 0307 (R12): a migration case was delivered years ago; it routes only under rules that apply to it.
        com.securedoc.platform.domain.intake.IntakeType caseType=enabled.isEmpty()
                ?com.securedoc.platform.domain.intake.IntakeType.LIVE
                :Objects.requireNonNull(intakeTypes.of(tenantId,packageId),"Case intake type is required");
        List<RoutingRule> active=enabled.stream().filter(r->r.appliesTo(caseType)).toList();
        int leftOut=enabled.size()-active.size();
        if(caseType==com.securedoc.platform.domain.intake.IntakeType.MIGRATION&&leftOut>0){
            audit.recordSuccess(tenantId,SYSTEM_ACTOR,AuditAction.ROUTING_SKIPPED_MIGRATION,"DocumentPackage",packageId.toString(),correlationId,
                    "Routing skipped: migration, cycle="+exportCycle+", rules="+leftOut);
        }
        if(active.isEmpty()){
            Map<String,Object> fields=new LinkedHashMap<>();
            fields.put("exportCycle",exportCycle);
            fields.put("enabledRules",0);
            fields.put("documents",0);
            fields.put("durationMs",elapsedMillis(startedNanos));
            fields.put("status","SKIPPED");
            if(leftOut>0){fields.put("reason","migration");fields.put("rulesLeftOut",leftOut);}
            StructuredLogContext.info(log,"DERIVED_ROUTING_COMPLETED",fields,"Derived routing completed");
            return;
        }
        List<Document> packageDocuments=currentBatch(packageId,tenantId);
        // Task 0052: decided once for the run, before anything is built.
        boolean byJob=splitExportScheduler!=null;
        try{
            for(Document document:packageDocuments) processDocumentRecordingFailure(packageId,tenantId,exportCycle,document,active,byJob,correlationId);
            if(byJob) queueStorePart(packageId,tenantId,exportCycle,active,correlationId);
        }finally{
            StructuredLogContext.info(log,"DERIVED_ROUTING_COMPLETED",Map.of(
                    "exportCycle",exportCycle,
                    "enabledRules",active.size(),
                    "documents",packageDocuments.size(),
                    "durationMs",elapsedMillis(startedNanos),
                    "status","COMPLETED"),"Derived routing completed");
        }
    }
    /**
     * Task 0312 (R13): when a rule that also sends to the document store cut splits in this cycle, one more job sends
     * them to the case's main destination, after routing. The main export is already done and never waits for it.
     */
    private void queueStorePart(PackageId packageId,TenantId tenantId,int exportCycle,List<RoutingRule> active,CorrelationId correlationId){
        java.util.Set<java.util.UUID> storeRules=new java.util.HashSet<>();
        for(RoutingRule r:active) if(r.alsoToDocumentStore()) storeRules.add(r.id());
        if(storeRules.isEmpty()) return;
        long splits=deliveries.findByTenantIdAndPackageId(tenantId,packageId).stream()
                .filter(d->d.exportCycle()==exportCycle&&d.artifactId()!=null&&storeRules.contains(d.routingRuleId())).count();
        if(splits==0) return;
        splitExportScheduler.queueSplitStoreExport(tenantId,packageId,exportCycle,correlationId);
        audit.recordSuccess(tenantId,SYSTEM_ACTOR,AuditAction.SPLIT_STORE_EXPORT_QUEUED,"DocumentPackage",packageId.toString(),correlationId,
                "Splits also sent to the document store: cycle="+exportCycle+", splits="+splits+", rules="+storeRules.size());
    }
    /**
     * Task 0023 (C4, #181/#190): one document's routing failure no longer escapes unrecorded. It becomes an
     * attention item with a code (and its audit), and the other documents are still routed. No retry.
     */
    private void processDocumentRecordingFailure(PackageId packageId,TenantId tenantId,int exportCycle,Document document,List<RoutingRule> active,boolean byJob,CorrelationId correlationId){
        try{processDocument(packageId,tenantId,exportCycle,document,active,byJob,correlationId);}
        catch(RuntimeException e){
            log.warn("DERIVED_ROUTING_DOCUMENT_FAILED package={} document={} cycle={} code={} type={}",packageId,document.id(),exportCycle,DOCUMENT_ROUTING_FAILED,e.getClass().getSimpleName());
            ensureAttention(tenantId,packageId,document.id(),exportCycle,List.of(),DOCUMENT_ROUTING_FAILED,correlationId);
        }
    }
    @Override public void recordRoutingFailure(PackageId packageId, TenantId tenantId, int exportCycle, String code, CorrelationId correlationId){
        audit.recordFailure(tenantId,SYSTEM_ACTOR,AuditAction.ROUTING_ATTENTION_REQUIRED,"DocumentPackage",packageId.toString(),correlationId,
                "Derived routing failed after master export: "+com.securedoc.platform.application.error.LvErrorCodes.auditDetail(com.securedoc.platform.application.error.LvErrorCodes.forDetailOrFallback(code,"routing"),code,"cycle="+exportCycle));
        for(Document document:currentBatch(packageId,tenantId))
            ensureAttention(tenantId,packageId,document.id(),exportCycle,List.of(),code,correlationId);
    }
    private void processDocument(PackageId packageId,TenantId tenantId,int exportCycle,Document document,List<RoutingRule> active,boolean byJob,CorrelationId correlationId){
        Artifact master=artifacts.findByDocumentIdAndTenantId(document.id(),tenantId).stream().filter(a->a.artifactType()==ArtifactType.REDACTED&&a.isAvailable()).max(Comparator.comparing(Artifact::createdAt)).orElse(null);
        if(master==null){
            // Task 0023 (C4, #190): was a silent return; with enabled rules a missing master is an attention item.
            log.warn("DERIVED_ROUTING_MASTER_UNAVAILABLE package={} document={} cycle={} code={}",packageId,document.id(),exportCycle,MASTER_UNAVAILABLE);
            ensureAttention(tenantId,packageId,document.id(),exportCycle,List.of(),MASTER_UNAVAILABLE,correlationId); return;
        }
        RoutingMarkerDetectionResult result;
        long detectionStartedNanos=System.nanoTime();
        // Task 0326 (F1): markers are read on the document as it was sent, where redaction has not resampled the page;
        // the splits are still built from the redacted master only. Only page numbers cross over.
        ScanSource source=scanSource(document,tenantId,master);
        try(var in=storage.retrieve(source.artifact().storageReference())){
            result=detector.detect(in,active);
            int matchedRules=result.pagesByRule().size();
            Map<String,Object> fields=new LinkedHashMap<>();
            fields.put("documentId",document.id());
            fields.put("exportCycle",exportCycle);
            fields.put("enabledRules",active.size());
            fields.put("matchedRules",matchedRules);
            fields.put("ambiguousPages",result.ambiguousPages().size());
            fields.put("scanned",source.scanned());
            if(source.why()!=null) fields.put("scannedBecause",source.why());
            fields.put("durationMs",elapsedMillis(detectionStartedNanos));
            fields.put("status","COMPLETED");
            StructuredLogContext.info(log,"DERIVED_ROUTING_DETECTION_COMPLETED",fields,"Derived routing marker detection completed");
        }
        catch(Exception e){
            StructuredLogContext.warn(log,"DERIVED_ROUTING_DETECTION_FAILED",Map.of(
                    "documentId",document.id(),
                    "exportCycle",exportCycle,
                    "enabledRules",active.size(),
                    "durationMs",elapsedMillis(detectionStartedNanos),
                    "reasonCode",e.getClass().getSimpleName(),
                    "status","FAILED"),"Derived routing marker detection failed");
            ensureAttention(tenantId,packageId,document.id(),exportCycle,List.of(),"ROUTING_DETECTION_FAILED",correlationId); return;
        }
        if(!result.ambiguousPages().isEmpty()) ensureAttention(tenantId,packageId,document.id(),exportCycle,result.ambiguousPages().stream().sorted().toList(),"ROUTING_MARKER_AMBIGUOUS",correlationId);
        for(RoutingRule rule:active){
            List<Integer> pages=result.pagesByRule().getOrDefault(rule.id(),List.of()).stream().filter(p->!result.ambiguousPages().contains(p)).distinct().sorted().toList();
            if(pages.isEmpty()) continue;
            var recorded=deliveries.findByTenantIdAndPackageIdAndExportCycleAndSourceDocumentIdAndRoutingRuleId(tenantId,packageId,exportCycle,document.id(),rule.id());
            if(recorded.isPresent()){
                // The server may have stopped between saving the split and queuing its job. A split
                // never tried gets its job if it has none in any state (a job held for final approval stays held); the
                // send itself never sends a split twice. One that was tried has its own retry or IT's attention.
                DerivedDelivery d=recorded.get();
                if(byJob&&d.status()==DerivedDeliveryStatus.PENDING&&d.attemptCount()==0&&d.destinationConnectionId()!=null)
                    splitExportScheduler.queueSplitExportIfItHasNoJob(tenantId,packageId,d.sourceDocumentId(),d.id(),d.destinationConnectionId(),exportCycle,correlationId);
                continue;
            }
            var c=connections.findByTenantIdAndId(tenantId,rule.destinationConnectionId()).orElse(null);
            if(c==null||!c.enabled()){ensureAttention(tenantId,packageId,document.id(),exportCycle,pages,"ROUTING_DESTINATION_UNAVAILABLE",correlationId);continue;}
            try{
                ReplayableContent pdf;
                try(var in=storage.retrieve(master.storageReference())){pdf=pdfBuilder.build(in,pages);}
                try(pdf){
                    String sha; try(var in=pdf.openStream()){sha=sha256(in);}
                    long pdfSize=pdf.contentLength();
                    String fileName=derivedFileName(document.fileName().value(),rule.destinationLabel());
                    Artifact artifact=Artifact.create(tenantId,document.id(),ArtifactType.DERIVED_REDACTED,MimeType.pdf(),pdfSize,Checksum.sha256(sha));
                    ArtifactStorageReference ref;
                    try(var in=pdf.openStream()){
                        ref=storage.storeForProcessingCycle(tenantId,packageId,exportCycle,"derived/"+packageId+"/cycle-"+exportCycle+"/"+document.id()+"/"+artifact.id()+".pdf",in,pdfSize,"application/pdf");
                    }
                    artifact.markAvailable(ref); artifacts.save(artifact);
                    DerivedDelivery d=DerivedDelivery.create(tenantId,packageId,document.id(),exportCycle,rule,c.configurationVersion(),pages,artifact.id(),fileName,Instant.now()); deliveries.save(d);
                    audit.recordSuccess(tenantId,SYSTEM_ACTOR,AuditAction.DERIVED_DOCUMENT_CREATED,"DerivedDelivery",d.id().toString(),correlationId,
                            "Derived redacted document created for cycle="+exportCycle+", destination="+rule.destinationLabel()+", pages="+pages);
                    // Task 0023 (C4, #192): the delivery row and the audit record every failure, including a refusal
                    // before the attempt (DerivedDeliveryService.refuse); this log adds the type for IT. No retry here.
                    if(byJob){
                        // Task 0027 (export-mode job) or a case its job exported (task 0052): the split document goes out as its own export job.
                        splitExportScheduler.queueSplitExport(tenantId,packageId,document.id(),d.id(),c.id(),exportCycle,correlationId);
                        continue;
                    }
                    try{deliveryService.autoSend(tenantId,d.id(),correlationId);}
                    catch(Exception e){log.warn("DERIVED_AUTO_SEND_FAILED package={} derivedDelivery={} code={} type={}",packageId,d.id(),
                            e instanceof com.securedoc.platform.application.exception.TechnicalDependencyException t?t.failureCode().name():"DERIVED_DELIVERY_REFUSED",e.getClass().getSimpleName());}
                }
            }catch(Exception e){
                // Task 0023 (C4, #189): the cause was dropped with no log.
                log.warn("DERIVED_DOCUMENT_BUILD_FAILED package={} document={} cycle={} type={}",packageId,document.id(),exportCycle,e.getClass().getSimpleName());
                ensureAttention(tenantId,packageId,document.id(),exportCycle,pages,BUILD_FAILED,correlationId);
            }
        }
    }
    /** Task 0326: what the markers are read on. {@code why} says why the master was scanned instead of the original. */
    record ScanSource(Artifact artifact,String scanned,String why){}
    static final String SCANNED_ORIGINAL="ORIGINAL", SCANNED_MASTER="MASTER";
    /**
     * Task 0326 (F1): the original when it is still kept, is a PDF and has exactly the master's pages; otherwise the master,
     * as before, with the reason (ORIGINAL_MISSING, ORIGINAL_NOT_PDF, PAGES_DIFFER or PAGES_UNREAD). Never fails routing.
     */
    ScanSource scanSource(Document document,TenantId tenantId,Artifact master){
        Artifact original=artifacts.findByDocumentIdAndTenantId(document.id(),tenantId).stream()
                .filter(a->a.artifactType()==ArtifactType.ORIGINAL&&a.isAvailable()).max(Comparator.comparing(Artifact::createdAt)).orElse(null);
        if(original==null) return new ScanSource(master,SCANNED_MASTER,"ORIGINAL_MISSING");
        if(original.mimeType()==null||!original.mimeType().isPdf()) return new ScanSource(master,SCANNED_MASTER,"ORIGINAL_NOT_PDF");
        int originalPages, masterPages;
        try{
            try(var in=storage.retrieve(original.storageReference())){originalPages=detector.pageCount(in);}
            try(var in=storage.retrieve(master.storageReference())){masterPages=detector.pageCount(in);}
        }catch(Exception e){return new ScanSource(master,SCANNED_MASTER,"PAGES_UNREAD");}
        if(originalPages<1||originalPages!=masterPages) return new ScanSource(master,SCANNED_MASTER,"PAGES_DIFFER");
        return new ScanSource(original,SCANNED_ORIGINAL,null);
    }
    private void ensureAttention(TenantId tenantId,PackageId packageId,DocumentId documentId,int exportCycle,List<Integer> pages,String category,CorrelationId correlationId){
        boolean exists=deliveries.findByTenantIdAndPackageId(tenantId,packageId).stream().anyMatch(d->d.sourceDocumentId().equals(documentId)&&d.exportCycle()==exportCycle&&d.routingRuleId()==null&&Objects.equals(d.lastFailureCategory(),category)&&d.pageNumbers().equals(pages));
        if(exists)return; DerivedDelivery attention=DerivedDelivery.routingAttention(tenantId,packageId,documentId,exportCycle,pages,category,Instant.now()); deliveries.save(attention);
        audit.recordFailure(tenantId,SYSTEM_ACTOR,AuditAction.ROUTING_ATTENTION_REQUIRED,"DerivedDelivery",attention.id().toString(),correlationId,"Derived routing requires attention: "+com.securedoc.platform.application.error.LvErrorCodes.auditDetail(com.securedoc.platform.application.error.LvErrorCodes.forDetailOrFallback(category,"routing"),category,"cycle="+exportCycle+", pages="+pages));
    }
    private long elapsedMillis(long startedNanos){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-startedNanos);}
    private String sha256(InputStream content){
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            byte[] buffer=new byte[8192];
            int read;
            while((read=content.read(buffer))!=-1){digest.update(buffer,0,read);}
            return java.util.HexFormat.of().formatHex(digest.digest());
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    private String derivedFileName(String original,String destination){String base=original==null?"document":original.replaceAll("(?i)\\.pdf$","");String safe=destination.replaceAll("[^A-Za-z0-9._-]+","_");return base+"__"+safe+".pdf";}
}
