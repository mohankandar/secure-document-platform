package com.securedoc.platform.infrastructure.erasure;

import com.documentplatform.eraselog.EraseHandlerException;
import com.documentplatform.eraselog.EraseRequest;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.infrastructure.delivery.StagingFolder;

import java.time.Instant;
import java.util.UUID;

/**
 * Task 0060: LexaVault's erase log entries: the product, the kinds and what the record id holds. Ids only.
 * A case is its id; a file is {@code <case>/<document>/<file>}; a folder delivery is {@code <case>/<case run>/<delivery>}.
 */
public final class EraseRecord {
    public static final String PRODUCT = "LEXAVAULT";
    public static final String CASE = "case";
    public static final String FILE = "file";
    public static final String FOLDER_DELIVERY = "folder-delivery";

    /** Every stored file of a case except its split copies. */
    public static final String CASE_FILES = "case-files";
    /** An original. */
    public static final String DOCUMENT = "document";
    /** A redacted copy. */
    public static final String REDACTED_COPY = "redacted-copy";
    /** A split copy kept for its destination. */
    public static final String EXPORT_COPY = "export-copy";
    /** Text, findings and page batches made while a document was worked on. */
    public static final String WORKING_FILE = "working-file";
    /** A file no record points to. */
    public static final String UNRECORDED_FILE = "unrecorded-file";

    /** Task 0097: the redacted copies a killed server left of a delivery to a folder. */
    public static final String DELIVERY_LEFTOVER = "delivery-leftover";

    /**
     * The records about the work of a case whose files went long ago: the case, its documents, findings, deliveries,
     * report rows, and its audit rows older than the cutoff. Record type {@link #CASE_BEFORE}, id {@code <case>/<cutoff>}.
     */
    public static final String CASE_RECORDS = "case-records";
    /** An entity's audit rows older than the cutoff. Record type {@link #ENTITY_BEFORE}, id {@code <cutoff>}. */
    public static final String AUDIT_BEFORE = "audit-before";
    /** An entity's intake rows (observations, refusals, polling runs) older than the cutoff; the same record type and id. */
    public static final String INTAKE_BEFORE = "intake-before";
    /** A case and the cutoff its records were erased before. */
    public static final String CASE_BEFORE = "case-before";
    /** An entity and the cutoff its rows were erased before. */
    public static final String ENTITY_BEFORE = "entity-before";

    /** Task 0061: the case field values of a business record; platform-core's own kind and handler. */
    public static final String CASE_FIELDS = com.documentplatform.eraselog.fields.CaseFieldsEraseHandler.KIND;

    private EraseRecord() {
    }

    static String kind(ArtifactType type) {
        return switch (type) {
            case ORIGINAL -> DOCUMENT;
            case REDACTED -> REDACTED_COPY;
            case DERIVED_REDACTED -> EXPORT_COPY;
            case EXTRACTED_TEXT, EXTRACTED_TEXT_BATCH, FINDINGS_BATCH, VISION_PAGE, RELEASED_VALUES, DOCUMENT_SUMMARY, OCR_TEXT, THUMBNAIL, EXTRACTED_DATA,
                 ANNOTATED -> WORKING_FILE;
        };
    }

    record FileId(UUID packageId, UUID documentId, UUID fileId) {
        static FileId of(EraseRequest request) {
            String[] parts = request.recordId().split("/", -1);
            if (!FILE.equals(request.recordType()) || parts.length != 3) throw unknown();
            return new FileId(id(parts[0]), id(parts[1]), id(parts[2]));
        }

        @Override
        public String toString() {
            return packageId + "/" + documentId + "/" + fileId;
        }
    }

    /** {@code <case>/<case run>/<delivery>}: LexaVault's own name of a staging folder, taken apart. */
    static String folderDelivery(StagingFolder folder) {
        return folder.packageId() + "/" + folder.exportCycle() + "/" + folder.deliveryId();
    }

    static StagingFolder folderDelivery(EraseRequest request) {
        String[] parts = request.recordId().split("/", -1);
        if (!FOLDER_DELIVERY.equals(request.recordType()) || parts.length != 3 || !parts[1].matches("[1-9][0-9]{0,8}")) throw unknown();
        return new StagingFolder(id(parts[0]), Integer.parseInt(parts[1]), id(parts[2]));
    }

    static UUID caseId(EraseRequest request) {
        if (!CASE.equals(request.recordType())) throw unknown();
        return id(request.recordId());
    }

    /** A case and its cutoff, as the case-records kind writes them. */
    record CaseBefore(UUID caseId, Instant cutoff) {
        static CaseBefore of(EraseRequest request) {
            String[] parts = request.recordId().split("/", -1);
            if (!CASE_BEFORE.equals(request.recordType()) || parts.length != 2) throw unknown();
            return new CaseBefore(id(parts[0]), instant(parts[1]));
        }

        @Override
        public String toString() {
            return caseId + "/" + cutoff;
        }
    }

    static Instant entityBefore(EraseRequest request) {
        if (!ENTITY_BEFORE.equals(request.recordType())) throw unknown();
        return instant(request.recordId());
    }

    private static Instant instant(String text) {
        try {
            Instant at = Instant.parse(text);
            if (at.toString().equals(text)) return at;
        } catch (java.time.format.DateTimeParseException notATime) {
            // Refused below.
        }
        throw unknown();
    }

    private static UUID id(String text) {
        try {
            UUID id = UUID.fromString(text);
            if (id.toString().equals(text)) return id;
        } catch (IllegalArgumentException notAnId) {
            // Refused below.
        }
        throw unknown();
    }

    private static EraseHandlerException unknown() {
        return new EraseHandlerException("LV_ERASE_RECORD_UNKNOWN", "the record id is not one LexaVault writes");
    }
}
