package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.document.SensitivityLevel;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Outbound transport for one master redacted-package delivery cycle. */
public interface DeliveryPort {

    DeliveryDescriptor describe(TenantId tenantId);

    BatchDeliveryReference deliverBatch(DeliveryBatch batch);

    /**
     * Task 0028: the master destination's health check, run by an export job at once when it can't connect. Sends no
     * case and no document; returns when the destination answers, throws when it does not. A destination type with no
     * check fails closed (counted as down).
     */
    default void checkDestination(TenantId tenantId) {
        throw new UnsupportedOperationException("This delivery destination has no health check");
    }

    default DeliveryReference deliver(TenantId tenantId, PackageId packageId, DocumentId documentId,
                                      String originalFileName, InputStream content, long sizeBytes, String mimeType) {
        DeliveryDescriptor descriptor = describe(tenantId);
        DeliveryItem item = new DeliveryItem(documentId, "doc-legacy-" + documentId, originalFileName,
                () -> content, sizeBytes, mimeType, null, null);
        BatchDeliveryReference batch = deliverBatch(new DeliveryBatch(tenantId, packageId, 1,
                "sub-legacy-" + packageId, null, Map.of(), Map.of(), List.of(item), NOOP_PROGRESS));
        return batch.documents().get(0);
    }

    @FunctionalInterface interface ContentSource { InputStream open(); }

    record DeliveryDescriptor(String destinationType, IntegrationConnectionId connectionId,
                              Integer connectionConfigurationVersion) {
        public DeliveryDescriptor {
            if (destinationType == null || destinationType.isBlank()) throw new IllegalArgumentException("Destination type must not be blank");
        }
    }

    interface DeliveryProgressListener {
        default void submissionAccepted(String destinationSubmissionReference) { }
        default void documentAcknowledged(DeliveryReference reference) { }
        /** Task 0087: the delivery step's own note of how far it got, handed back as {@link DeliveryContext#progress()}. */
        default void progressed(String progress) { }
    }

    DeliveryProgressListener NOOP_PROGRESS = new DeliveryProgressListener() { };

    /**
     * Task 0087: what a delivery through a destination's profile needs beside the batch.
     *
     * @param progress     what an earlier attempt of this delivery noted, or null
     * @param fieldList    the field list {@code caseFields} was written with, or null
     * @param acknowledged the documents an earlier attempt delivered (they are not sent again)
     */
    record DeliveryContext(String progress, com.documentplatform.fields.FieldSet fieldList, List<DeliveryItem> acknowledged,
                           /* Task 0104: for a case of several batches, each document's version and the one it follows;
                              empty for a case of one batch. */
                           List<CaseBatchScope.Version> versions) {
        public static final DeliveryContext NONE = new DeliveryContext(null, null, List.of());

        public DeliveryContext {
            progress = progress == null || progress.isBlank() ? null : progress;
            acknowledged = List.copyOf(acknowledged == null ? List.of() : acknowledged);
            versions = List.copyOf(versions == null ? List.of() : versions);
        }

        public DeliveryContext(String progress, com.documentplatform.fields.FieldSet fieldList, List<DeliveryItem> acknowledged) {
            this(progress, fieldList, acknowledged, List.of());
        }

        @Override
        public String toString() {
            return "DeliveryContext[progress=" + (progress != null) + ", acknowledged=" + acknowledged.size() + "]";
        }
    }

    record DeliveryBatch(TenantId tenantId, PackageId packageId, int exportCycle, String sourceSubmissionId,
                         String existingDestinationSubmissionReference,
                         Map<String,String> businessIdentifiers, Map<String,String> metadata,
                         List<DeliveryItem> items, DeliveryProgressListener progressListener,
                         SensitivityLevel caseSensitivityLevel,
                         /* Task 0061: the case fields as platform-core's delivery document (key, type and value, with the list
                            of a multi-value field); null when there are none. For a destination that takes it. */
                         String caseFields, DeliveryContext context) {
        /** The values are in no text form of a delivery. */
        @Override
        public String toString() {
            return "DeliveryBatch[packageId=" + packageId + ", exportCycle=" + exportCycle + ", items=" + items.size() + "]";
        }

        public DeliveryBatch(TenantId tenantId, PackageId packageId, int exportCycle, String sourceSubmissionId,
                             String existingDestinationSubmissionReference, Map<String,String> businessIdentifiers,
                             Map<String,String> metadata, List<DeliveryItem> items, DeliveryProgressListener progressListener,
                             SensitivityLevel caseSensitivityLevel, String caseFields) {
            this(tenantId, packageId, exportCycle, sourceSubmissionId, existingDestinationSubmissionReference,
                    businessIdentifiers, metadata, items, progressListener, caseSensitivityLevel, caseFields, null);
        }

        public DeliveryBatch(TenantId tenantId, PackageId packageId, int exportCycle, String sourceSubmissionId,
                             String existingDestinationSubmissionReference, Map<String,String> businessIdentifiers,
                             Map<String,String> metadata, List<DeliveryItem> items, DeliveryProgressListener progressListener,
                             SensitivityLevel caseSensitivityLevel) {
            this(tenantId, packageId, exportCycle, sourceSubmissionId, existingDestinationSubmissionReference,
                    businessIdentifiers, metadata, items, progressListener, caseSensitivityLevel, (String) null);
        }

        public DeliveryBatch {
            Objects.requireNonNull(tenantId); Objects.requireNonNull(packageId);
            if (exportCycle < 1) throw new IllegalArgumentException("Export cycle must be >= 1");
            if (sourceSubmissionId == null || sourceSubmissionId.isBlank()) throw new IllegalArgumentException("sourceSubmissionId is required");
            existingDestinationSubmissionReference = existingDestinationSubmissionReference == null || existingDestinationSubmissionReference.isBlank()
                    ? null : existingDestinationSubmissionReference.trim();
            businessIdentifiers = Map.copyOf(businessIdentifiers == null ? Map.of() : businessIdentifiers);
            metadata = Map.copyOf(metadata == null ? Map.of() : metadata);
            items = List.copyOf(items == null ? List.of() : items);
            progressListener = progressListener == null ? NOOP_PROGRESS : progressListener;
            caseSensitivityLevel = caseSensitivityLevel == null ? SensitivityLevel.STANDARD : caseSensitivityLevel;
            context = context == null ? DeliveryContext.NONE : context;
            if (items.isEmpty() && existingDestinationSubmissionReference == null && context.progress() == null) {
                throw new IllegalArgumentException("Delivery batch must contain documents when no destination submission exists");
            }
        }

        /** A batch with no case level (Standard). */
        public DeliveryBatch(TenantId tenantId, PackageId packageId, int exportCycle, String sourceSubmissionId,
                             String existingDestinationSubmissionReference, Map<String,String> businessIdentifiers,
                             Map<String,String> metadata, List<DeliveryItem> items, DeliveryProgressListener progressListener) {
            this(tenantId, packageId, exportCycle, sourceSubmissionId, existingDestinationSubmissionReference,
                    businessIdentifiers, metadata, items, progressListener, SensitivityLevel.STANDARD);
        }
    }

    /**
     * {@code split} (task 0312): a split also sent to the document store, not one of the case's documents; its
     * {@code documentId} then holds its derived delivery's id. A profile that lists {@code documentKind} gets SPLIT.
     */
    record DeliveryItem(DocumentId documentId, String sourceDocumentId, String originalFileName,
                        ContentSource contentSource, long sizeBytes, String mimeType,
                        String checksumAlgorithm, String checksumValue, SensitivityLevel sensitivityLevel,
                        boolean split) {
        public DeliveryItem {
            Objects.requireNonNull(documentId, "DocumentId must not be null");
            if (sourceDocumentId == null || sourceDocumentId.isBlank()) throw new IllegalArgumentException("Source document id must not be blank");
            if (originalFileName == null || originalFileName.isBlank()) throw new IllegalArgumentException("Original filename must not be blank");
            Objects.requireNonNull(contentSource, "Content source must not be null");
            if (sizeBytes < 0) throw new IllegalArgumentException("Size must be >= 0");
            if (mimeType == null || mimeType.isBlank()) throw new IllegalArgumentException("Mime type must not be blank");
            sensitivityLevel = sensitivityLevel == null ? SensitivityLevel.STANDARD : sensitivityLevel;
        }

        /** One of the case's documents (not a split). */
        public DeliveryItem(DocumentId documentId, String sourceDocumentId, String originalFileName,
                            ContentSource contentSource, long sizeBytes, String mimeType,
                            String checksumAlgorithm, String checksumValue, SensitivityLevel sensitivityLevel) {
            this(documentId, sourceDocumentId, originalFileName, contentSource, sizeBytes, mimeType,
                    checksumAlgorithm, checksumValue, sensitivityLevel, false);
        }

        /** An item with no document level (Standard). */
        public DeliveryItem(DocumentId documentId, String sourceDocumentId, String originalFileName,
                            ContentSource contentSource, long sizeBytes, String mimeType,
                            String checksumAlgorithm, String checksumValue) {
            this(documentId, sourceDocumentId, originalFileName, contentSource, sizeBytes, mimeType,
                    checksumAlgorithm, checksumValue, SensitivityLevel.STANDARD);
        }
    }

    record DeliveryReference(DocumentId documentId, String sourceDocumentId, String destinationType,
                             String destinationDocumentReference, String location) { }

    /**
     * @param alreadyReceived task 0027: the destination said it already had at least one document (the destination's idempotent
     *                        replay or exact duplicate). Still a success; audited with LV-DLV-009.
     */
    record BatchDeliveryReference(String destinationType, String destinationSubmissionReference,
                                  List<DeliveryReference> documents, boolean alreadyReceived) {
        public BatchDeliveryReference {
            if (destinationType == null || destinationType.isBlank()) throw new IllegalArgumentException("Destination type must not be blank");
            documents = List.copyOf(documents == null ? List.of() : documents);
        }

        public BatchDeliveryReference(String destinationType, String destinationSubmissionReference,
                                      List<DeliveryReference> documents) {
            this(destinationType, destinationSubmissionReference, documents, false);
        }
    }
}
