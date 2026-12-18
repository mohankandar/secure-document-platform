package com.securedoc.platform.application.lifecycle.hold;

import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.port.out.DeliveryPort;
import com.securedoc.platform.application.port.out.DerivedDestinationDeliveryPort;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Every send passes the hold check: before a batch or a split goes, and again as each document's content is opened to
 * be sent, so a hold set while a case is going out stops the documents not yet sent. A hold that can't be read, or a
 * send that names no case, is refused. What only reads (describe, the health and presence checks) passes. Made-up
 * ids and bytes.
 */
class HeldSendGateTest {

    private final TenantId entity = TenantId.generate();
    private final PackageId caseId = PackageId.of(UUID.randomUUID());

    /** A destination that opens each document's content in order, as an adapter does when it sends them. */
    private static class OpensEachDocument implements DeliveryPort {
        final List<DocumentId> opened = new ArrayList<>();
        int batches;

        @Override
        public DeliveryDescriptor describe(TenantId tenantId) {
            return new DeliveryDescriptor("folder", null, null);
        }

        @Override
        public void checkDestination(TenantId tenantId) {
        }

        @Override
        public BatchDeliveryReference deliverBatch(DeliveryBatch batch) {
            batches++;
            for (DeliveryItem item : batch.items()) {
                try (InputStream ignored = item.contentSource().open()) {
                    opened.add(item.documentId());
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            }
            return new BatchDeliveryReference("folder", "ref", List.of());
        }
    }

    private DeliveryPort.DeliveryBatch batchOf(int documents) {
        List<DeliveryPort.DeliveryItem> items = new ArrayList<>();
        for (int i = 0; i < documents; i++) {
            items.add(new DeliveryPort.DeliveryItem(DocumentId.generate(), "doc-" + i, "part-" + i + ".pdf",
                    () -> new ByteArrayInputStream(new byte[] {1}), 1, "application/pdf", null, null));
        }
        return new DeliveryPort.DeliveryBatch(entity, caseId, 1, "sub-1", null, Map.of(), Map.of(), items, null);
    }

    @Test
    void withNoHoldEveryDocumentGoesAsGiven() {
        OpensEachDocument destination = new OpensEachDocument();
        DeliveryPort.DeliveryBatch batch = batchOf(3);

        new HeldSendGate((e, c) -> false).gated(destination).deliverBatch(batch);

        assertEquals(batch.items().stream().map(DeliveryPort.DeliveryItem::documentId).toList(), destination.opened);
    }

    @Test
    void aCaseTheHoldCoversSendsNothing() {
        OpensEachDocument destination = new OpensEachDocument();

        HeldSendGate.SendHeld held = assertThrows(HeldSendGate.SendHeld.class,
                () -> new HeldSendGate((e, c) -> e.equals(entity) && c.equals(caseId)).gated(destination)
                        .deliverBatch(batchOf(2)));

        assertEquals(HeldSendGate.SendHeld.HELD, held.reason());
        assertEquals(0, destination.batches, "the destination is never called");
    }

    @Test
    void aHoldSetWhileTheCaseIsGoingOutStopsTheDocumentsNotYetSent() {
        AtomicBoolean hold = new AtomicBoolean();
        OpensEachDocument destination = new OpensEachDocument() {
            @Override
            public BatchDeliveryReference deliverBatch(DeliveryBatch batch) {
                // The hold comes on once the first document is out.
                DeliveryItem first = batch.items().get(0);
                try (InputStream ignored = first.contentSource().open()) {
                    opened.add(first.documentId());
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
                hold.set(true);
                return super.deliverBatch(new DeliveryBatch(batch.tenantId(), batch.packageId(), batch.exportCycle(),
                        batch.sourceSubmissionId(), null, Map.of(), Map.of(), batch.items().subList(1, 3), null));
            }
        };

        assertThrows(HeldSendGate.SendHeld.class,
                () -> new HeldSendGate((e, c) -> hold.get()).gated(destination).deliverBatch(batchOf(3)));

        assertEquals(1, destination.opened.size(), "only the document sent before the hold came on");
    }

    @Test
    void holdsThatCanNotBeReadHold() {
        OpensEachDocument destination = new OpensEachDocument();

        HeldSendGate.SendHeld held = assertThrows(HeldSendGate.SendHeld.class,
                () -> new HeldSendGate((e, c) -> { throw new IllegalStateException("store down"); })
                        .gated(destination).deliverBatch(batchOf(1)));

        assertEquals(HeldSendGate.SendHeld.HOLDS_NOT_READ, held.reason());
        assertEquals(0, destination.batches);
    }

    @Test
    void aRefusalCarriesTheHeldCodeWhereverItIsWrapped() {
        HeldSendGate.SendHeld held = assertThrows(HeldSendGate.SendHeld.class,
                () -> new HeldSendGate((e, c) -> true).check(entity, caseId));

        assertEquals(LvErrorCode.DLV_018, LvErrorCodes.of(held));
        assertEquals(LvErrorCode.DLV_018, LvErrorCodes.of(new RuntimeException("adapter", held)));
    }

    @Test
    void whatOnlyReadsPassesEvenUnderAHold() {
        OpensEachDocument destination = new OpensEachDocument();
        DeliveryPort gated = new HeldSendGate((e, c) -> true).gated(destination);

        assertEquals("folder", gated.describe(entity).destinationType());
        gated.checkDestination(entity);
    }

    private DerivedDestinationDeliveryPort.DeliveryRequest split(Map<String, String> metadata,
                                                                  DerivedDestinationDeliveryPort.ContentSource content) {
        return new DerivedDestinationDeliveryPort.DeliveryRequest("split-1", "part.pdf", "application/pdf", 1,
                "a".repeat(64), null, metadata, content);
    }

    private IntegrationConnection connection() {
        IntegrationConnection connection = mock(IntegrationConnection.class);
        when(connection.tenantId()).thenReturn(entity);
        return connection;
    }

    @Test
    void aSplitIsCheckedBeforeItGoesAndAgainAsItsContentIsOpened() {
        AtomicBoolean hold = new AtomicBoolean();
        List<String> sent = new ArrayList<>();
        DerivedDestinationDeliveryPort destination = mock(DerivedDestinationDeliveryPort.class);
        when(destination.deliver(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> {
                    hold.set(true); // the hold comes on after the gate's first look, before the content is opened
                    call.<DerivedDestinationDeliveryPort.DeliveryRequest>getArgument(1).contentSource().open();
                    sent.add("opened");
                    return new DerivedDestinationDeliveryPort.DeliveryReceipt("r", "l");
                });
        DerivedDestinationDeliveryPort gated = new HeldSendGate((e, c) -> hold.get()).gated(destination);

        assertThrows(HeldSendGate.SendHeld.class, () -> gated.deliver(connection(),
                split(Map.of("packageId", caseId.value().toString()), () -> new ByteArrayInputStream(new byte[] {1}))));

        assertTrue(sent.isEmpty(), "the content was never handed over");
    }

    /** An adapter that reports the refusal under a failure of its own, dropping the cause: it is still a hold. */
    @Test
    void aRefusalIsAHoldEvenWhenTheAdapterDropsItsCause() {
        AtomicBoolean hold = new AtomicBoolean();
        DerivedDestinationDeliveryPort destination = mock(DerivedDestinationDeliveryPort.class);
        when(destination.deliver(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> {
                    hold.set(true);
                    try {
                        call.<DerivedDestinationDeliveryPort.DeliveryRequest>getArgument(1).contentSource().open();
                    } catch (RuntimeException swallowed) {
                        throw new IllegalStateException("send failed"); // no cause kept
                    }
                    return new DerivedDestinationDeliveryPort.DeliveryReceipt("r", "l");
                });
        DerivedDestinationDeliveryPort gated = new HeldSendGate((e, c) -> hold.get()).gated(destination);

        HeldSendGate.SendHeld held = assertThrows(HeldSendGate.SendHeld.class, () -> gated.deliver(connection(),
                split(Map.of("packageId", caseId.value().toString()), () -> new ByteArrayInputStream(new byte[] {1}))));
        assertEquals(HeldSendGate.SendHeld.HELD, held.reason());
        assertEquals("send failed", held.getSuppressed()[0].getMessage(), "the adapter's own failure is kept");

        DeliveryPort folder = new DeliveryPort() {
            @Override
            public DeliveryDescriptor describe(TenantId tenantId) {
                return new DeliveryDescriptor("folder", null, null);
            }

            @Override
            public BatchDeliveryReference deliverBatch(DeliveryBatch batch) {
                hold.set(true); // after the gate's first look, before the content is opened
                try {
                    batch.items().get(0).contentSource().open();
                } catch (RuntimeException swallowed) {
                    throw new IllegalStateException("write failed"); // no cause kept
                }
                return new BatchDeliveryReference("folder", "ref", List.of());
            }
        };
        hold.set(false);
        HeldSendGate.SendHeld batchHeld = assertThrows(HeldSendGate.SendHeld.class,
                () -> new HeldSendGate((e, c) -> hold.get()).gated(folder).deliverBatch(batchOf(1)));
        assertEquals(HeldSendGate.SendHeld.HELD, batchHeld.reason());
        assertEquals("write failed", batchHeld.getSuppressed()[0].getMessage());
    }

    /** A failure of the adapter's own, with no refusal by the gate, stays the adapter's. */
    @Test
    void aFailureWithNoRefusalStaysTheAdaptersOwn() {
        DerivedDestinationDeliveryPort destination = mock(DerivedDestinationDeliveryPort.class);
        when(destination.deliver(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new IllegalStateException("down"));
        DerivedDestinationDeliveryPort gated = new HeldSendGate((e, c) -> false).gated(destination);

        IllegalStateException down = assertThrows(IllegalStateException.class, () -> gated.deliver(connection(),
                split(Map.of("packageId", caseId.value().toString()), () -> new ByteArrayInputStream(new byte[] {1}))));
        assertEquals("down", down.getMessage());
    }

    @Test
    void aSplitThatNamesNoCaseIsRefused() {
        DerivedDestinationDeliveryPort destination = mock(DerivedDestinationDeliveryPort.class);
        DerivedDestinationDeliveryPort gated = new HeldSendGate((e, c) -> false).gated(destination);

        for (Map<String, String> metadata : List.of(Map.<String, String>of(), Map.of("packageId", "not-an-id"))) {
            HeldSendGate.SendHeld held = assertThrows(HeldSendGate.SendHeld.class, () -> gated.deliver(connection(),
                    split(metadata, () -> new ByteArrayInputStream(new byte[] {1}))));
            assertEquals(HeldSendGate.SendHeld.CASE_UNKNOWN, held.reason());
        }
        org.mockito.Mockito.verifyNoInteractions(destination);
    }
}
