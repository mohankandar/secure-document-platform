package com.securedoc.platform.application.lifecycle.hold;

import com.securedoc.platform.application.port.out.DeliveryPort;
import com.securedoc.platform.application.port.out.DerivedDestinationDeliveryPort;
import com.securedoc.platform.domain.error.LvCoded;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.DerivedDeliveryChecks;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * The one hold check every send passes. Right before a case's batch goes to the main destination, or a split goes to
 * its destination, it asks whether a delivery hold covers the case; it asks again as each document's content is opened
 * to be sent, so a hold set while a case is going out stops the documents not yet sent. A hold that can't be read
 * holds (fail closed). The services that send take only the gated ports this class makes, so no send reaches a
 * destination without the check. Ids only in what it logs; never a value.
 */
public final class HeldSendGate {

    private static final Logger log = LoggerFactory.getLogger(HeldSendGate.class);

    /** Whether a delivery hold in force covers the case ({@link DeliveryHoldService#covers}). */
    @FunctionalInterface
    public interface Covers {
        boolean covers(TenantId tenantId, PackageId packageId);
    }

    private final Covers covers;

    public HeldSendGate(Covers covers) {
        this.covers = Objects.requireNonNull(covers, "covers");
    }

    /** Refuses the send when a hold covers the case, or when the holds can't be read. */
    public void check(TenantId tenantId, PackageId packageId) {
        if (tenantId == null || packageId == null) {
            log.warn("SEND_HELD_CASE_UNKNOWN entity={} package={}", tenantId == null ? null : tenantId.value(), packageId);
            throw new SendHeld(SendHeld.CASE_UNKNOWN);
        }
        boolean held;
        try {
            held = covers.covers(tenantId, packageId);
        } catch (RuntimeException unreadable) {
            log.warn("SEND_HELD_HOLDS_NOT_READ package={} reason={}", packageId, unreadable.getClass().getSimpleName());
            throw new SendHeld(SendHeld.HOLDS_NOT_READ);
        }
        if (held) {
            log.info("SEND_HELD package={}", packageId);
            throw new SendHeld(SendHeld.HELD);
        }
    }

    /** The main destination's port, with every batch and every document's content checked before it goes. */
    public GatedDeliveryPort gated(DeliveryPort port) {
        return new GatedDeliveryPort(Objects.requireNonNull(port, "port"), this);
    }

    /** A split destination's port, with every document checked before it goes and again as its content is opened. */
    public GatedDerivedPort gated(DerivedDestinationDeliveryPort port) {
        return new GatedDerivedPort(Objects.requireNonNull(port, "port"), this);
    }

    /**
     * Whether the gate refused somewhere in this failure's causes. An adapter may wrap the refusal in a coded failure of
     * its own (the HTTP client opens the content on its own thread), so the first code in the chain is not enough.
     */
    public static boolean refusedIn(Throwable failure) {
        int depth = 0;
        for (Throwable t = failure; t != null && depth < 16; t = t.getCause(), depth++) {
            if (t instanceof SendHeld) return true;
        }
        return false;
    }

    /**
     * The adapter's failure, unless a document's content was refused by the gate while it was sending: then the refusal
     * itself, with the adapter's failure kept as suppressed. So a hold is seen as a hold even when the adapter reports
     * the refusal under a failure of its own that drops the cause.
     */
    private static RuntimeException refusalOr(RuntimeException failure, AtomicReference<SendHeld> refused) {
        SendHeld held = refused.get();
        if (held == null || refusedIn(failure)) return failure;
        held.addSuppressed(failure);
        return held;
    }

    /** Opens a document's content after asking the gate, and keeps the first refusal it got. */
    private static InputStream openChecked(HeldSendGate gate, TenantId tenantId, PackageId packageId,
                                           Supplier<InputStream> open, AtomicReference<SendHeld> refused) {
        try {
            gate.check(tenantId, packageId);
        } catch (SendHeld held) {
            refused.compareAndSet(null, held);
            throw held;
        }
        return open.get();
    }

    /** A send refused by the gate: nothing of the document was handed to the destination. */
    public static final class SendHeld extends RuntimeException implements LvCoded {
        /** A delivery hold in force covers the case. */
        public static final String HELD = "DELIVERY_HELD";
        /** The holds could not be read, so the send is refused as if held. */
        public static final String HOLDS_NOT_READ = "DELIVERY_HOLDS_NOT_READ";
        /** The send named no case to check, so it is refused. */
        public static final String CASE_UNKNOWN = "DELIVERY_CASE_UNKNOWN";

        private final String reason;

        SendHeld(String reason) {
            super(reason, null, true, false);
            this.reason = reason;
        }

        public String reason() {
            return reason;
        }

        @Override
        public LvErrorCode lvCode() {
            return LvErrorCode.DLV_018;
        }
    }

    /** {@link DeliveryPort} with the gate in front of every send; what it only reads (describe, check) passes. */
    public static final class GatedDeliveryPort implements DeliveryPort {
        private final DeliveryPort port;
        private final HeldSendGate gate;

        private GatedDeliveryPort(DeliveryPort port, HeldSendGate gate) {
            this.port = port;
            this.gate = gate;
        }

        @Override
        public DeliveryDescriptor describe(TenantId tenantId) {
            return port.describe(tenantId);
        }

        @Override
        public void checkDestination(TenantId tenantId) {
            port.checkDestination(tenantId);
        }

        @Override
        public BatchDeliveryReference deliverBatch(DeliveryBatch batch) {
            gate.check(batch.tenantId(), batch.packageId());
            List<DeliveryItem> items = new ArrayList<>(batch.items().size());
            AtomicReference<SendHeld> refused = new AtomicReference<>();
            for (DeliveryItem item : batch.items()) {
                // Asked again as each document is opened to be sent: a hold set meanwhile stops what is not yet out.
                ContentSource source = item.contentSource();
                ContentSource checked = () -> openChecked(gate, batch.tenantId(), batch.packageId(), source::open, refused);
                items.add(new DeliveryItem(item.documentId(), item.sourceDocumentId(), item.originalFileName(), checked,
                        item.sizeBytes(), item.mimeType(), item.checksumAlgorithm(), item.checksumValue(),
                        item.sensitivityLevel(), item.split()));
            }
            try {
                return port.deliverBatch(new DeliveryBatch(batch.tenantId(), batch.packageId(), batch.exportCycle(),
                        batch.sourceSubmissionId(), batch.existingDestinationSubmissionReference(),
                        batch.businessIdentifiers(), batch.metadata(), items, batch.progressListener(),
                        batch.caseSensitivityLevel(), batch.caseFields(), batch.context()));
            } catch (RuntimeException failure) {
                throw refusalOr(failure, refused);
            }
        }
    }

    /** {@link DerivedDestinationDeliveryPort} with the gate in front of every send; its checks pass. */
    public static final class GatedDerivedPort implements DerivedDestinationDeliveryPort {
        /** The metadata key a split's request names its case by. */
        public static final String PACKAGE_ID = "packageId";

        private final DerivedDestinationDeliveryPort port;
        private final HeldSendGate gate;

        private GatedDerivedPort(DerivedDestinationDeliveryPort port, HeldSendGate gate) {
            this.port = port;
            this.gate = gate;
        }

        @Override
        public DeliveryReceipt deliver(IntegrationConnection connection, DeliveryRequest request) {
            TenantId tenantId = connection == null ? null : connection.tenantId();
            PackageId packageId = packageOf(request);
            gate.check(tenantId, packageId);
            AtomicReference<SendHeld> refused = new AtomicReference<>();
            ContentSource source = request.contentSource();
            ContentSource checked = () -> openChecked(gate, tenantId, packageId, source::open, refused);
            try {
                return port.deliver(connection, new DeliveryRequest(request.sourceDerivedDocumentId(), request.fileName(),
                        request.mimeType(), request.sizeBytes(), request.sha256(), request.markerValue(),
                        request.metadata(), checked));
            } catch (RuntimeException failure) {
                throw refusalOr(failure, refused);
            }
        }

        @Override
        public void testConnection(IntegrationConnection connection) {
            port.testConnection(connection);
        }

        @Override
        public DerivedDeliveryChecks.Presence checkPresence(IntegrationConnection connection, String sourceDerivedDocumentId) {
            return port.checkPresence(connection, sourceDerivedDocumentId);
        }

        /** The case the split belongs to, from its request; null when it names none or not a case id. */
        private static PackageId packageOf(DeliveryRequest request) {
            String id = request.metadata().get(PACKAGE_ID);
            if (id == null) return null;
            try {
                return PackageId.of(UUID.fromString(id));
            } catch (IllegalArgumentException notAnId) {
                return null;
            }
        }
    }
}
