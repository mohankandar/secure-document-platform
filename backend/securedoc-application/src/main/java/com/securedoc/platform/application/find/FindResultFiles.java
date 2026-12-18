package com.securedoc.platform.application.find;

import com.securedoc.platform.application.pipeline.PageBatch;
import com.securedoc.platform.application.pipeline.PageBatchCommand;
import com.securedoc.platform.application.pipeline.PageBatchFiles;
import com.securedoc.platform.application.port.out.FindParts;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.find.FindResult;
import com.securedoc.platform.domain.find.FindResult.Outcome;
import com.securedoc.platform.domain.find.FindResult.Seen;
import com.securedoc.platform.domain.find.FindResult.Source;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Find's files, stored like every other file of the document (encrypted with the customer's keys, deleted with the
 * case): a staged search's parts ({@link ArtifactType#FIND_PART}, until it completes) and the document's FindResult
 * ({@link ArtifactType#FIND_RESULT}, kept with the case). Each is read back through FindResult's own checks, so what
 * comes back can only be kinds, pages, boxes and codes. A file that is changed, or a second FindResult, is refused.
 */
public final class FindResultFiles implements FindParts {

    /** 2: the search record's id follows the format number. A file of another format is refused. */
    private static final int BODY = 2;

    private final PageBatchFiles files;

    public FindResultFiles(PageBatchFiles files) {
        this.files = Objects.requireNonNull(files);
    }

    @Override
    public void save(PageBatchCommand batch, List<Seen> visible) {
        files.discardBatch(ArtifactType.FIND_PART, batch);
        files.save(ArtifactType.FIND_PART, batch, out -> writeSeen(out, visible));
    }

    @Override
    public List<Seen> all(TenantId tenant, DocumentId document) {
        return files.loadAll(ArtifactType.FIND_PART, document, tenant, FindResultFiles::readSeen).stream()
                .flatMap(List::stream).toList();
    }

    @Override
    public void clear(TenantId tenant, DocumentId document) {
        files.discard(ArtifactType.FIND_PART, document, tenant);
    }

    /** The document's FindResult, replacing the one kept before; one without its search record is refused. */
    public void keep(PackageId caseId, TenantId tenant, CorrelationId correlation, FindResult result) {
        if (result.searchRecord() == null) {
            throw new IllegalArgumentException("A FindResult is kept only with the record of what searched it");
        }
        files.discard(ArtifactType.FIND_RESULT, result.document(), tenant);
        files.save(ArtifactType.FIND_RESULT, new PageBatchCommand(new PageBatch(UUID.randomUUID(), 1, 1),
                result.document(), caseId, tenant, correlation), out -> write(out, result));
    }

    /** The document's kept FindResult; empty when it has none (searched before results were kept). */
    public Optional<FindResult> kept(TenantId tenant, DocumentId document) {
        List<FindResult> kept = files.loadAll(ArtifactType.FIND_RESULT, document, tenant, in -> read(in, document));
        if (kept.size() > 1) throw new IllegalStateException("A document has more than one FindResult");
        return kept.stream().findFirst();
    }

    static void write(DataOutputStream out, FindResult result) throws IOException {
        out.writeInt(BODY);
        out.writeBoolean(result.searchRecord() != null);
        if (result.searchRecord() != null) {
            out.writeLong(result.searchRecord().getMostSignificantBits());
            out.writeLong(result.searchRecord().getLeastSignificantBits());
        }
        out.writeBoolean(result.kindsListVersion() != null);
        if (result.kindsListVersion() != null) PageBatchFiles.writeText(out, result.kindsListVersion());
        out.writeInt(result.versions().size());
        for (Map.Entry<String, String> version : result.versions().entrySet()) {
            PageBatchFiles.writeText(out, version.getKey());
            PageBatchFiles.writeText(out, version.getValue());
        }
        writeSeen(out, result.seen());
    }

    static FindResult read(DataInputStream in, DocumentId document) throws IOException {
        if (in.readInt() != BODY) throw new IllegalStateException("Unknown FindResult format");
        UUID record = in.readBoolean() ? new UUID(in.readLong(), in.readLong()) : null;
        String kindsList = in.readBoolean() ? PageBatchFiles.readText(in) : null;
        Map<String, String> versions = new TreeMap<>();
        int count = in.readInt();
        for (int i = 0; i < count; i++) versions.put(PageBatchFiles.readText(in), PageBatchFiles.readText(in));
        return new FindResult(document, kindsList, versions, readSeen(in), record);
    }

    static void writeSeen(DataOutputStream out, List<Seen> seen) throws IOException {
        out.writeInt(seen.size());
        for (Seen s : seen) {
            out.writeInt(s.page());
            PageBatchFiles.writeText(out, s.kind().name());
            out.writeBoolean(s.box() != null);
            if (s.box() != null) {
                out.writeDouble(s.box().left());
                out.writeDouble(s.box().top());
                out.writeDouble(s.box().width());
                out.writeDouble(s.box().height());
            }
            PageBatchFiles.writeText(out, s.outcome().name());
            out.writeBoolean(s.reason() != null);
            if (s.reason() != null) PageBatchFiles.writeText(out, s.reason());
            PageBatchFiles.writeText(out, s.source().name());
            out.writeBoolean(s.keepLastFour());
        }
    }

    static List<Seen> readSeen(DataInputStream in) throws IOException {
        int count = in.readInt();
        List<Seen> seen = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int page = in.readInt();
            EntityType kind = EntityType.valueOf(PageBatchFiles.readText(in));
            BoundingBox box = in.readBoolean()
                    ? new BoundingBox(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble()) : null;
            Outcome outcome = Outcome.valueOf(PageBatchFiles.readText(in));
            String reason = in.readBoolean() ? PageBatchFiles.readText(in) : null;
            Source source = Source.valueOf(PageBatchFiles.readText(in));
            seen.add(new Seen(page, kind, box, outcome, reason, source, in.readBoolean()));
        }
        return seen;
    }
}
