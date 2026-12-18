package com.securedoc.platform.infrastructure.routing;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.securedoc.platform.application.exception.*;
import com.securedoc.platform.application.port.out.DerivedDestinationDeliveryPort;
import com.securedoc.platform.domain.integration.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

/** Typed V1 derived-document transport for HTTP_API and secure deployment-managed FILE_SHARE. */
@Component
public class DerivedDestinationDeliveryAdapter implements DerivedDestinationDeliveryPort {
    static final String SENSITIVITY_HEADER="X-LexaVault-Sensitivity-Level";
    static final String CASE_SENSITIVITY_HEADER="X-LexaVault-Case-Sensitivity-Level";
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(DerivedDestinationDeliveryAdapter.class);
    private final ObjectMapper mapper; private final HttpClient client;
    /** Hardening: secret references limited to approved names; the app's one rule and resolver. */
    private final com.securedoc.platform.infrastructure.secrets.IntegrationSecrets secrets;
    /** Task 0027: with export jobs on, one attempt per call; the export job spaces the tries. */
    private final boolean singleAttempt;
    @Autowired
    public DerivedDestinationDeliveryAdapter(ObjectMapper mapper,@org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-mode:}") String exportMode,
                                             com.securedoc.platform.infrastructure.secrets.IntegrationSecrets secrets){
        this(mapper,HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build(),
                com.securedoc.platform.application.pipeline.ExportMode.parse(exportMode)==com.securedoc.platform.application.pipeline.ExportMode.JOB,secrets);
    }
    public DerivedDestinationDeliveryAdapter(ObjectMapper mapper){this(mapper,HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build());}
    DerivedDestinationDeliveryAdapter(ObjectMapper mapper,HttpClient client){this(mapper,client,false);}
    DerivedDestinationDeliveryAdapter(ObjectMapper mapper,HttpClient client,boolean singleAttempt){this(mapper,client,singleAttempt,com.securedoc.platform.infrastructure.secrets.IntegrationSecrets.NONE);}
    DerivedDestinationDeliveryAdapter(ObjectMapper mapper,HttpClient client,boolean singleAttempt,com.securedoc.platform.infrastructure.secrets.IntegrationSecrets secrets){this.mapper=Objects.requireNonNull(mapper);this.client=Objects.requireNonNull(client);this.singleAttempt=singleAttempt;this.secrets=Objects.requireNonNull(secrets);}
    @Override public DeliveryReceipt deliver(IntegrationConnection c,DeliveryRequest request){
        validate(c); return switch(c.providerType()){case HTTP_API->deliverHttp(c,request);case FILE_SHARE->deliverFile(c,request);default->throw invalid("Unsupported derived delivery provider",null);};
    }
    @Override public void testConnection(IntegrationConnection c){
        validate(c); if(c.providerType()==IntegrationProviderType.FILE_SHARE){Path root=safeRoot(c);if(!Files.isDirectory(root)||!Files.isWritable(root))throw invalid("Derived file-share destination is not writable",null);return;}
        HttpRequest req=authorized(c,HttpRequest.newBuilder(endpoint(c)).timeout(Duration.ofSeconds(c.timeoutSeconds())).method("HEAD",HttpRequest.BodyPublishers.noBody())).build();
        HttpResponse<Void> resp=send(c,req,HttpResponse.BodyHandlers.discarding());int status=resp.statusCode();if(status==401||status==403||status==404||status>=500)throw failure(status>=500, status>=500?TechnicalFailureCode.DELIVERY_IO:TechnicalFailureCode.DELIVERY_DESTINATION_INVALID,"Derived HTTP destination health check failed",null);
    }
    private DeliveryReceipt deliverHttp(IntegrationConnection c,DeliveryRequest r){return withRetry(c,()->{
        HttpRequest.Builder b=authorized(c,HttpRequest.newBuilder(endpoint(c))).timeout(Duration.ofSeconds(c.timeoutSeconds()))
                .header("Content-Type",r.mimeType())
                .header("Idempotency-Key",r.sourceDerivedDocumentId())
                .header("X-Source-Derived-Document-Id",r.sourceDerivedDocumentId())
                .header("X-Original-File-Name",safeHeader(r.fileName()));
        if(r.sha256()!=null)b.header("X-Content-SHA256",r.sha256());
        // Task 0310 (Q3): the destination may refuse before the body is sent (a clear "not received"); off by default.
        if(c.derivedChecks()!=null&&c.derivedChecks().expectContinue())b.expectContinue(true);
        if(r.markerValue()!=null)b.header("X-Routing-Marker",safeHeader(r.markerValue()));
        addMetadataHeader(b,"X-LexaVault-Package-Id",r.metadata().get("packageId"));
        addMetadataHeader(b,"X-LexaVault-Source-Document-Id",r.metadata().get("sourceDocumentId"));
        addMetadataHeader(b,"X-LexaVault-Routing-Pages",r.metadata().get("pages"));
        addMetadataHeader(b,"X-LexaVault-Destination-Label",r.metadata().get("destinationLabel"));
        // Task 0021: the source document's level and the case level, as the source system set them.
        addMetadataHeader(b,SENSITIVITY_HEADER,r.metadata().get(DerivedDestinationDeliveryPort.SENSITIVITY_LEVEL));
        addMetadataHeader(b,CASE_SENSITIVITY_HEADER,r.metadata().get(DerivedDestinationDeliveryPort.CASE_SENSITIVITY_LEVEL));
        // Task 0310 (R14): whether any of the PDF went out (bytes handed to the client; a count, never the content).
        // Before that, nothing can have arrived; after it, a failure without a clear answer is "maybe received".
        BodyStarted started=new BodyStarted(r.contentSource());
        HttpResponse<String> resp;
        try{ resp=send(c,b.POST(HttpRequest.BodyPublishers.ofInputStream(started::open)).build(),HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)); }
        catch(TechnicalDependencyException e){ throw started.started()?maybeReceived("Derived destination gave no answer after the document was sent",e):e; }
        int status=resp.statusCode();
        if(status>=500&&started.started())throw maybeReceived("Derived destination failed after the document was sent",null).withDestinationCode(destinationCode(resp));
        try{ require2xx(status,"Derived HTTP delivery failed"); }
        catch(TechnicalDependencyException e){
            if(status!=429&&e.lvCode()==com.securedoc.platform.domain.error.LvErrorCode.DLV_007&&started.started())throw maybeReceived("Derived destination's answer was not clear",null).withDestinationCode(destinationCode(resp));
            throw com.securedoc.platform.infrastructure.delivery.RetryAfter.mark(e,resp).withDestinationCode(destinationCode(resp)); } // task 0028: a 429 keeps its Retry-After; task 0030: the destination's own code (safe pattern only)
        String ref=null;
        try{
            if(resp.body()!=null&&!resp.body().isBlank()){
                JsonNode j=mapper.readTree(resp.body());
                if(j.hasNonNull("receiptId"))ref=j.get("receiptId").asString("");
                else if(j.hasNonNull("documentId"))ref=j.get("documentId").asString("");
            }
        }catch(Exception e){
            throw maybeReceived("Derived destination returned an unreadable receipt",e); // task 0310: a 2xx, so it may have it
        }
        if(ref==null||ref.isBlank())throw maybeReceived("Derived destination did not return a durable receipt",null);
        return new DeliveryReceipt(ref,c.endpoint());});}
    /**
     * Task 0310 (R14): the destination's presence check, asked once after a maybe. Its path sits under the
     * connection's own address (same address rule and sign-in); any failure to get a clear answer is UNCLEAR.
     */
    @Override public DerivedDeliveryChecks.Presence checkPresence(IntegrationConnection c,String sourceDerivedDocumentId){
        validate(c);
        DerivedDeliveryChecks checks=c.derivedChecks();
        if(c.providerType()!=IntegrationProviderType.HTTP_API||checks==null||checks.presence()==null)return DerivedDeliveryChecks.Presence.NOT_SET_UP;
        DerivedDeliveryChecks.PresenceCheck p=checks.presence();
        try{
            URI uri=presenceUri(endpoint(c),p.pathFor(sourceDerivedDocumentId));
            HttpRequest req=authorized(c,HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(c.timeoutSeconds()))
                    .header("X-Source-Derived-Document-Id",sourceDerivedDocumentId).method(p.method(),HttpRequest.BodyPublishers.noBody())).build();
            int status=client.send(req,HttpResponse.BodyHandlers.discarding()).statusCode();
            return p.present().contains(status)?DerivedDeliveryChecks.Presence.PRESENT
                    :p.absent().contains(status)?DerivedDeliveryChecks.Presence.ABSENT:DerivedDeliveryChecks.Presence.UNCLEAR;
        }catch(InterruptedException e){Thread.currentThread().interrupt();return DerivedDeliveryChecks.Presence.UNCLEAR;}
        catch(IOException|RuntimeException e){
            log.debug("DERIVED_PRESENCE_CHECK_UNCLEAR connection={} type={}",c.id(),e.getClass().getSimpleName());
            return DerivedDeliveryChecks.Presence.UNCLEAR;
        }
    }
    /** Task 0310: the endpoint's scheme, host and path, then the check's path; no query, no fragment. */
    static URI presenceUri(URI endpoint,String path){
        String base=endpoint.getRawPath()==null?"":endpoint.getRawPath();
        while(base.endsWith("/"))base=base.substring(0,base.length()-1);
        try{return new URI(endpoint.getScheme(),endpoint.getRawAuthority(),base+path,null,null);}
        catch(java.net.URISyntaxException e){throw new IllegalArgumentException("Presence check address is not valid",e);}
    }

    /**
     * Task 0310 (R14): the body was sent (or the destination answered 2xx) and no clear answer came back: LV-DLV-017,
     * never retried blindly (the job sends it to IT, which reconciles it).
     */
    private TechnicalDependencyException maybeReceived(String msg,Throwable cause){
        return failure(false,TechnicalFailureCode.DELIVERY_IO,msg,cause).withLvCode(com.securedoc.platform.domain.error.LvErrorCode.DLV_017);
    }

    /** Task 0310: opens the content and notes whether any byte of it was read (handed to the HTTP client). */
    static final class BodyStarted{
        private final com.securedoc.platform.application.port.out.DerivedDestinationDeliveryPort.ContentSource source;
        private final java.util.concurrent.atomic.AtomicBoolean started=new java.util.concurrent.atomic.AtomicBoolean();
        BodyStarted(com.securedoc.platform.application.port.out.DerivedDestinationDeliveryPort.ContentSource source){this.source=source;}
        boolean started(){return started.get();}
        InputStream open(){
            InputStream in=source.open();
            return new java.io.FilterInputStream(in){
                @Override public int read() throws IOException{int v=super.read();if(v>=0)started.set(true);return v;}
                @Override public int read(byte[] buf,int off,int len) throws IOException{int n=super.read(buf,off,len);if(n>0)started.set(true);return n;}
            };
        }
    }

    private DeliveryReceipt deliverFile(IntegrationConnection c,DeliveryRequest r){
        Path root=safeRoot(c);String name=r.sourceDerivedDocumentId()+"__"+sanitize(r.fileName());Path target=root.resolve(name).normalize();if(!target.startsWith(root))throw invalid("Derived file path escaped configured root",null);
        Path temp=null;
        try{
            Files.createDirectories(root);
            // The split is written under a name of its own delivery (.lexavault-<id>.tmp), then renamed. A server killed
            // in between leaves it there: the next attempt writes over it, and once the delivery has ended the delivery
            // leftover clean-up removes it (DerivedFolderLeftoverAdapter). Never a random name no one can trace.
            temp=leftoverName(root,r.sourceDerivedDocumentId());
            try(InputStream in=r.contentSource().open();
                FileChannel channel=openOwnerOnly(temp);
                OutputStream out=Channels.newOutputStream(channel)){
                in.transferTo(out);
                out.flush();
                channel.force(true);
            }
            try{
                try{Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
                catch(AtomicMoveNotSupportedException e){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}
            }catch(IOException moveFailed){
                // Task 0310 (R14): the move may have happened before it failed. The file there, whole: received;
                // otherwise nothing of this attempt is there (the copy stayed in the temp file, removed below).
                if(!Files.exists(temp,LinkOption.NOFOLLOW_LINKS)&&wholeThere(target,r.sizeBytes())){
                    temp=null;
                    return new DeliveryReceipt(r.sourceDerivedDocumentId(),"file-share:"+r.sourceDerivedDocumentId());
                }
                throw moveFailed;
            }
            temp=null;
            forceDirectory(c,root);
            // Task 0023 (B4, #222): the receipt names the delivery by its id only. The file name and the share
            // path stay on the share; they are not stored in the delivery row or returned by the API.
            return new DeliveryReceipt(r.sourceDerivedDocumentId(),"file-share:"+r.sourceDerivedDocumentId());
        }catch(IOException e){throw failure(true,TechnicalFailureCode.DELIVERY_IO,"Derived file-share delivery failed",e);}
        finally{if(temp!=null)deleteTempBestEffort(c,r,temp);}
    }
    /** Task 0310: the delivered file is at its place with the size sent (no link followed). */
    static boolean wholeThere(Path target,long size){
        try{return Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS)&&(size<=0||Files.size(target)==size);}
        catch(IOException unreadable){return false;}
    }
    /** A temp file left after a failure holds redacted output: remove it, and log the delivery id (never the path) if that fails. */
    private void deleteTempBestEffort(IntegrationConnection c,DeliveryRequest r,Path temp){
        try{Files.deleteIfExists(temp);}
        catch(IOException e){log.warn("DERIVED_FILE_SHARE_TEMP_CLEANUP_FAILED connection={} derivedDocument={} type={}",c.id(),r.sourceDerivedDocumentId(),e.getClass().getSimpleName());}
    }
    /** Task 0030: the {@code code} field of a JSON answer, or null when there is none or it can't be read. */
    private String destinationCode(HttpResponse<String> resp){
        if(resp.body()==null||resp.body().isBlank())return null;
        try{JsonNode code=mapper.readTree(resp.body()).get("code");return code==null||code.isNull()||!code.isValueNode()?null:code.asString();}
        catch(Exception unreadable){return null;}
    }
    private void addMetadataHeader(HttpRequest.Builder b,String name,String value){if(value!=null&&!value.isBlank())b.header(name,safeHeader(value));}
    private void forceDirectory(IntegrationConnection c,Path root){try(FileChannel dir=FileChannel.open(root,StandardOpenOption.READ)){dir.force(true);}catch(IOException|UnsupportedOperationException e){/* best-effort directory metadata sync after file fsync + move (Windows cannot open a directory) */log.debug("DERIVED_FILE_SHARE_DIRECTORY_SYNC_SKIPPED connection={} type={}",c.id(),e.getClass().getSimpleName());}}
    private void validate(IntegrationConnection c){if(c==null||!c.enabled()||c.purpose()!=IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY||c.direction()!=IntegrationDirection.OUTBOUND)throw invalid("Connection is not an enabled derived-document destination",null);if(c.providerType()!=IntegrationProviderType.HTTP_API&&c.providerType()!=IntegrationProviderType.FILE_SHARE)throw invalid("Unsupported derived-document provider",null);}
    private URI endpoint(IntegrationConnection c){try{URI u=URI.create(c.endpoint());if(!"http".equalsIgnoreCase(u.getScheme())&&!"https".equalsIgnoreCase(u.getScheme()))throw new IllegalArgumentException();}catch(Exception e){throw invalid("Derived HTTP endpoint is invalid",e);}
        // Hardening (task 0110): outbound addresses limited, checked again after the name is resolved.
        if(com.securedoc.platform.application.integration.OutboundAddressRule.check(c.endpoint(),c.allowedHosts(),resolver).isPresent())
            throw invalid("Derived HTTP endpoint is not allowed",null).withLvCode(com.securedoc.platform.domain.error.LvErrorCode.CFG_003);
        return URI.create(c.endpoint());}
    /** Test seam (task 0145): how host names are resolved for the address rule; the system resolver outside tests. */
    static volatile com.securedoc.platform.application.integration.OutboundAddressRule.Resolver resolver=com.securedoc.platform.application.integration.OutboundAddressRule.SYSTEM;
    /** The split's in-progress name in {@code root}: {@code .lexavault-<source derived document id>.tmp}. */
    Path leftoverName(Path root,String sourceDerivedDocumentId){
        if(sourceDerivedDocumentId==null||!LEFTOVER_ID.matcher(sourceDerivedDocumentId).matches())throw invalid("Derived document id is not a safe file name",null);
        Path temp=root.resolve(LEFTOVER_PREFIX+sourceDerivedDocumentId+LEFTOVER_SUFFIX).normalize();
        if(!root.equals(temp.getParent()))throw invalid("Derived file path escaped configured root",null);
        return temp;
    }
    /**
     * Opens the split's in-progress file for writing, without following links: on a file system with POSIX permissions
     * for this account only ({@code rw-------}), as the temp file it replaced was. A leftover written over gets the
     * same permissions before anything is written. The delivered file keeps them through the rename.
     */
    static FileChannel openOwnerOnly(Path temp)throws IOException{
        boolean posix=temp.getFileSystem().supportedFileAttributeViews().contains("posix");
        Set<OpenOption> options=Set.of(StandardOpenOption.CREATE,StandardOpenOption.WRITE,StandardOpenOption.TRUNCATE_EXISTING,LinkOption.NOFOLLOW_LINKS);
        FileChannel channel=posix
                ?FileChannel.open(temp,options,java.nio.file.attribute.PosixFilePermissions.asFileAttribute(OWNER_ONLY))
                :FileChannel.open(temp,options);
        try{
            if(posix)Files.setPosixFilePermissions(temp,OWNER_ONLY);
            return channel;
        }catch(IOException|RuntimeException e){channel.close();throw e;}
    }
    private static final Set<java.nio.file.attribute.PosixFilePermission> OWNER_ONLY=
            java.nio.file.attribute.PosixFilePermissions.fromString("rw-------");
    public static final String LEFTOVER_PREFIX=".lexavault-";
    public static final String LEFTOVER_SUFFIX=".tmp";
    public static final java.util.regex.Pattern LEFTOVER_ID=java.util.regex.Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,119}");
    private Path safeRoot(IntegrationConnection c){try{return Path.of(c.fileShareRoot()).toAbsolutePath().normalize();}catch(Exception e){throw invalid("Derived file-share root is invalid",e);}}
    private HttpRequest.Builder authorized(IntegrationConnection c,HttpRequest.Builder b){if(c.authenticationType()==IntegrationAuthenticationType.NONE||c.authenticationType()==IntegrationAuthenticationType.MTLS)return b;String secret=secret(c);return switch(c.authenticationType()){case BASIC->b.header("Authorization","Basic "+Base64.getEncoder().encodeToString(secret.getBytes(StandardCharsets.UTF_8)));case API_KEY->b.header("X-API-Key",secret);case JWT->b.header("Authorization","Bearer "+secret);case OAUTH2_CLIENT_CREDENTIALS->throw invalid("Derived V1 authentication type requires a provider-specific connector",null);case MTLS->b;case NONE->b;};}
    private String secret(IntegrationConnection c){try{return secrets.read(c);}catch(com.securedoc.platform.infrastructure.secrets.IntegrationSecrets.NotRead e){throw invalid(e.getMessage(),null).withLvCode(com.securedoc.platform.domain.error.LvErrorCode.DLV_005);}}
    private <T> HttpResponse<T> send(IntegrationConnection c,HttpRequest req,HttpResponse.BodyHandler<T> h){
        try{return clientFor(c).send(req,h);}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw failure(true,TechnicalFailureCode.DELIVERY_IO,"Derived delivery interrupted",e);}
        catch(IOException e){
            // Task 0309: a secure connection that failed while presenting a certificate: most often the destination refused it.
            if(c.presentsClientCertificate()&&com.securedoc.platform.infrastructure.certificates.ConnectionCertificates.handshakeFailed(e))
                throw failure(false,TechnicalFailureCode.DELIVERY_DESTINATION_INVALID,"The destination refused the client certificate",null).withLvCode(com.securedoc.platform.domain.error.LvErrorCode.CFG_017);
            throw failure(true,TechnicalFailureCode.DELIVERY_IO,"Derived destination unavailable",e);
        }
    }
    /** Task 0309: the connections' client certificates (null: none can be presented, so MTLS and "also" are refused). */
    private com.securedoc.platform.infrastructure.certificates.ConnectionCertificates certificates;
    @Autowired(required=false)
    void setCertificates(com.securedoc.platform.infrastructure.certificates.ConnectionCertificates certificates){this.certificates=certificates;}
    DerivedDestinationDeliveryAdapter withCertificates(com.securedoc.platform.infrastructure.certificates.ConnectionCertificates certificates){this.certificates=certificates;return this;}
    /** The client for this connection: one presenting its current client certificate when it asks for one. */
    private HttpClient clientFor(IntegrationConnection c){
        if(!c.presentsClientCertificate())return client;
        if(certificates==null)throw invalid("Client certificates need the app's certificate store",null).withLvCode(com.securedoc.platform.domain.error.LvErrorCode.CFG_016);
        try{return certificates.client(c);}
        catch(com.securedoc.platform.application.port.out.ClientCertificatePort.Refused e){throw invalid("The client certificate can't be used: "+e.code(),null).withLvCode(com.securedoc.platform.domain.error.LvErrorCode.CFG_016);}
    }
    private <T>T withRetry(IntegrationConnection c,java.util.function.Supplier<T> op){TechnicalDependencyException last=null;int max=singleAttempt||com.securedoc.platform.application.pipeline.ExportJobAttempt.running()?1:Math.max(1,c.retryMaxAttempts()+1);for(int i=1;i<=max;i++){try{return op.get();}catch(TechnicalDependencyException e){last=e;if(!e.retryable()||i==max)throw e.withAttempts(i);try{Thread.sleep(Math.min(1000L*i,3000L));}catch(InterruptedException x){Thread.currentThread().interrupt();throw e.withAttempts(i);}}}throw last;}
    private void require2xx(int status,String message){if(status<200||status>=300){boolean retry=status==429||status>=500;throw failure(retry,retry?TechnicalFailureCode.DELIVERY_IO:TechnicalFailureCode.DELIVERY_DESTINATION_INVALID,message,null).withLvCode(status==401||status==403?com.securedoc.platform.domain.error.LvErrorCode.DLV_005:retry?com.securedoc.platform.domain.error.LvErrorCode.DLV_002:status>=400?com.securedoc.platform.domain.error.LvErrorCode.DLV_004:com.securedoc.platform.domain.error.LvErrorCode.DLV_007);}}
    private TechnicalDependencyException invalid(String msg,Throwable cause){return failure(false,TechnicalFailureCode.DELIVERY_DESTINATION_INVALID,msg,cause);}private TechnicalDependencyException failure(boolean retryable,TechnicalFailureCode code,String msg,Throwable cause){return new TechnicalDependencyException(TechnicalDependency.DELIVERY,code,retryable,msg,cause);}
    private String sanitize(String s){String x=s==null?"document.pdf":s.replaceAll("[^A-Za-z0-9._-]+","_");return x.isBlank()?"document.pdf":x;}private String safeHeader(String s){return (s==null?"":s).replace("\r","_").replace("\n","_");}
}
