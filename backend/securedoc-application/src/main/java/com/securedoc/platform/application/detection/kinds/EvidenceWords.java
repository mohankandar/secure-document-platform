package com.securedoc.platform.application.detection.kinds;

import com.securedoc.platform.domain.finding.CandidateEvidence;

import java.util.ArrayList;
import java.util.List;

/**
 * Task 0318: the reason sentence of an evidence record, in one place, for the redaction record and Review alike
 * ("SSN label, valid SSN, read from the PDF's text, the AI agreed"). Plain English for now (the language pack later).
 * Built from names only: never a value, never page text; the kind's name is the caller's (the kinds list's name).
 * Unknown signals say nothing (they are not guessed); an empty record gives "no evidence recorded".
 */
public final class EvidenceWords {

    private EvidenceWords() {
    }

    public static String because(String kindName, CandidateEvidence e) {
        if (e == null) return "no evidence recorded";
        List<String> parts = new ArrayList<>();
        String kind = kindName == null || kindName.isBlank() ? "its kind" : kindName;
        switch (e.wordsFor()) {
            case OWN -> parts.add("its own " + kind + " label");
            case ABOVE -> parts.add("its " + kind + " label on the line above");
            case CONTEXT -> parts.add("words naming " + kind + " around it");
            case NONE -> parts.add("no label");
            default -> { }
        }
        switch (e.proof()) {
            case PASSED -> parts.add(e.proofCheck() == null ? "a valid " + kind : "a valid " + kind + " (" + e.proofCheck() + ")");
            case FAILED -> parts.add("its check failed" + (e.proofCheck() == null ? "" : " (" + e.proofCheck() + ")"));
            case MASKED -> parts.add("masked by the sender");
            case NO_PROOF -> {
                if (e.shape() == CandidateEvidence.Shape.MATCHED) parts.add("the shape of " + kind);
            }
            default -> {
                if (e.shape() == CandidateEvidence.Shape.MATCHED) parts.add("the shape of " + kind);
            }
        }
        switch (e.wordsAgainst()) {
            case OTHER_LABEL -> parts.add("but a business reference label beside it");
            case DATE_ROLE -> parts.add("but an issue or expiry label beside it");
            default -> { }
        }
        switch (e.layout()) {
            case FORM_FIELD -> parts.add("in a form field");
            case CELL -> parts.add("in a table cell");
            case TABLE -> parts.add("under a table's column header");
            case PICTURE -> parts.add("a picture on the page");
            default -> { }
        }
        switch (e.reader()) {
            case PDF_TEXT -> parts.add("read from the PDF's text");
            case OCR -> parts.add(e.readingQuality() == null ? "read by OCR"
                    : "read by OCR (" + Math.round(e.readingQuality() * 100) + "% sure)");
            case VISION -> parts.add("read from the page image");
            case FORM_FIELD -> parts.add("read from the form field");
            case PERSON -> parts.add("placed by a person");
            default -> { }
        }
        switch (e.repeats()) {
            case PROVEN_ELSEWHERE -> parts.add("the same number proven elsewhere in the case");
            case CONFLICTS -> parts.add("it differs from the case's proven number");
            default -> { }
        }
        switch (e.ai()) {
            case AGREED -> parts.add("the AI found it too");
            case DISAGREED -> parts.add("the AI did not report it");
            case NOT_READ -> parts.add("the AI could not read the page");
            default -> { }
        }
        return parts.isEmpty() ? "no evidence recorded" : String.join(", ", parts);
    }
}
