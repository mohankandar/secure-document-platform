package com.securedoc.platform.application.routing.service;

import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.integration.IntegrationDirection;
import com.securedoc.platform.domain.integration.IntegrationPurpose;
import com.securedoc.platform.domain.integration.DerivedDeliveryChecks;
import com.securedoc.platform.domain.routing.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.*;

/** Independent derived-delivery lifecycle. It never changes master package export/retention state. */
public final class DerivedDeliveryService {
    private static final Logger log = LoggerFactory.getLogger(DerivedDeliveryService.class);
    /** Task 0023 (C4, #192/#185/#186): refusals before an attempt starts, recorded on the delivery row and in the audit. */
    public static final String DESTINATION_NOT_FOUND = "DERIVED_DESTINATION_NOT_FOUND";
    public static final String DESTINATION_WRONG_PURPOSE = "DERIVED_DESTINATION_WRONG_PURPOSE";
    public static final String DESTINATION_DISABLED = "DERIVED_DESTINATION_DISABLED";
    public static final String ARTIFACT_UNAVAILABLE = "DERIVED_ARTIFACT_UNAVAILABLE";
    public static final String SOURCE_NOT_FOUND = "DERIVED_SOURCE_NOT_FOUND";
    private final DerivedDeliveryRepository deliveries;
    private final IntegrationConnectionRepository connections;
    private final ArtifactRepository artifacts;
    private final StoragePort storage;
    private final DerivedDestinationDeliveryPort destination;
    private final AuditService audit;
    private final PackageRepository packages;
    public DerivedDeliveryService(DerivedDeliveryRepository deliveries, IntegrationConnectionRepository connections,
                                  ArtifactRepository artifacts, StoragePort storage,
                                  DerivedDestinationDeliveryPort destination, AuditService audit,
                                  PackageRepository packages){
        this.deliveries=Objects.requireNonNull(deliveries); this.connections=Objects.requireNonNull(connections);
        this.artifacts=Objects.requireNonNull(artifacts); this.storage=Objects.requireNonNull(storage);
        this.destination=Objects.requireNonNull(destination); this.audit=Objects.requireNonNull(audit);
        this.packages=Objects.requireNonNull(packages);
    }
    private com.securedoc.platform.application.footprint.CaseFootprintRecorder footprint =
            com.securedoc.platform.application.footprint.CaseFootprintRecorder.NONE;
    private java.util.function.Consumer<Runnable> together = Runnable::run;

    /**
     * Task 0311: the split's SPLIT_DELIVERED and DELIVERY_UNCONFIRMED footprint rows, each stored with the delivery's
     * own state change in one transaction ({@code together} opens one), so neither stands without the other.
     */
    public DerivedDeliveryService withFootprint(com.securedoc.platform.application.footprint.CaseFootprintRecorder footprint,
                                                java.util.function.Consumer<Runnable> together){
        this.footprint=Objects.requireNonNull(footprint); this.together=Objects.requireNonNull(together);
        return this;
    }

    /** Saves the delivery's new state and its footprint row together. */
    private void saveWithFootprint(DerivedDelivery d, com.securedoc.platform.application.footprint.FootprintEvent.Kind kind, String receipt){
        together.accept(()->{
            deliveries.save(d);
            var pkg=packages.findByIdAndTenantId(d.packageId(),d.tenantId()).orElse(null);
            if(pkg==null) return; // the case is gone: nothing to name the row by (its own erasure is on record)
            Map<String,Object> about=new LinkedHashMap<>();
            // A label or receipt in an unexpected form is left out, never the row.
            if(com.securedoc.platform.application.footprint.FootprintEvent.isToken(d.destinationLabel())) about.put("destination",d.destinationLabel());
            about.put("pages",d.pageNumbers().size());
            if(receipt!=null&&com.securedoc.platform.application.footprint.FootprintEvent.isToken(receipt)) about.put("receipt",receipt);
            about.put("cycle",d.exportCycle());
            footprint.record(pkg,kind,about);
        });
    }

    public List<DerivedDelivery> list(TenantId tenantId, PackageId packageId){return deliveries.findByTenantIdAndPackageId(tenantId,packageId);}
    public DerivedDelivery get(TenantId tenantId, UUID id){return deliveries.findByTenantIdAndId(tenantId,id).orElseThrow(()->new NotFoundException("DerivedDelivery",id.toString()));}
    /**
     * Task 0310 (R14): IT's technical retry, only when the document definitely did not arrive (a refusal before the
     * send, a failure before any of it went out, or a clear "no"). Refused (LV-DLV-014) when it was delivered, may
     * have arrived (UNCONFIRMED), was reconciled, or is being sent. A person's "Send now" no longer exists.
     */
    public DerivedDelivery technicalRetry(TenantId tenantId, UUID id, ActorId actorId, CorrelationId correlationId){
        DerivedDelivery d=get(tenantId,id);
        if(!definitelyNotReceived(d)) throw new ValidationException(LvErrorCode.DLV_014, "This routed document may already be at its destination; it is not sent again");
        return attempt(tenantId,id,actorId,correlationId,true);
    }

    /** Task 0310: the states in which nothing of this document can be at its destination. */
    public static boolean definitelyNotReceived(DerivedDelivery d){
        return d.status()==DerivedDeliveryStatus.PENDING||d.status()==DerivedDeliveryStatus.RETRY_PENDING
                ||d.status()==DerivedDeliveryStatus.ATTENTION_REQUIRED;
    }

    /** Task 0310: how a person closed a delivery that may have arrived. */
    public enum Reconciled { DESTINATION_HAS_IT, SENT_BY_HAND }

    /**
     * Task 0310 (R14): a person (IT) closes an UNCONFIRMED delivery: the destination has it, or it was sent by hand
     * from the document store. Final: LexaVault never sends it again. Audited with the choice.
     */
    public DerivedDelivery reconcile(TenantId tenantId, UUID id, Reconciled how, ActorId actorId, CorrelationId correlationId){
        Objects.requireNonNull(how,"how");
        DerivedDelivery d=get(tenantId,id);
        if(d.status()!=DerivedDeliveryStatus.UNCONFIRMED) throw new ValidationException(LvErrorCode.DLV_014, "Only a routed document that may have arrived is reconciled");
        d.reconcile(Instant.now());
        // Task 0311: closed by a person: on record as delivered, the receipt saying how.
        saveWithFootprint(d,com.securedoc.platform.application.footprint.FootprintEvent.Kind.SPLIT_DELIVERED,"RECONCILED_"+how.name());
        audit.recordSuccess(tenantId,actorId,AuditAction.DERIVED_DOCUMENT_RECONCILED,"DerivedDelivery",d.id().toString(),correlationId,
                "Routed document reconciled: "+(how==Reconciled.DESTINATION_HAS_IT?"the destination has it":"sent by hand from the document store")
                        +", destination="+d.destinationLabel());
        return d;
    }
    public DerivedDelivery autoSend(TenantId tenantId, UUID id, CorrelationId correlationId){return attempt(tenantId,id,ActorId.of(UUID.fromString("00000000-0000-0000-0000-000000000000")),correlationId,true);}

    /**
     * Task 0028: the rebuild of a split export before a later retry. The split document's identity
     * ({@code sourceDerivedDocumentId}, its idempotency key) never changes, so there is nothing to reset: its stored
     * redacted copy is read back and must match its checksum. Sends nothing; keeps nothing of the content.
     */
    public void verifyStoredCopy(TenantId tenantId, UUID id){
        DerivedDelivery d=get(tenantId,id);
        if(d.artifactId()==null) throw new ValidationException(LvErrorCode.DLV_006, "Routing-attention item has no stored copy");
        Artifact artifact=artifacts.findByIdAndTenantId(d.artifactId(),tenantId)
                .orElseThrow(()->new NotFoundException("Derived artifact",d.artifactId().toString()));
        if(!artifact.isAvailable()) throw new ValidationException(LvErrorCode.DLV_011, "Derived redacted artifact is not available");
        java.security.MessageDigest digest;
        try{ digest=java.security.MessageDigest.getInstance(artifact.checksum().algorithm()); }
        catch(java.security.NoSuchAlgorithmException unknown){ throw new ValidationException(LvErrorCode.DLV_011, "The stored copy's checksum can't be checked"); }
        try(java.io.InputStream in=storage.retrieve(artifact.storageReference())){
            byte[] buffer=new byte[8192];
            for(int read;(read=in.read(buffer))!=-1;) digest.update(buffer,0,read);
        }catch(TechnicalDependencyException exact){
            throw exact; // Task 0060: the key service's or the file's own code.
        }catch(java.io.IOException|RuntimeException unreadable){
            throw new TechnicalDependencyException(com.securedoc.platform.application.exception.TechnicalDependency.STORAGE,
                    com.securedoc.platform.application.exception.TechnicalFailureCode.STORAGE_IO,true,"Stored split copy could not be read",null);
        }
        if(!java.util.HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(artifact.checksum().value())){
            throw new TechnicalDependencyException(com.securedoc.platform.application.exception.TechnicalDependency.STORAGE,
                    com.securedoc.platform.application.exception.TechnicalFailureCode.STORAGE_IO,false,"Stored split copy does not match its checksum",null);
        }
    }

    private DerivedDelivery attempt(TenantId tenantId, UUID id, ActorId actorId, CorrelationId correlationId, boolean technical){
        DerivedDelivery d=get(tenantId,id);
        if(d.artifactId()==null || d.destinationConnectionId()==null) throw new ValidationException(LvErrorCode.DLV_006, "Routing-attention item has no approved destination to send");
        // Task 0310 (R14): never twice. Delivered or reconciled: nothing to do.
        if(d.isFinal()) return d;
        if(d.status()==DerivedDeliveryStatus.UNCONFIRMED) throw maybeReceived("This routed document may already be at its destination");
        if(d.status()==DerivedDeliveryStatus.DELIVERING){
            // An earlier attempt never finished (the server stopped while sending): it may have arrived.
            var at=connections.findByTenantIdAndId(tenantId,d.destinationConnectionId()).filter(x->x.enabled()
                    && x.purpose()==IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY && x.direction()==IntegrationDirection.OUTBOUND).orElse(null);
            return afterMaybe(d,at,null,tenantId,actorId,correlationId,"DERIVED_DELIVERY_INTERRUPTED",
                    maybeReceived("An earlier attempt to send this routed document never finished"));
        }
        var c=connections.findByTenantIdAndId(tenantId,d.destinationConnectionId()).orElse(null);
        if(c==null) throw refuse(d,DESTINATION_NOT_FOUND,tenantId,actorId,correlationId,new ValidationException(LvErrorCode.DLV_006, "Configured derived destination no longer exists"));
        if(c.purpose()!= IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY || c.direction()!= IntegrationDirection.OUTBOUND) throw refuse(d,DESTINATION_WRONG_PURPOSE,tenantId,actorId,correlationId,new ValidationException(LvErrorCode.DLV_006, "Configured connection is not a derived-document destination"));
        if(!c.enabled()) throw refuse(d,DESTINATION_DISABLED,tenantId,actorId,correlationId,new ValidationException(LvErrorCode.DLV_006, "Derived-document destination is disabled"));
        Artifact artifact=artifacts.findByIdAndTenantId(d.artifactId(),tenantId).orElse(null);
        if(artifact==null) throw refuse(d,ARTIFACT_UNAVAILABLE,tenantId,actorId,correlationId,new NotFoundException("Derived artifact",d.artifactId().toString()));
        if(!artifact.isAvailable()) throw refuse(d,ARTIFACT_UNAVAILABLE,tenantId,actorId,correlationId,new ValidationException(LvErrorCode.DLV_011, "Derived redacted artifact is not available"));
        // Task 0021: a split document carries its source document's level and the case level, as stored at intake.
        var pkg=packages.findByIdAndTenantId(d.packageId(),tenantId).orElse(null);
        if(pkg==null) throw refuse(d,SOURCE_NOT_FOUND,tenantId,actorId,correlationId,new NotFoundException("DocumentPackage",d.packageId().toString()));
        var sourceDocument=pkg.documents().stream().filter(doc->doc.id().equals(d.sourceDocumentId())).findFirst().orElse(null);
        if(sourceDocument==null) throw refuse(d,SOURCE_NOT_FOUND,tenantId,actorId,correlationId,new NotFoundException("Source document",d.sourceDocumentId().toString()));
        String documentLevel=sourceDocument.sensitivityLevel().name(), caseLevel=pkg.sensitivityLevel().name();
        d.startAttempt(Instant.now()); deliveries.save(d);
        DerivedDeliveryAttempt attempt=DerivedDeliveryAttempt.started(d.id(),d.attemptCount(),c.id(),c.configurationVersion(),Instant.now()); deliveries.saveAttempt(attempt);
        var source=new com.securedoc.platform.application.export.service.DeliverySource(storage);
        try{
            var receipt=destination.deliver(c,new DerivedDestinationDeliveryPort.DeliveryRequest(
                    d.sourceDerivedDocumentId(),d.fileName(),"application/pdf",artifact.sizeBytes(),artifact.checksum().value(),d.markerValue(),
                    Map.of("packageId",d.packageId().toString(),"sourceDocumentId",d.sourceDocumentId().toString(),"destinationLabel",d.destinationLabel(),"pages",joinPages(d.pageNumbers()),
                            DerivedDestinationDeliveryPort.SENSITIVITY_LEVEL,documentLevel,DerivedDestinationDeliveryPort.CASE_SENSITIVITY_LEVEL,caseLevel),
                    ()->source.open(artifact.storageReference())));
            d.markDelivered(receipt.destinationReference(),Instant.now());
            saveWithFootprint(d,com.securedoc.platform.application.footprint.FootprintEvent.Kind.SPLIT_DELIVERED,d.destinationReference());
            deliveries.saveAttempt(attempt.success(Instant.now()));
            connections.save(c.recordOperationalSuccess(Instant.now()));
            audit.recordSuccess(tenantId,actorId,AuditAction.DERIVED_DOCUMENT_DELIVERED,"DerivedDelivery",d.id().toString(),correlationId,
                    "Derived redacted document delivered to approved destination="+d.destinationLabel()+", pages="+joinPages(d.pageNumbers())
                            +", sensitivityLevel="+documentLevel+", caseSensitivityLevel="+caseLevel);
            return d;
        }catch(TechnicalDependencyException reported){
            TechnicalDependencyException e=source.failureOr(reported);
            if(e.lvCode()==LvErrorCode.DLV_017){
                // Task 0310 (R14): maybe received; never sent again blindly. The destination's presence check is asked
                // once; without a clear answer IT reconciles it.
                connections.save(c.recordOperationalFailure(e.failureCode().name(),Instant.now()));
                return afterMaybe(d,c,attempt,tenantId,actorId,correlationId,e.failureCode().name(),e);
            }
            d.markFailure(e.failureCode().name(),e.retryable(),Instant.now()); deliveries.save(d); deliveries.saveAttempt(attempt.failure(e.failureCode().name(),Instant.now()));
            connections.save(c.recordOperationalFailure(e.failureCode().name(),Instant.now()));
            audit.recordFailure(tenantId,actorId,AuditAction.DERIVED_DOCUMENT_DELIVERY_FAILED,"DerivedDelivery",d.id().toString(),correlationId,
                    "Derived delivery failed: "+com.securedoc.platform.application.error.LvErrorCodes.auditDetail(com.securedoc.platform.application.error.LvErrorCodes.of(e),e.failureCode().name(),"retryable="+e.retryable()+", received=no")); throw e;
        }catch(RuntimeException e){
            // Task 0310 (R14): an unexpected failure says nothing about whether the document went out: fail closed.
            d.markUnconfirmed("DERIVED_DELIVERY_RUNTIME",Instant.now());
            saveWithFootprint(d,com.securedoc.platform.application.footprint.FootprintEvent.Kind.DELIVERY_UNCONFIRMED,null);
            deliveries.saveAttempt(attempt.failure("DERIVED_DELIVERY_RUNTIME",Instant.now()));
            connections.save(c.recordOperationalFailure("DERIVED_DELIVERY_RUNTIME",Instant.now()));
            audit.recordFailure(tenantId,actorId,AuditAction.DERIVED_DOCUMENT_DELIVERY_FAILED,"DerivedDelivery",d.id().toString(),correlationId,"Derived delivery failed: "+com.securedoc.platform.application.error.LvErrorCodes.auditDetail(com.securedoc.platform.domain.error.LvErrorCode.SYS_001,"DERIVED_DELIVERY_RUNTIME","exceptionType="+e.getClass().getSimpleName()+", received=maybe"));
            unconfirmed(d,tenantId,actorId,correlationId,"DERIVED_DELIVERY_RUNTIME");
            throw maybeReceived("Routed document delivery failed unexpectedly; it may have arrived");
        }
    }

    /**
     * Task 0310 (R14): after a maybe, the destination's presence check (asked once). PRESENT: delivered, "found on
     * check". ABSENT (a clear no): not received, re-sent on the schedule with the same Idempotency-Key. Anything
     * else, or no check set up: UNCONFIRMED, and IT reconciles it. {@code c} null: the check can't be asked.
     */
    private DerivedDelivery afterMaybe(DerivedDelivery d,com.securedoc.platform.domain.integration.IntegrationConnection c,
                                       DerivedDeliveryAttempt attempt,TenantId tenantId,ActorId actorId,CorrelationId correlationId,
                                       String category,TechnicalDependencyException maybe){
        var answer=presence(c,d);
        if(answer!=DerivedDeliveryChecks.Presence.NOT_SET_UP){
            audit.recordSuccess(tenantId,actorId,AuditAction.DERIVED_DOCUMENT_PRESENCE_CHECKED,"DerivedDelivery",d.id().toString(),correlationId,
                    "Routed document presence checked: answer="+answer.name().toLowerCase(java.util.Locale.ROOT)+", attempt="+d.attemptCount());
        }
        Instant now=Instant.now();
        if(answer==DerivedDeliveryChecks.Presence.PRESENT){
            d.markDelivered(FOUND_ON_CHECK,now);
            saveWithFootprint(d,com.securedoc.platform.application.footprint.FootprintEvent.Kind.SPLIT_DELIVERED,FOUND_ON_CHECK);
            if(attempt!=null) deliveries.saveAttempt(attempt.success(now));
            audit.recordSuccess(tenantId,actorId,AuditAction.DERIVED_DOCUMENT_DELIVERED,"DerivedDelivery",d.id().toString(),correlationId,
                    "Derived redacted document found on check at approved destination="+d.destinationLabel()+", pages="+joinPages(d.pageNumbers()));
            return d;
        }
        if(answer==DerivedDeliveryChecks.Presence.ABSENT){
            d.markFailure(category,true,now); deliveries.save(d);
            if(attempt!=null) deliveries.saveAttempt(attempt.failure(category,now));
            audit.recordFailure(tenantId,actorId,AuditAction.DERIVED_DOCUMENT_DELIVERY_FAILED,"DerivedDelivery",d.id().toString(),correlationId,
                    "Derived delivery failed: "+com.securedoc.platform.application.error.LvErrorCodes.auditDetail(LvErrorCode.DLV_002,category,"retryable=true, received=no, presence=absent"));
            throw new TechnicalDependencyException(com.securedoc.platform.application.exception.TechnicalDependency.DELIVERY,
                    com.securedoc.platform.application.exception.TechnicalFailureCode.DELIVERY_IO,true,
                    "Routed document is not at its destination (presence check); it is sent again",null).withLvCode(LvErrorCode.DLV_002);
        }
        d.markUnconfirmed(category,now);
        saveWithFootprint(d,com.securedoc.platform.application.footprint.FootprintEvent.Kind.DELIVERY_UNCONFIRMED,null);
        if(attempt!=null) deliveries.saveAttempt(attempt.failure("DERIVED_DELIVERY_UNCONFIRMED",now));
        unconfirmed(d,tenantId,actorId,correlationId,category);
        throw maybe;
    }

    /** Task 0310: the receipt of a document the presence check found. */
    public static final String FOUND_ON_CHECK="found-on-check";

    private DerivedDeliveryChecks.Presence presence(com.securedoc.platform.domain.integration.IntegrationConnection c,DerivedDelivery d){
        if(c==null) return DerivedDeliveryChecks.Presence.NOT_SET_UP;
        try{ var p=destination.checkPresence(c,d.sourceDerivedDocumentId()); return p==null?DerivedDeliveryChecks.Presence.UNCLEAR:p; }
        catch(RuntimeException e){ return DerivedDeliveryChecks.Presence.UNCLEAR; }
    }

    /** Task 0310: audited and logged once per maybe (code only, no content); IT reconciles it. */
    private void unconfirmed(DerivedDelivery d,TenantId tenantId,ActorId actorId,CorrelationId correlationId,String category){
        audit.recordFailure(tenantId,actorId,AuditAction.DERIVED_DOCUMENT_UNCONFIRMED,"DerivedDelivery",d.id().toString(),correlationId,
                "Routed document may have arrived: "+com.securedoc.platform.application.error.LvErrorCodes.auditDetail(LvErrorCode.DLV_017,category,"received=maybe, attempt="+d.attemptCount()));
        log.warn("DERIVED_DELIVERY_UNCONFIRMED derivedDelivery={} package={} category={} attempt={}",d.id(),d.packageId(),category,d.attemptCount());
    }

    private static TechnicalDependencyException maybeReceived(String message){
        return new TechnicalDependencyException(com.securedoc.platform.application.exception.TechnicalDependency.DELIVERY,
                com.securedoc.platform.application.exception.TechnicalFailureCode.DELIVERY_IO,false,message,null).withLvCode(LvErrorCode.DLV_017);
    }
    /**
     * Task 0023 (C4): a refusal before the attempt starts used to leave an automatic send PENDING with no record.
     * It now marks the delivery ATTENTION_REQUIRED with the code (so it is in the attention list), audits the code
     * and logs it. No retry is scheduled. The caller gets the same exception as before.
     */
    private RuntimeException refuse(DerivedDelivery d,String code,TenantId tenantId,ActorId actorId,CorrelationId correlationId,RuntimeException toThrow){
        d.markFailure(code,false,Instant.now()); deliveries.save(d);
        audit.recordFailure(tenantId,actorId,AuditAction.DERIVED_DOCUMENT_DELIVERY_FAILED,"DerivedDelivery",d.id().toString(),correlationId,
                "Derived delivery refused before sending: "+com.securedoc.platform.application.error.LvErrorCodes.auditDetail(com.securedoc.platform.application.error.LvErrorCodes.forDetailOrFallback(code,"derived"),code,"retryable=false"));
        log.warn("DERIVED_DELIVERY_REFUSED derivedDelivery={} package={} code={}",d.id(),d.packageId(),code);
        return toThrow;
    }
    private String joinPages(List<Integer> pages){return pages.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));}
}
