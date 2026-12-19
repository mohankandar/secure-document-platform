package com.securedoc.platform.domain.artifact;

/**
 * Classification of processing artifact type.
 */
public enum ArtifactType {

    /** Original uploaded file. */
    ORIGINAL,

    /**
     * A password-protected file exactly as the source sent it, kept beside its unlocked copy (the ORIGINAL), stored and
     * erased like it. Never processed, never sent.
     */
    ORIGINAL_AS_RECEIVED,

    /** Embedded text extracted from a digital PDF. */
    EXTRACTED_TEXT,

    /** Task 0049: the text of one page batch, until the document's batches are gathered into EXTRACTED_TEXT. */
    EXTRACTED_TEXT_BATCH,

    /** Task 0049: the places one page batch found (no value, no text), until the document's batches are gathered. */
    FINDINGS_BATCH,

    /** Task 0064: what the vision model found on one page (kinds and boxes; no value), until it is gathered. */
    VISION_PAGE,

    /**
     * W10 (ssn-named-kind-quote, design chat 14 Dec 16:41): the places detection let an SSN-shaped business number go
     * (page, box, kind, detector; never a value or its digits), so the final check lets the same value go at the same
     * place. Kept until the document is finished.
     */
    RELEASED_VALUES,

    /** Task 0065: the AI's short summary of the document, until its page batches are gathered. Document text. */
    DOCUMENT_SUMMARY,

    /** What one page batch of the search left visible (kinds, pages, boxes, reason codes; never a value), until the
     *  document's search completes. */
    FIND_PART,

    /** The document's FindResult: every value seen and what became of it (never a value), kept with the case for
     *  Redact and for replays; replaced when the document is searched again. */
    FIND_RESULT,

    /** OCR-extracted text output (scanned image documents). */
    OCR_TEXT,

    /** Redacted version of the document. */
    REDACTED,

    /** Redacted page subset created for an approved routing destination. */
    DERIVED_REDACTED,

    /** Thumbnail or preview image. */
    THUMBNAIL,

    /** Structured data extraction result (JSON/XML). */
    EXTRACTED_DATA,

    /** Annotated version (with finding markers). */
    ANNOTATED;

    /** The file the case was given (and, for a password-protected one, the file as received): kept when work is redone. */
    public boolean intakeCopy() {
        return this == ORIGINAL || this == ORIGINAL_AS_RECEIVED;
    }
}
