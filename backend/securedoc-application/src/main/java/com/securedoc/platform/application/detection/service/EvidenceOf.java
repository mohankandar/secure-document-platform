package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.kinds.ProofCheck;
import com.securedoc.platform.application.detection.kinds.ProofChecks;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.domain.finding.CandidateEvidence;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.kinds.KindsList;
import com.securedoc.platform.domain.kinds.ShapeNotation;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Task 0318: the evidence record of a candidate found in a page's text, from what the find step already knows. The
 * value is read from the page in memory for the shape and proof only and never leaves this class. What the find step
 * does not know (layout before 0295, repeats before the case gate, a labeller) stays unknown.
 */
public final class EvidenceOf {

    private EvidenceOf() {
    }

    /** What the find step knows about one candidate. */
    record Known(String kind, PageText page, int start, int end, FindingPlacement placement, String detectorVersion,
                 boolean byModel, boolean aiAsked, boolean aiNotRead, boolean businessHold) { }

    static CandidateEvidence text(KindsList list, Known k, LocalDate today) {
        CandidateEvidence e = CandidateEvidence.UNKNOWN;
        String value = value(k.page(), k.start(), k.end());
        Optional<KindsList.Kind> kind = list.kind(k.kind());
        if (kind.isPresent() && value != null) {
            e = e.withShape(shape(kind.get(), value));
            ProofCheck.Result proof = ProofChecks.check(kind.get().proofs(), value, today);
            String check = kind.get().proofs().stream().filter(n -> !n.equals("label-only") && !n.equals("none"))
                    .findFirst().orElse(null);
            e = e.withProof(proof(proof), check);
        }
        boolean labelled = (k.placement() != null && k.placement().labelWords() != null)
                || (k.detectorVersion() != null && k.detectorVersion().contains(";label=OWN"));
        e = e.withWordsFor(labelled ? CandidateEvidence.WordsFor.OWN : CandidateEvidence.WordsFor.NONE);
        e = e.withWordsAgainst(k.businessHold() ? CandidateEvidence.WordsAgainst.OTHER_LABEL
                : CandidateEvidence.WordsAgainst.NONE);
        CandidateEvidence.Reader reader = reader(k.placement());
        if (reader == CandidateEvidence.Reader.FORM_FIELD) e = e.withLayout(CandidateEvidence.Layout.FORM_FIELD);
        Double quality = reader == CandidateEvidence.Reader.OCR
                ? FindingLocationMapper.resolveSpanConfidence(k.page(), k.start(), k.end()).orElse(null) : null;
        e = e.withReading(reader, quality);
        return e.withAi(k.aiNotRead() ? CandidateEvidence.Ai.NOT_READ
                : k.byModel() ? CandidateEvidence.Ai.AGREED
                : k.aiAsked() ? CandidateEvidence.Ai.DISAGREED : CandidateEvidence.Ai.NOT_ASKED);
    }

    /**
     * The record of a finding with no text to check (read on the page image, an AI answer with no place, a page for a
     * person): its reader, its own label, picture kinds' layout and whether an AI found it. Shape and proof stay unknown.
     */
    public static CandidateEvidence placed(com.securedoc.platform.domain.finding.Finding f) {
        CandidateEvidence e = CandidateEvidence.UNKNOWN;
        FindingPlacement p = f.placement();
        e = e.withWordsFor(p != null && p.labelWords() != null ? CandidateEvidence.WordsFor.OWN
                : CandidateEvidence.WordsFor.UNKNOWN);
        e = e.withReading(reader(p), null);
        if (f.entityType() == com.securedoc.platform.domain.finding.EntityType.SIGNATURE
                || f.entityType() == com.securedoc.platform.domain.finding.EntityType.FACE_PHOTO) {
            e = e.withLayout(CandidateEvidence.Layout.PICTURE);
        }
        return e.withAi(f.origin().models().isEmpty() ? CandidateEvidence.Ai.UNKNOWN : CandidateEvidence.Ai.AGREED);
    }

    private static String value(PageText page, int start, int end) {
        if (page == null || page.text() == null || start < 0 || end <= start || end > page.text().length()) return null;
        return page.text().substring(start, end);
    }

    private static CandidateEvidence.Shape shape(KindsList.Kind kind, String value) {
        if (kind.shapes().isEmpty()) return CandidateEvidence.Shape.UNKNOWN;
        for (String shape : kind.shapes()) {
            if (ShapeNotation.compile(shape).matcher(value).matches()) return CandidateEvidence.Shape.MATCHED;
        }
        return CandidateEvidence.Shape.NONE;
    }

    private static CandidateEvidence.Proof proof(ProofCheck.Result r) {
        return switch (r) {
            case PASSED -> CandidateEvidence.Proof.PASSED;
            case FAILED -> CandidateEvidence.Proof.FAILED;
            case MASKED -> CandidateEvidence.Proof.MASKED;
            case NOT_THIS -> CandidateEvidence.Proof.FAILED;
            case NO_PROOF -> CandidateEvidence.Proof.NO_PROOF;
        };
    }

    private static CandidateEvidence.Reader reader(FindingPlacement placement) {
        if (placement == null || placement.reader() == null) return CandidateEvidence.Reader.UNKNOWN;
        return switch (placement.reader().name()) {
            case "PDF_TEXT" -> CandidateEvidence.Reader.PDF_TEXT;
            case "OCR" -> CandidateEvidence.Reader.OCR;
            case "VISION" -> CandidateEvidence.Reader.VISION;
            case "FORM_FIELD" -> CandidateEvidence.Reader.FORM_FIELD;
            case "PERSON" -> CandidateEvidence.Reader.PERSON;
            default -> CandidateEvidence.Reader.UNKNOWN;
        };
    }
}
