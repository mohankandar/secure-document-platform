package com.securedoc.platform.api.routing;

import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.routing.service.DerivedDeliveryAttentionQuery;
import com.securedoc.platform.application.routing.service.DerivedDeliveryService;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.routing.DerivedDelivery;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class DerivedDeliveryController {
    private final DerivedDeliveryService service; private final DerivedDeliveryAttentionQuery attentionQuery; private final RequestContextResolver context;
    private final com.securedoc.platform.application.pipeline.ExportJobService exportJobs;
    public DerivedDeliveryController(DerivedDeliveryService service,DerivedDeliveryAttentionQuery attentionQuery,RequestContextResolver context,
                                     com.securedoc.platform.application.pipeline.ExportJobService exportJobs,
                                     com.securedoc.platform.application.port.out.DeliverySubmissionRepository submissions){this.service=service;this.attentionQuery=attentionQuery;this.context=context;this.exportJobs=exportJobs;this.submissions=submissions;}
    /** Task 0312 (R13): the cases' SPLITS parts, to say which splits are also in the document store. */
    private final com.securedoc.platform.application.port.out.DeliverySubmissionRepository submissions;
    @GetMapping("/packages/{packageId}/derived-deliveries") @RequireCapability(UserCapability.PACKAGE_APPROVE_DELIVERY)
    public List<Response> list(@PathVariable String packageId,HttpServletRequest request){
        var p=context.resolvePrincipal(request);
        List<DerivedDelivery> all=service.list(p.tenantId(),packageId(packageId));
        // Task 0312 (R13): each split's row in its cycle's SPLITS part, when the split also goes to the document store.
        Map<UUID,com.securedoc.platform.domain.delivery.DeliverySubmission.DocumentState> inStore=new HashMap<>();
        for(int cycle:all.stream().map(DerivedDelivery::exportCycle).distinct().toList()){
            submissions.findSplitsPart(p.tenantId(),packageId(packageId),cycle).ifPresent(part->part.documents()
                    .forEach(state->inStore.put(state.documentId().value(),state)));
        }
        return all.stream().map(d->Response.of(d,inStore.get(d.id()))).toList();
    }
    // Task 0310 (R14): no person sends a routed document again ("Send now" / "Send again" and their endpoint removed).
    @GetMapping("/derived-deliveries/attention") @RequireCapability(UserCapability.TECHNICAL_EXCEPTION_VIEW)
    public List<AttentionResponse> attention(HttpServletRequest request){var p=context.resolvePrincipal(request);return attentionQuery.listAttention(p.tenantId()).stream().map(AttentionResponse::of).toList();}
    @PostMapping("/derived-deliveries/{deliveryId}/technical-retry") @RequireCapability(UserCapability.TECHNICAL_RETRY)
    public ResponseEntity<Response> retry(@PathVariable String deliveryId,HttpServletRequest request){var p=context.resolvePrincipal(request);return ResponseEntity.ok(Response.of(service.technicalRetry(p.tenantId(),uuid(deliveryId),p.actorId(),context.resolveCorrelationId(request))));}
    /** Task 0310 (R14): IT closes a routed document that may have arrived; nothing is sent. */
    public record ReconcileRequest(String how) { @Override public String toString(){return "ReconcileRequest["+how+"]";} }
    @PostMapping("/derived-deliveries/{deliveryId}/reconcile") @RequireCapability(UserCapability.TECHNICAL_RETRY)
    public ResponseEntity<Response> reconcile(@PathVariable String deliveryId,@RequestBody ReconcileRequest body,HttpServletRequest request){
        var p=context.resolvePrincipal(request);
        DerivedDeliveryService.Reconciled how;
        try{how=DerivedDeliveryService.Reconciled.valueOf(body==null||body.how()==null?"":body.how());}
        catch(IllegalArgumentException e){throw new ValidationException(LvErrorCode.CFG_001, "Say whether the destination has it or it was sent by hand");}
        return ResponseEntity.ok(Response.of(exportJobs.reconcileSplit(p.tenantId(),uuid(deliveryId),how,p.actorId(),context.resolveCorrelationId(request))));
    }
    private UUID uuid(String v){try{return UUID.fromString(v);}catch(Exception e){throw new ValidationException(LvErrorCode.CFG_001, "Invalid derived delivery id");}}private PackageId packageId(String v){try{return PackageId.of(UUID.fromString(v));}catch(Exception e){throw new ValidationException(LvErrorCode.CFG_001, "Invalid package id");}}
    /**
     * Task 0023 (B4, #222): no file name in the response. The split file name is built from the original file name,
     * so it is kept for delivery only; a screen names the item by {@code sourceDocumentId}. A file-share
     * {@code destinationReference} written before task 0023 was the file name itself ("derived-...__name.pdf"):
     * only its id part (before "__") is returned.
     */
    public record Response(String derivedDeliveryId,String packageId,String sourceDocumentId,int exportCycle,String destinationLabel,String markerType,String markerValue,List<Integer> pageNumbers,String status,int attemptCount,String failureCategory,boolean retryable,String destinationReference,String deliveredAt,String sourceDerivedDocumentId,
                           /* Task 0312: null (not sent there), IN_STORE or ON_ITS_WAY; the store's receipt once it has it. */
                           String documentStore,String documentStoreReceipt){static Response of(DerivedDelivery d){return of(d,null);}
        static Response of(DerivedDelivery d,com.securedoc.platform.domain.delivery.DeliverySubmission.DocumentState store){return new Response(d.id().toString(),d.packageId().toString(),d.sourceDocumentId().toString(),d.exportCycle(),d.destinationLabel(),d.markerType()==null?null:d.markerType().name(),d.markerValue(),d.pageNumbers(),d.status().name(),d.attemptCount(),d.lastFailureCategory(),d.retryable(),safeReference(d.destinationReference()),d.deliveredAt()==null?null:d.deliveredAt().toString(),d.sourceDerivedDocumentId(),
                store==null?null:store.acknowledged()?"IN_STORE":"ON_ITS_WAY",store==null||!store.acknowledged()?null:store.destinationDocumentReference());}}
    static String safeReference(String reference){if(reference==null||!reference.startsWith("derived-"))return reference;int cut=reference.indexOf("__");return cut<0?reference:reference.substring(0,cut);}
    /** An attention item, with the case's main ID (for example the loan number) when the case has one; null otherwise. */
    public record AttentionResponse(String derivedDeliveryId,String packageId,String primaryIdentifierLabel,String primaryIdentifierValue,String sourceDocumentId,int exportCycle,String destinationLabel,String markerType,String markerValue,List<Integer> pageNumbers,String status,int attemptCount,String failureCategory,boolean retryable,String destinationReference,String deliveredAt,String sourceDerivedDocumentId){
        static AttentionResponse of(DerivedDeliveryAttentionQuery.AttentionItem item){
            Response r=Response.of(item.delivery());var id=item.caseIdentifier();
            return new AttentionResponse(r.derivedDeliveryId(),r.packageId(),id==null?null:id.label(),id==null?null:id.value(),r.sourceDocumentId(),r.exportCycle(),r.destinationLabel(),r.markerType(),r.markerValue(),r.pageNumbers(),r.status(),r.attemptCount(),r.failureCategory(),r.retryable(),r.destinationReference(),r.deliveredAt(),r.sourceDerivedDocumentId());
        }
    }
}
