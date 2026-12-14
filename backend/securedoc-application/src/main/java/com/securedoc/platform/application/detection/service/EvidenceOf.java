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

    /**
     * Task 0318 fix (design chat 10 Dec 01:05): the two label slots as the own-label rule decided them, from the finding's
     * own reason code once every reason is final. Before, {@code for} said OWN whenever any label words stood beside the
     * value, so a value held because another label claims it ("Service ref") was recorded as own-labelled. A reason
     * about labels sets the slots; any other reason (or none) keeps what the find step recorded. A business hold's
     * {@code against} stays.
     */
    public static CandidateEvidence verdict(CandidateEvidence e, FindingPlacement placement) {
        if (e == null || placement == null || placement.reason() == null) return e;
        CandidateEvidence.WordsAgainst against = e.wordsAgainst() == CandidateEvidence.WordsAgainst.UNKNOWN
                ? CandidateEvidence.WordsAgainst.NONE : e.wordsAgainst();
        return switch (placement.reason()) {
            // Another kind's label claims the value: its own label is not there.
            case "OTHER_LABEL_CLAIMS" -> e.withWordsFor(CandidateEvidence.WordsFor.NONE)
                    .withWordsAgainst(CandidateEvidence.WordsAgainst.OTHER_LABEL);
            // Its own label and another stand in the same place: both slots say so.
            case "TWO_LABELS_CLAIM" -> e.withWordsFor(CandidateEvidence.WordsFor.OWN)
                    .withWordsAgainst(CandidateEvidence.WordsAgainst.OTHER_LABEL);
            // No label the rules know as this kind's.
            case "NO_OWN_LABEL", "STRONG_SHAPE_NO_LABEL", "LABEL_NOT_RECOGNISED", "LABELS_NOT_RECOGNISED_ON_PAGE" ->
                    e.withWordsFor(CandidateEvidence.WordsFor.NONE).withWordsAgainst(against);
            default -> e;
        };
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
