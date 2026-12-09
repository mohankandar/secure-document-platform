package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import com.securedoc.platform.application.intake.watched.WatchedFolderCandidate;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Format;
import com.securedoc.platform.domain.document.SensitivityLevel;
import com.securedoc.platform.domain.pipeline.PipelinePriority;
import com.securedoc.platform.infrastructure.intake.trigger.TriggerFileReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0293: an entity folder's drops read through its trigger file rule. Made-up files and values only. */
class TriggerMappingFolderTest {

    @TempDir
    Path root;

    private static final TriggerFileRule XML = new TriggerFileRule(Format.XML, "*.xml",
            Map.of("contract_number", "/Package/Number"), "/Package/Documents/Document", "File", "Id", null,
            "/Package/Handling", Map.of("RUSH", "URGENT"), "/Package/Class", Map.of("Restricted", "CONFIDENTIAL"),
            null, null);

    private LocalWatchedFolderSourceAdapter adapter(TriggerFileRule rule, Integer version) {
        WatchedFolderProperties properties = new WatchedFolderProperties();
        properties.setRootPath(root.toString());
        properties.setProcessingDirectory("_processing");
        properties.setArchiveDirectory("_archive");
        properties.setProblemDirectory("_problem");
        return LocalWatchedFolderSourceAdapter.forRoot(properties, root, rule, version, new TriggerFileReader());
    }

    private Path drop(String name, String... pdfs) throws Exception {
        Path folder = Files.createDirectories(root.resolve(name));
        for (String pdf : pdfs) Files.writeString(folder.resolve(pdf), "%PDF-1.7 made up");
        return folder;
    }

    private static String xml(String... files) {
        StringBuilder docs = new StringBuilder();
        for (int i = 0; i < files.length; i++) {
            docs.append("<Document><File>").append(files[i]).append("</File><Id>D-").append(i + 1).append("</Id></Document>");
        }
        return "<Package><Number>4471200981</Number><Handling>RUSH</Handling><Class>Restricted</Class><Documents>"
                + docs + "</Documents></Package>";
    }

    private WatchedFolderCandidate only(LocalWatchedFolderSourceAdapter adapter) {
        List<WatchedFolderCandidate> found = adapter.discover();
        assertEquals(1, found.size());
        return found.get(0);
    }

    @Test
    void anXmlDropGivesItsFieldsFilesPriorityLevelAndVersion() throws Exception {
        Path folder = drop("deal-1", "a.pdf", "b.pdf");
        Files.writeString(folder.resolve("deal.xml"), xml("a.pdf", "b.pdf"));
        WatchedFolderCandidate c = only(adapter(XML, 4));
        assertTrue(c.manifestValid(), String.valueOf(c.rejectionCode()));
        assertEquals("4471200981", c.businessIdentifiers().get("contract_number"));
        assertEquals(List.of("a.pdf", "b.pdf"), c.documents().stream().map(d -> d.fileName()).toList());
        assertEquals("D-2", c.documents().get(1).sourceDocumentId());
        assertEquals(PipelinePriority.URGENT, c.priority());
        assertEquals(SensitivityLevel.CONFIDENTIAL, c.level());
        assertEquals(4, c.triggerMappingVersion());
    }

    @Test
    void withoutItsTriggerFileTheDropWaits() throws Exception {
        drop("deal-2", "a.pdf");
        WatchedFolderCandidate c = only(adapter(XML, 4));
        assertFalse(c.triggerPresent());
        assertEquals(4, c.triggerMappingVersion());
    }

    @Test
    void aPdfTheListDoesNotNameRefusesTheDrop() throws Exception {
        Path folder = drop("deal-3", "a.pdf", "extra.pdf");
        Files.writeString(folder.resolve("deal.xml"), xml("a.pdf"));
        WatchedFolderCandidate c = only(adapter(XML, 1));
        assertEquals(IntakeRejectionCode.UNLISTED_FILE, c.rejectionCode());
    }

    @Test
    void anUnlistedNonPdfIsLeftAsToday() throws Exception {
        Path folder = drop("deal-3b", "a.pdf");
        Files.writeString(folder.resolve("notes.txt"), "made up");
        Files.writeString(folder.resolve("deal.xml"), xml("a.pdf"));
        assertTrue(only(adapter(XML, 1)).manifestValid());
    }

    @Test
    void twoTriggerFilesRefuseTheDrop() throws Exception {
        Path folder = drop("deal-4", "a.pdf");
        Files.writeString(folder.resolve("one.xml"), xml("a.pdf"));
        Files.writeString(folder.resolve("two.xml"), xml("a.pdf"));
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, only(adapter(XML, 1)).rejectionCode());
    }

    @Test
    void aListedFileThatIsMissingIsRefusedAsToday() throws Exception {
        Path folder = drop("deal-5", "a.pdf");
        Files.writeString(folder.resolve("deal.xml"), xml("a.pdf", "gone.pdf"));
        assertEquals(IntakeRejectionCode.MISSING_FILE, only(adapter(XML, 1)).rejectionCode());
    }

    @Test
    void aListedFileOutsideTheDropIsRefused() throws Exception {
        Path folder = drop("deal-6", "a.pdf");
        Files.writeString(folder.resolve("deal.xml"), xml("../a.pdf"));
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, only(adapter(XML, 1)).rejectionCode());
    }

    @Test
    void aDoctypeRefusesTheDrop() throws Exception {
        Path folder = drop("deal-7", "a.pdf");
        Files.writeString(folder.resolve("deal.xml"), "<!DOCTYPE p [<!ENTITY x \"y\">]>" + xml("a.pdf"));
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, only(adapter(XML, 1)).rejectionCode());
    }

    @Test
    void aMarkerTakesEveryPdfAndNoFields() throws Exception {
        TriggerFileRule marker = new TriggerFileRule(Format.MARKER, "*.lck", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null);
        Path folder = drop("deal-8", "a.pdf", "b.pdf");
        Files.writeString(folder.resolve("ready.lck"), "");
        WatchedFolderCandidate c = only(adapter(marker, 2));
        assertTrue(c.manifestValid());
        assertEquals(2, c.documents().size());
        assertTrue(c.businessIdentifiers().isEmpty(), "no fields from the folder name (owner 8 Dec)");
        assertNull(c.level());
    }

    @Test
    void aMarkerDropWithANonPdfIsRefusedAsToday() throws Exception {
        TriggerFileRule marker = new TriggerFileRule(Format.MARKER, "*.lck", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null);
        Path folder = drop("deal-9", "a.pdf");
        Files.writeString(folder.resolve("notes.txt"), "made up");
        Files.writeString(folder.resolve("ready.lck"), "");
        assertEquals(IntakeRejectionCode.UNSUPPORTED_FILE, only(adapter(marker, 2)).rejectionCode());
    }

    @Test
    void lexaVaultJsonUnderAnotherNameIsReadAsToday() throws Exception {
        Path folder = drop("deal-10", "a.pdf");
        Files.writeString(folder.resolve("ready.json"), "{\"businessIdentifiers\":{\"contract_number\":\"1\"},\"files\":[\"a.pdf\"]}");
        WatchedFolderCandidate c = only(adapter(TriggerFileRule.lexaVaultJson("ready.json"), 3));
        assertTrue(c.manifestValid());
        assertEquals("1", c.businessIdentifiers().get("contract_number"));
        assertEquals(3, c.triggerMappingVersion());
    }

    @Test
    void noRuleIsTheInstalledDefaultWithNoVersion() throws Exception {
        Path folder = drop("deal-11", "a.pdf");
        Files.writeString(folder.resolve("manifest.json"), "{\"files\":[\"a.pdf\"]}");
        WatchedFolderCandidate c = only(adapter(null, 7));
        assertTrue(c.manifestValid());
        assertNull(c.triggerMappingVersion());
    }
}
