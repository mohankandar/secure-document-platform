package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.finding.CandidateEvidence;

import com.securedoc.platform.application.pipeline.PageBatch;
import com.securedoc.platform.application.pipeline.PageBatchFiles;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Task 0049: the findings of a document's page batches: their file form (places, kinds, confidence and detector; never
 * a value or text, as findings themselves) and their merging. Pages two batches share were searched twice; their
 * findings become one per place, as Find merges duplicates within one run.
 */
final class PageBatchFindings {

    /** A finding before the entity's confidence policy. */
    record Candidate(EntityType type, FindingLocation location, double confidence, DetectorSource source,
                     FindingOrigin origin, com.securedoc.platform.domain.finding.FindingPlacement placement,
                     String valueFingerprint, String kindKey, CandidateEvidence evidence) {
        /** Task 0318: no evidence record. */
        Candidate(EntityType type, FindingLocation location, double confidence, DetectorSource source, FindingOrigin origin,
                  com.securedoc.platform.domain.finding.FindingPlacement placement, String valueFingerprint, String kindKey) {
            this(type, location, confidence, source, origin, placement, valueFingerprint, kindKey, null);
        }

        /** Task 0317: no kind key (every built-in kind). */
        Candidate(EntityType type, FindingLocation location, double confidence, DetectorSource source, FindingOrigin origin,
                  com.securedoc.platform.domain.finding.FindingPlacement placement, String valueFingerprint) {
            this(type, location, confidence, source, origin, placement, valueFingerprint, null);
        }

        /** Task 0313: no fingerprint (every finding but an SSN's or ITIN's, and any before task 0313). */
        Candidate(EntityType type, FindingLocation location, double confidence, DetectorSource source, FindingOrigin origin,
                  com.securedoc.platform.domain.finding.FindingPlacement placement) {
            this(type, location, confidence, source, origin, placement, null);
        }

        /** Task 0105: placement null: decided when the finding is saved, from its origin. */
        Candidate(EntityType type, FindingLocation location, double confidence, DetectorSource source, FindingOrigin origin) {
            this(type, location, confidence, source, origin, null);
        }

        static Candidate of(Finding finding) {
            return new Candidate(finding.entityType(), finding.location(), finding.confidence().value(),
                    finding.detectorSource(), finding.origin(), finding.placement(), finding.valueFingerprint(),
                    finding.entityType() == EntityType.CUSTOM && !finding.kind().equals(EntityType.CUSTOM.name())
                            ? finding.kind() : null, finding.evidence());
        }

        /** No offsets and no box: a page-level finding for a person. */
        boolean unlocated() {
            return location.startOffset() == location.endOffset() && !location.hasBoundingBox();
        }

        boolean samePlace(Candidate other) {
            return type == other.type && java.util.Objects.equals(kindKey, other.kindKey) && location.pageNumber() == other.location.pageNumber()
                    && location.startOffset() < other.location.endOffset()
                    && other.location.startOffset() < location.endOffset();
        }
    }

    /** One batch's result. {@code policyStamp}: the kinds it looked for. {@code models}: the AI models asked. */
    record Result(String policyStamp, int unlocatedSemantic, List<Candidate> candidates, List<AiModel> models,
                  List<ReleasedValues.Release> releases) {
        Result {
            releases = releases == null ? List.of() : List.copyOf(releases);
        }

        Result(String policyStamp, int unlocatedSemantic, List<Candidate> candidates, List<AiModel> models) {
            this(policyStamp, unlocatedSemantic, candidates, models, List.of());
        }
    }

    private PageBatchFindings() {
    }

    static void write(DataOutputStream out, Result result) throws IOException {
        PageBatchFiles.writeText(out, result.policyStamp());
        out.writeInt(result.unlocatedSemantic());
        out.writeInt(result.candidates().size());
        for (Candidate c : result.candidates()) {
            PageBatchFiles.writeText(out, c.type().name());
            out.writeInt(c.location().pageNumber());
            out.writeInt(c.location().startOffset());
            out.writeInt(c.location().endOffset());
            BoundingBox box = c.location().boundingBox();
            out.writeBoolean(box != null);
            if (box != null) {
                out.writeDouble(box.left());
                out.writeDouble(box.top());
                out.writeDouble(box.width());
                out.writeDouble(box.height());
            }
            out.writeDouble(c.confidence());
            PageBatchFiles.writeText(out, c.source().detectorName());
            PageBatchFiles.writeText(out, c.source().version());
        }
        // Task 0064: at the end, so a result written before it can still be read.
        for (Candidate c : result.candidates()) {
            PageBatchFiles.writeText(out, orEmpty(c.origin().encodePaths()));
            PageBatchFiles.writeText(out, orEmpty(c.origin().encodeModels()));
        }
        PageBatchFiles.writeText(out, orEmpty(FindingOrigin.encodeModels(result.models())));
        // Task 0105: at the end, so a result written before it can still be read.
        for (Candidate c : result.candidates()) {
            PageBatchFiles.writeText(out, c.placement() == null ? "" : c.placement().encode());
        }
        // Task 0313: at the end, so a result written before it can still be read.
        for (Candidate c : result.candidates()) {
            PageBatchFiles.writeText(out, orEmpty(c.valueFingerprint()));
        }
        // Task 0317: at the end, so a result written before it can still be read.
        for (Candidate c : result.candidates()) {
            PageBatchFiles.writeText(out, orEmpty(c.kindKey()));
        }
        // Task 0318: at the end, so a result written before it can still be read.
        for (Candidate c : result.candidates()) {
            PageBatchFiles.writeText(out, c.evidence() == null ? "" : c.evidence().encode());
        }
        // W10 (ssn-named-kind-quote, design chat 16:41): the batch's releases, at the end, so a result written before
        // it can still be read.
        ReleasedValues.write(out, result.releases());
    }

    private static String orEmpty(String text) {
        return text == null ? "" : text;
    }

    static Result read(DataInputStream in) throws IOException {
        String stamp = PageBatchFiles.readText(in);
        int unlocated = in.readInt();
        int count = in.readInt();
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            EntityType type = EntityType.valueOf(PageBatchFiles.readText(in));
            int page = in.readInt();
            int start = in.readInt();
            int end = in.readInt();
            BoundingBox box = in.readBoolean()
                    ? BoundingBox.of(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble()) : null;
            double confidence = Confidence.of(in.readDouble()).value();
            candidates.add(new Candidate(type, new FindingLocation(page, start, end, box), confidence,
                    new DetectorSource(PageBatchFiles.readText(in), PageBatchFiles.readText(in)),
                    FindingOrigin.NOT_RECORDED));
        }
        List<AiModel> models = List.of();
        if (in.available() > 0) {
            for (int i = 0; i < count; i++) {
                Candidate c = candidates.get(i);
                candidates.set(i, new Candidate(c.type(), c.location(), c.confidence(), c.source(),
                        FindingOrigin.decode(PageBatchFiles.readText(in), PageBatchFiles.readText(in))));
            }
            models = FindingOrigin.decodeModels(PageBatchFiles.readText(in));
        }
        if (in.available() > 0) {
            for (int i = 0; i < count; i++) {
                Candidate c = candidates.get(i);
                candidates.set(i, new Candidate(c.type(), c.location(), c.confidence(), c.source(), c.origin(),
                        com.securedoc.platform.domain.finding.FindingPlacement.decode(PageBatchFiles.readText(in))));
            }
        }
        if (in.available() > 0) {
            for (int i = 0; i < count; i++) {
                Candidate c = candidates.get(i);
                String fingerprint = PageBatchFiles.readText(in);
                candidates.set(i, new Candidate(c.type(), c.location(), c.confidence(), c.source(), c.origin(),
                        c.placement(), fingerprint.isEmpty() ? null : fingerprint));
            }
        }
        if (in.available() > 0) {
            for (int i = 0; i < count; i++) {
                Candidate c = candidates.get(i);
                String key = PageBatchFiles.readText(in);
                candidates.set(i, new Candidate(c.type(), c.location(), c.confidence(), c.source(), c.origin(),
                        c.placement(), c.valueFingerprint(), key.isEmpty() ? null : key));
            }
        }
        if (in.available() > 0) {
            for (int i = 0; i < count; i++) {
                Candidate c = candidates.get(i);
                CandidateEvidence evidence = CandidateEvidence.decode(PageBatchFiles.readText(in));
                candidates.set(i, new Candidate(c.type(), c.location(), c.confidence(), c.source(), c.origin(),
                        c.placement(), c.valueFingerprint(), c.kindKey(), evidence));
            }
        }
        List<ReleasedValues.Release> releases = in.available() > 0 ? ReleasedValues.read(in) : List.of();
        return new Result(stamp, unlocated, candidates, models, releases);
    }

    /**
     * The document's findings. Two findings of one kind whose places overlap are one ({@link #union}): its place is the
     * union of both, so the box never covers less than either, and the stricter outcome wins. The second batch is not
     * independent evidence, so agreement gives no confidence boost. Findings without a place cannot be
     * compared by place: of a page that several batches searched, the batch with the most of a kind and detector
     * counts (one batch's findings are never all dropped, and one finding is not counted twice).
     */
    static List<Candidate> merge(List<PageBatch> batches, List<Result> results) {
        if (batches.size() != results.size()) throw new IllegalArgumentException("One result per batch");
        List<Candidate> located = new ArrayList<>();
        Map<Unlocated, List<Candidate>> unlocated = new LinkedHashMap<>();
        for (int b = 0; b < results.size(); b++) {
            PageBatch batch = batches.get(b);
            Map<Unlocated, List<Candidate>> ofBatch = new LinkedHashMap<>();
            for (Candidate candidate : results.get(b).candidates()) {
                if (!batch.covers(candidate.location().pageNumber())) {
                    throw new IllegalStateException("A page batch result has a finding on a page it did not search");
                }
                if (candidate.unlocated()) {
                    ofBatch.computeIfAbsent(new Unlocated(candidate.type(), candidate.kindKey(), candidate.location().pageNumber(),
                            candidate.source().detectorName()), key -> new ArrayList<>()).add(candidate);
                } else {
                    addLocated(located, candidate);
                }
            }
            ofBatch.forEach((key, found) -> unlocated.merge(key, found, (a, c) -> c.size() > a.size() ? c : a));
        }
        List<Candidate> merged = new ArrayList<>(located);
        merged.sort(Comparator.comparingInt((Candidate c) -> c.location().pageNumber())
                .thenComparingInt(c -> c.location().startOffset())
                .thenComparingInt(c -> c.location().endOffset()));
        unlocated.values().forEach(merged::addAll);
        return merged;
    }

    private record Unlocated(EntityType type, String kindKey, int page, String detector) { }

    /** A union can reach a further finding, so it is compared again until nothing overlaps. */
    private static void addLocated(List<Candidate> located, Candidate added) {
        Candidate candidate = added;
        for (int i = 0; i < located.size(); ) {
            if (located.get(i).samePlace(candidate)) {
                candidate = union(located.remove(i), candidate);
                i = 0;
            } else {
                i++;
            }
        }
        located.add(candidate);
    }

    /**
     * Two candidates at one place become one. The stricter wins, never the higher score: a placement with a reason for a
     * person over one without (with both or neither, the first). The merged item goes to a person when either did, and
     * then keeps a box when either has one, so the cover after review has its place. An item covered without a person
     * needs both boxes, so it never covers only part of the value. The score is kept as the higher number, for the log.
     */
    private static Candidate union(Candidate a, Candidate b) {
        Candidate stricter = hasReason(b) && !hasReason(a) ? b : a;
        Candidate other = stricter == a ? b : a;
        BoundingBox boxA = a.location().boundingBox();
        BoundingBox boxB = b.location().boundingBox();
        BoundingBox box = union(boxA, boxB);
        if (box == null && hasReason(stricter)) box = boxA != null ? boxA : boxB;
        FindingLocation place = new FindingLocation(a.location().pageNumber(),
                Math.min(a.location().startOffset(), b.location().startOffset()),
                Math.max(a.location().endOffset(), b.location().endOffset()), box);
        return new Candidate(a.type(), place, Math.max(a.confidence(), b.confidence()), stricter.source(),
                a.origin().with(b.origin()), stricter.placement() != null ? stricter.placement() : other.placement(),
                fingerprint(a, b), a.kindKey(), stricter.evidence() != null ? stricter.evidence() : other.evidence());
    }

    private static boolean hasReason(Candidate c) {
        return c.placement() != null && c.placement().reason() != null;
    }

    /**
     * Task 0313: one of the two's fingerprint. The same digits, one a business hold and one not: not a business hold.
     * Different digits: none, and an SSN or ITIN without one keeps every hold of the case (fail closed).
     */
    static String fingerprint(Candidate a, Candidate b) {
        String fa = a.valueFingerprint();
        String fb = b.valueFingerprint();
        if (fa == null) return fb;
        if (fb == null || fa.equals(fb)) return fa;
        String plainA = fa.startsWith(CaseBusinessNumbers.BUSINESS) ? fa.substring(CaseBusinessNumbers.BUSINESS.length()) : fa;
        String plainB = fb.startsWith(CaseBusinessNumbers.BUSINESS) ? fb.substring(CaseBusinessNumbers.BUSINESS.length()) : fb;
        return plainA.equals(plainB) ? plainA : null;
    }

    private static BoundingBox union(BoundingBox a, BoundingBox b) {
        // A place without a box cannot be redacted on its own: without both boxes the union has none (a person looks).
        if (a == null || b == null) return null;
        if (a.equals(b)) return a;
        double left = Math.min(a.left(), b.left());
        double top = Math.min(a.top(), b.top());
        double right = Math.min(1.0, Math.max(a.left() + a.width(), b.left() + b.width()));
        double bottom = Math.min(1.0, Math.max(a.top() + a.height(), b.top() + b.height()));
        double width = right - left;
        double height = bottom - top;
        // Rounding must not push the box over the page edge.
        if (left + width > 1.0) width = Math.nextDown(width);
        if (top + height > 1.0) height = Math.nextDown(height);
        return BoundingBox.of(left, top, width, height);
    }
}
