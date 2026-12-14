package com.securedoc.platform.api.dto;

import java.time.Instant;
import java.util.List;

public record PackageSummaryResponse(
        String packageId,
        String packageType,
        String status,
        List<BusinessIdentifierResponse> businessIdentifiers,
        int documentCount,
        Instant createdAt,
        Instant updatedAt,
        /** Task 0029: NONE, READY, DESTINATION_PAUSED, WAITING_FOR_YOU, NEEDS_IT or EXPORTED (the "Exporting" status). */
        String exportState,
        /**
         * Task 0038: why the case stopped or waits, as an LV code (the screen shows its plain title); null when it
         * neither stopped nor waits, or the reason is not known. Task 0071: a rejected case has its reason.
         */
        String stopReasonCode,
        /** Task 0038: the delivery destination's name once one is chosen; null before. */
        String destinationName,
        /** Task 0073: URGENT, NORMAL or LOW; BULK for a case from a Bulk source (task 0079). */
        String priority,
        /** Task 0108: when the newest document was uploaded (View > Columns > Uploaded); null before any. */
        Instant uploadedAt,
        /** Task 0124: the case's latest batch brought a new version of a document (the row's "New version" mark). */
        boolean newVersion,
        /** Task 0186 (0158): the case's findings waiting for a decision, counted in SQL; 0 outside Review. */
        int openFindings
) {
    public PackageSummaryResponse(String packageId, String packageType, String status,
                                  List<BusinessIdentifierResponse> businessIdentifiers, int documentCount, Instant createdAt,
                                  Instant updatedAt, String exportState, String stopReasonCode, String destinationName,
                                  String priority, Instant uploadedAt) {
        this(packageId, packageType, status, businessIdentifiers, documentCount, createdAt, updatedAt, exportState,
                stopReasonCode, destinationName, priority, uploadedAt, false, 0);
    }
}
