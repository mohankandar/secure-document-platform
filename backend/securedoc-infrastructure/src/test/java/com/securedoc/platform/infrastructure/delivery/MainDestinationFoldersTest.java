package com.securedoc.platform.infrastructure.delivery;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * R27-C2 (design chat 18 Dec 08:29): an entity's own folder never overlaps another entity's folder or LexaVault's own
 * folders, after links and ".." are resolved. Fail closed.
 */
class MainDestinationFoldersTest {
    @TempDir Path temp;
    private Path base;
    private Path export;
    private Path storage;
    private Path work;
    private final MainDestinationTestRepository repository = new MainDestinationTestRepository();
    private final TenantId entityA = TenantId.generate();
    private final TenantId entityB = TenantId.generate();

    @BeforeEach
    void folders() throws IOException {
        base = temp.toRealPath();
        export = Files.createDirectories(base.resolve("lexavault/export"));
        storage = Files.createDirectories(base.resolve("lexavault/storage"));
        work = Files.createDirectories(base.resolve("lexavault/work"));
        Files.createDirectories(base.resolve("shares/a"));
        Files.createDirectories(base.resolve("shares/b"));
    }

    private MainDestinationFolders rule() {
        return new MainDestinationFolders(List.of(export, storage, work), repository);
    }

    private Optional<String> refusal(String path) {
        return rule().refusal(entityA, IntegrationConnectionId.generate(), path);
    }

    @Test
    void onlyAFullPathWithoutClimbingIsTaken() {
        assertEquals(Optional.of(MainDestinationFolders.NOT_A_PATH), refusal("shares/a"));
        assertEquals(Optional.of(MainDestinationFolders.NOT_A_PATH), refusal(base.resolve("shares/b/../a").toString()));
        assertEquals(Optional.of(MainDestinationFolders.NOT_A_PATH), refusal(" "));
        assertEquals(Optional.of(MainDestinationFolders.NOT_A_PATH), refusal(null));
        assertEquals(Optional.empty(), refusal(base.resolve("shares/a").toString()));
        // Not made yet: checked by the nearest folder above it that is there.
        assertEquals(Optional.empty(), refusal(base.resolve("shares/new/deeper").toString()));
    }

    @Test
    void neverInsideOrHoldingOneOfLexaVaultsOwnFolders() {
        for (Path own : List.of(export, storage, work)) {
            assertEquals(Optional.of(MainDestinationFolders.LEXAVAULT), refusal(own.toString()), own.toString());
            assertEquals(Optional.of(MainDestinationFolders.LEXAVAULT), refusal(own.resolve("entity-a").toString()));
        }
        assertEquals(Optional.of(MainDestinationFolders.LEXAVAULT), refusal(base.resolve("lexavault").toString()), "holds them");
        assertEquals(Optional.of(MainDestinationFolders.LEXAVAULT), refusal(base.toString()), "holds them");
        // A name that only starts the same is another folder.
        assertEquals(Optional.empty(), refusal(base.resolve("lexavault/export-entity-a").toString()));
    }

    @Test
    void neverInsideOrHoldingAnotherEntitysFolderOrAnyOtherFolderConnection() {
        repository.mainFolder(entityB, base.resolve("shares/b").toString(), false);
        repository.splitShare(entityA, base.resolve("shares/splits").toString());
        assertEquals(Optional.of(MainDestinationFolders.SHARED), refusal(base.resolve("shares/b").toString()));
        assertEquals(Optional.of(MainDestinationFolders.SHARED), refusal(base.resolve("shares/b/entity-a").toString()));
        assertEquals(Optional.of(MainDestinationFolders.SHARED), refusal(base.resolve("shares").toString()));
        assertEquals(Optional.of(MainDestinationFolders.SHARED), refusal(base.resolve("shares/splits/main").toString()),
                "the entity's own split folder too");
        assertEquals(Optional.empty(), refusal(base.resolve("shares/a").toString()));
        assertEquals(Optional.empty(), refusal(base.resolve("shares/b2").toString()));
    }

    @Test
    void aMainDestinationIsNotRefusedForItsOwnSavedFolder() {
        IntegrationConnection own = repository.mainFolder(entityA, base.resolve("shares/a").toString(), true);
        assertEquals(Optional.empty(), rule().refusal(entityA, own.id(), base.resolve("shares/a/sub").toString()));
        assertEquals(Optional.of(MainDestinationFolders.SHARED),
                rule().refusal(entityB, IntegrationConnectionId.generate(), base.resolve("shares/a/sub").toString()));
    }

    /** R27-C2: a retired main destination's folder stays another entity's (its old cases are there), not its own entity's. */
    @Test
    void aRetiredFolderStillBlocksOtherEntitiesButNotItsOwn() {
        IntegrationConnection old = repository.mainFolder(entityA, base.resolve("shares/a").toString(), false);
        repository.save(old.retire(java.time.Instant.now()));
        assertEquals(Optional.empty(), rule().refusal(entityA, IntegrationConnectionId.generate(), base.resolve("shares/a").toString()));
        assertEquals(Optional.of(MainDestinationFolders.SHARED),
                rule().refusal(entityB, IntegrationConnectionId.generate(), base.resolve("shares/a").toString()));
    }

    @Test
    void aLinkIsNeverGoneThroughAndALinkedFolderOfLexaVaultsCountsAsWhereItPoints() throws IOException {
        Path link = base.resolve("shares/to-export");
        try {
            Files.createSymbolicLink(link, export);
        } catch (IOException | UnsupportedOperationException notAllowed) {
            assumeTrue(false, "links can't be made here");
        }
        assertEquals(Optional.of(MainDestinationFolders.LINK), refusal(link.toString()));
        assertEquals(Optional.of(MainDestinationFolders.LINK), refusal(link.resolve("entity-a").toString()));
        // LexaVault's folder named through a link: the real folder is protected.
        MainDestinationFolders linked = new MainDestinationFolders(List.of(link), repository);
        assertEquals(Optional.of(MainDestinationFolders.LEXAVAULT),
                linked.refusal(entityA, IntegrationConnectionId.generate(), export.resolve("entity-a").toString()));
    }

    @Test
    void aRefusalNeverRepeatsThePath() {
        String path = base.resolve("lexavault/export/SECRET-NAME").toString();
        String reason = refusal(path).orElseThrow();
        assertFalse(reason.contains("SECRET-NAME"), reason);
        assertTrue(MainDestinationFolders.overlaps(export, export.resolve("x")));
    }
}
