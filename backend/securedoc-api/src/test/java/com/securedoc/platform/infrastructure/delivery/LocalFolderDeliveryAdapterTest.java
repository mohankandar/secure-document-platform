package com.securedoc.platform.infrastructure.delivery;

import com.securedoc.platform.application.port.out.DeliveryPort;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0023 (B4, #200, #201): the delivery record names no file and holds no absolute path. */
class LocalFolderDeliveryAdapterTest {

    @Test
    void theRecordedLocationHasIdsOnlyWhileTheFileKeepsItsNameOnDisk(@TempDir Path root) throws Exception {
        LocalDeliveryProperties properties = new LocalDeliveryProperties();
        properties.setOutputPath(root.toString());
        LocalFolderDeliveryAdapter adapter = new LocalFolderDeliveryAdapter(properties);
        TenantId tenant = TenantId.generate();
        PackageId packageId = PackageId.generate();
        DocumentId documentId = DocumentId.generate();
        byte[] body = "PDF".getBytes(StandardCharsets.UTF_8);
        DeliveryPort.DeliveryItem item = new DeliveryPort.DeliveryItem(documentId, "doc-1", "MARKER-borrower-name.pdf",
                () -> new ByteArrayInputStream(body), body.length, "application/pdf", null, null);

        DeliveryPort.BatchDeliveryReference result = adapter.deliverBatch(new DeliveryPort.DeliveryBatch(tenant, packageId, 1,
                "sub-1", null, Map.of(), Map.of(), List.of(item), null));

        String location = result.documents().get(0).location();
        assertEquals("local-folder:" + packageId.value() + "/cycle-1/" + documentId.value(), location);
        assertFalse(location.contains("MARKER"), location);
        assertFalse(location.contains(root.toString()), location);
        // The delivered file itself is unchanged: the destination still receives the original name.
        Path delivered = root.resolve(tenant.value().toString()).resolve(packageId.value().toString())
                .resolve("cycle-1").resolve(documentId.value().toString()).resolve("MARKER-borrower-name.pdf");
        assertArrayEquals(body, Files.readAllBytes(delivered));
        assertFalse(Files.exists(delivered.getParent().getParent().resolve("versions.json")),
                "a case of one batch: the folder is exactly as before");
    }

    /**
     * Task 0104: the cycle folder of a later batch holds {@code versions.json}: per document its lineage, version and
     * the version it follows; ids only, never a name. The same delivery again is recognised as already published.
     */
    @Test
    void aLaterBatchSaysWhichVersionEachDocumentIsAndWhichOneItFollows(@TempDir Path root) throws Exception {
        LocalDeliveryProperties properties = new LocalDeliveryProperties();
        properties.setOutputPath(root.toString());
        LocalFolderDeliveryAdapter adapter = new LocalFolderDeliveryAdapter(properties);
        TenantId tenant = TenantId.generate();
        PackageId packageId = PackageId.generate();
        DocumentId v2 = DocumentId.generate();
        java.util.UUID lineage = java.util.UUID.randomUUID();
        byte[] body = "PDF v2".getBytes(StandardCharsets.UTF_8);
        DeliveryPort.DeliveryItem item = new DeliveryPort.DeliveryItem(v2, "doc-1", "MARKER-contract.pdf",
                () -> new ByteArrayInputStream(body), body.length, "application/pdf", null, null);
        var context = new DeliveryPort.DeliveryContext(null, null, List.of(), List.of(
                new com.securedoc.platform.application.port.out.CaseBatchScope.Version(v2.value(), lineage, 2, lineage)));
        DeliveryPort.DeliveryBatch batch = new DeliveryPort.DeliveryBatch(tenant, packageId, 2, "sub-2", null, Map.of(),
                Map.of(), List.of(item), null, null, null, context);

        adapter.deliverBatch(batch);

        Path cycle = root.resolve(tenant.value().toString()).resolve(packageId.value().toString()).resolve("cycle-2");
        String versions = Files.readString(cycle.resolve("versions.json"));
        assertEquals("{\"documents\":[{\"documentId\":\"" + v2.value() + "\",\"lineageId\":\"" + lineage
                + "\",\"version\":2,\"replacesDocumentId\":\"" + lineage + "\"}]}\n", versions);
        assertFalse(versions.contains("MARKER"));
        assertArrayEquals(body, Files.readAllBytes(cycle.resolve(v2.value().toString()).resolve("MARKER-contract.pdf")));

        assertTrue(adapter.deliverBatch(batch).alreadyReceived(), "the same delivery again: already published");
    }

    /** The file is read back before the folder is published: its SHA-256 must be the redacted copy's. */
    @Test
    void aWrittenFileThatDoesNotMatchItsChecksumIsNeverPublished(@TempDir Path root) throws Exception {
        LocalDeliveryProperties properties = new LocalDeliveryProperties();
        properties.setOutputPath(root.toString());
        LocalFolderDeliveryAdapter adapter = new LocalFolderDeliveryAdapter(properties);
        TenantId tenant = TenantId.generate();
        PackageId packageId = PackageId.generate();
        byte[] body = "PDF".getBytes(StandardCharsets.UTF_8);
        String other = sha256("PDX".getBytes(StandardCharsets.UTF_8));
        DeliveryPort.DeliveryItem item = new DeliveryPort.DeliveryItem(DocumentId.generate(), "doc-1", "a.pdf",
                () -> new ByteArrayInputStream(body), body.length, "application/pdf", "SHA-256", other);

        var failed = assertThrows(com.securedoc.platform.application.exception.TechnicalDependencyException.class,
                () -> adapter.deliverBatch(new DeliveryPort.DeliveryBatch(tenant, packageId, 1, "sub-1", null, Map.of(),
                        Map.of(), List.of(item), null)));
        assertTrue(failed.retryable());
        Path tenantDir = root.resolve(tenant.value().toString());
        assertFalse(Files.exists(tenantDir.resolve(packageId.value().toString()).resolve("cycle-1")), "nothing published");
        try (var staged = Files.walk(tenantDir)) {
            assertTrue(staged.noneMatch(Files::isRegularFile), "the staged copy is removed");
        }

        DeliveryPort.DeliveryItem right = new DeliveryPort.DeliveryItem(item.documentId(), "doc-1", "a.pdf",
                () -> new ByteArrayInputStream(body), body.length, "application/pdf", "SHA-256",
                sha256(body).toUpperCase(java.util.Locale.ROOT));
        adapter.deliverBatch(new DeliveryPort.DeliveryBatch(tenant, packageId, 1, "sub-1", null, Map.of(), Map.of(),
                List.of(right), null));
        assertTrue(Files.isDirectory(tenantDir.resolve(packageId.value().toString()).resolve("cycle-1")),
                "the right bytes are published, whatever the checksum's letter case");

        DeliveryPort.DeliveryItem otherAlgorithm = new DeliveryPort.DeliveryItem(DocumentId.generate(), "doc-2", "b.pdf",
                () -> new ByteArrayInputStream(body), body.length, "application/pdf", "MD5", "0".repeat(32));
        assertThrows(com.securedoc.platform.application.exception.TechnicalDependencyException.class,
                () -> adapter.deliverBatch(new DeliveryPort.DeliveryBatch(tenant, PackageId.generate(), 1, "sub-2", null,
                        Map.of(), Map.of(), List.of(otherAlgorithm), null)), "a checksum that can't be compared fails");
    }

    private static String sha256(byte[] bytes) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
