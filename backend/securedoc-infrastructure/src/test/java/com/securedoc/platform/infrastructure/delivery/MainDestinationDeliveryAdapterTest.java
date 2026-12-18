package com.securedoc.platform.infrastructure.delivery;

import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.port.out.DeliveryPort;
import com.securedoc.platform.application.port.out.MainDestinationFolderRule;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R27-C2: each entity's cases go to its own main destination (its folder or its document store), else to the
 * install's export folder. Fail closed: switched off or not set up waits (LV-DLV-006), never another place.
 */
class MainDestinationDeliveryAdapterTest {
    private static final byte[] BODY = "synthetic redacted pdf".getBytes(StandardCharsets.UTF_8);

    @TempDir Path temp;
    private Path installRoot;
    private Path folderA;
    private final MainDestinationTestRepository repository = new MainDestinationTestRepository();
    private final TenantId entityA = TenantId.generate();
    private final TenantId entityB = TenantId.generate();

    @BeforeEach
    void folders() throws IOException {
        Path base = temp.toRealPath();
        installRoot = Files.createDirectories(base.resolve("lexavault/export"));
        folderA = Files.createDirectories(base.resolve("shares/entity-a"));
    }

    private MainDestinationDeliveryAdapter router(boolean installFolder) {
        return router(installFolder, new MainDestinationFolders(List.of(installRoot), repository));
    }

    private MainDestinationDeliveryAdapter router(boolean installFolder, MainDestinationFolderRule rule) {
        LocalDeliveryProperties properties = new LocalDeliveryProperties();
        properties.setOutputPath(installRoot.toString());
        return new MainDestinationDeliveryAdapter(repository, new LocalFolderDeliveryAdapter(properties), null, rule, installFolder);
    }

    @Test
    void anEntitysCasesGoToItsOwnFolderAndAnotherEntitysToTheInstallsFolder() throws IOException {
        IntegrationConnection own = repository.mainFolder(entityA, folderA.toString(), true);
        MainDestinationDeliveryAdapter router = router(true);
        PackageId caseA = PackageId.generate();
        DocumentId docA = DocumentId.generate();

        DeliveryPort.BatchDeliveryReference delivered = router.deliverBatch(batch(entityA, caseA, docA));

        assertEquals(LocalFolderDeliveryAdapter.ENTITY_FOLDER, delivered.destinationType());
        assertEquals("entity-folder:" + caseA.value() + "/cycle-1/" + docA.value(), delivered.documents().get(0).location());
        // In the entity's folder itself, with no entity folder in it, and nothing in the install's folder.
        Path file = folderA.resolve(caseA.value() + "/cycle-1/" + docA.value() + "/a.pdf");
        assertArrayEquals(BODY, Files.readAllBytes(file));
        assertTrue(files(installRoot).isEmpty(), "nothing in the install's folder");
        assertTrue(files(folderA.resolve(".staging")).isEmpty(), "nothing left in its staging place");
        DeliveryPort.DeliveryDescriptor described = router.describe(entityA);
        assertEquals(LocalFolderDeliveryAdapter.ENTITY_FOLDER, described.destinationType());
        assertEquals(own.id(), described.connectionId());

        PackageId caseB = PackageId.generate();
        DeliveryPort.BatchDeliveryReference other = router.deliverBatch(batch(entityB, caseB, DocumentId.generate()));
        assertEquals("local-folder", other.destinationType());
        assertEquals(1, files(installRoot.resolve(entityB.value().toString())).size());
        assertEquals(1, files(folderA).size(), "entity B's case never in entity A's folder");
    }

    @Test
    void aMainDestinationSwitchedOffWaitsForItAndNothingIsWrittenAnywhere() throws IOException {
        repository.mainFolder(entityA, folderA.toString(), false);
        MainDestinationDeliveryAdapter router = router(true);
        assertWaits(() -> router.deliverBatch(batch(entityA, PackageId.generate(), DocumentId.generate())));
        assertWaits(() -> router.describe(entityA));
        assertWaits(() -> router.checkDestination(entityA));
        assertTrue(files(installRoot).isEmpty());
        assertTrue(files(folderA).isEmpty());

        // The same for a document store switched off.
        repository.store(entityB, false);
        assertWaits(() -> router.deliverBatch(batch(entityB, PackageId.generate(), DocumentId.generate())));
        assertTrue(files(installRoot).isEmpty());
    }

    @Test
    void withoutAMainDestinationAndWithoutAnInstallFolderItWaits() throws IOException {
        MainDestinationDeliveryAdapter router = router(false);
        assertWaits(() -> router.deliverBatch(batch(entityB, PackageId.generate(), DocumentId.generate())));
        assertTrue(files(installRoot).isEmpty());
    }

    @Test
    void aDocumentStoreTheInstallCantReachWaitsAndNeverGoesToAFolder() throws IOException {
        repository.store(entityA, true);
        MainDestinationDeliveryAdapter router = router(true);
        TechnicalDependencyException refused = assertWaits(() -> router.deliverBatch(batch(entityA, PackageId.generate(), DocumentId.generate())));
        assertTrue(refused.getMessage().contains("Document store delivery is not available"), refused.getMessage());
        assertTrue(files(installRoot).isEmpty());
    }

    @Test
    void anEntitysFolderThatIsGoneIsDownAndIsNeverMadeAgain() throws IOException {
        Path gone = folderA.resolveSibling("unmounted");
        repository.mainFolder(entityA, gone.toString(), true);
        MainDestinationDeliveryAdapter router = router(true);
        TechnicalDependencyException down = assertThrows(TechnicalDependencyException.class,
                () -> router.deliverBatch(batch(entityA, PackageId.generate(), DocumentId.generate())));
        assertEquals(LvErrorCode.DLV_001, down.lvCode());
        assertTrue(down.retryable(), "tried again later");
        assertFalse(Files.exists(gone), "never made again where it was");
        assertThrows(TechnicalDependencyException.class, () -> router.checkDestination(entityA));
        assertFalse(Files.exists(gone));
    }

    @Test
    void aFolderRefusedSinceItWasSavedIsCheckedAgainAtEachUse() throws IOException {
        repository.mainFolder(entityA, folderA.toString(), true);
        MainDestinationDeliveryAdapter router = router(true, (tenant, id, path) -> Optional.of(MainDestinationFolders.SHARED));
        assertWaits(() -> router.deliverBatch(batch(entityA, PackageId.generate(), DocumentId.generate())));
        assertWaits(() -> router.checkDestination(entityA));
        assertTrue(files(folderA).isEmpty());
    }

    @Test
    void theTestOfAFolderWritesAndDeletesATestFileOnly() throws IOException {
        IntegrationConnection own = repository.mainFolder(entityA, folderA.toString(), false);
        router(true).testConnection(own);
        assertTrue(files(folderA).isEmpty(), "no file left");
        IntegrationConnection gone = repository.mainFolder(entityB, folderA.resolveSibling("gone").toString(), false);
        assertEquals(LvErrorCode.DLV_001, assertThrows(TechnicalDependencyException.class,
                () -> router(true).testConnection(gone)).lvCode());
    }

    private static TechnicalDependencyException assertWaits(Executable call) {
        TechnicalDependencyException waits = assertThrows(TechnicalDependencyException.class, call);
        assertEquals(LvErrorCode.DLV_006, waits.lvCode());
        assertFalse(waits.retryable(), "waits for IT (NEEDS_IT), not tried again");
        return waits;
    }

    private static DeliveryPort.DeliveryBatch batch(TenantId entity, PackageId pkg, DocumentId doc) {
        DeliveryPort.DeliveryItem item = new DeliveryPort.DeliveryItem(doc, "source", "a.pdf",
                () -> new ByteArrayInputStream(BODY), BODY.length, "application/pdf", null, null);
        return new DeliveryPort.DeliveryBatch(entity, pkg, 1, "submission", null, Map.of(), Map.of(), List.of(item),
                DeliveryPort.NOOP_PROGRESS);
    }

    /** Every regular file under the folder (none when it is not there). */
    private static List<Path> files(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) return List.of();
        try (Stream<Path> all = Files.walk(folder)) {
            return all.filter(Files::isRegularFile).toList();
        }
    }
}
