package com.securedoc.platform.infrastructure.intake.trigger;

import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReaderPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReading;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Format;
import com.securedoc.platform.domain.document.SensitivityLevel;
import com.securedoc.platform.domain.pipeline.PipelinePriority;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0293: the customer's own JSON and XML trigger files, read through a folder's rule. Made-up values only. */
class TriggerFileReaderTest {

    private final TriggerFileReader reader = new TriggerFileReader();

    private static final String XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Package>
              <Contract>
                <Number>4471200981</Number>
                <Owner><First>Dana</First><Last>Lee</Last></Owner>
                <SaleDate>2026-11-30</SaleDate>
                <Handling>RUSH</Handling>
              </Contract>
              <Documents>
                <Document><File>purchase-agreement.pdf</File><Id>D-1</Id></Document>
                <Document><File>ach-authorisation.pdf</File><Id>D-2</Id><Replaces>D-0</Replaces></Document>
              </Documents>
            </Package>
            """;

    private static TriggerFileRule xmlRule() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("contract_number", "/Package/Contract/Number");
        fields.put("first_name", "/Package/Contract/Owner/First");
        fields.put("last_name", "/Package/Contract/Owner/Last");
        fields.put("sale_date", "/Package/Contract/SaleDate");
        fields.put("member_number", "/Package/Contract/Member");
        return new TriggerFileRule(Format.XML, "*.xml", fields, "/Package/Documents/Document", "File", "Id", "Replaces",
                "/Package/Contract/Handling", Map.of("RUSH", "URGENT"), null, Map.of(), null, null);
    }

    private TriggerFileReading read(TriggerFileRule rule, String content) {
        assertEquals(List.of(), rule.problems());
        return reader.read(rule, content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void theDesignsXmlExampleIsReadFieldByField() {
        TriggerFileReading r = read(xmlRule(), XML);
        assertNull(r.refusal());
        assertEquals("4471200981", r.identifiers().get("contract_number"));
        assertEquals("Dana", r.identifiers().get("first_name"));
        assertEquals("Lee", r.identifiers().get("last_name"));
        assertEquals("2026-11-30", r.identifiers().get("sale_date"));
        assertFalse(r.identifiers().containsKey("member_number"));
        assertEquals(List.of("member_number"), r.notFound(), "a value found nowhere keeps the folder's setting");
        assertEquals(PipelinePriority.URGENT, r.priority());
        assertNull(r.level(), "no level path: the folder's level");
        assertEquals(2, r.files().size());
        assertEquals("purchase-agreement.pdf", r.files().get(0).name());
        assertEquals("D-1", r.files().get(0).documentId());
        assertNull(r.files().get(0).replaces());
        assertEquals("D-0", r.files().get(1).replaces());
        assertFalse(r.toString().contains("4471200981"), "no value in the text form");
        assertFalse(r.toString().contains("Dana"));
    }

    @Test
    void theDesignsJsonExampleIsReadWithItsLevelTable() {
        String json = """
                { "deal": { "id": "4471200981", "buyer": { "given": "Dana", "family": "Lee" } },
                  "attachments": [ { "name": "purchase-agreement.pdf" }, { "name": "ach-authorisation.pdf" } ],
                  "class": "Restricted" }
                """;
        TriggerFileRule rule = new TriggerFileRule(Format.JSON, "deal.json",
                Map.of("contract_number", "/deal/id", "first_name", "/deal/buyer/given", "last_name", "/deal/buyer/family"),
                "/attachments", "/name", null, null, null, Map.of(), "/class", Map.of("Restricted", "CONFIDENTIAL"),
                null, null);
        TriggerFileReading r = read(rule, json);
        assertNull(r.refusal());
        assertEquals("4471200981", r.identifiers().get("contract_number"));
        assertEquals("Dana", r.identifiers().get("first_name"));
        assertEquals(SensitivityLevel.CONFIDENTIAL, r.level());
        assertNull(r.priority());
        assertEquals(List.of("purchase-agreement.pdf", "ach-authorisation.pdf"),
                r.files().stream().map(TriggerFileReading.ListedFile::name).toList());
    }

    @Test
    void aJsonNumberAndAPlainListOfNamesAreRead() {
        TriggerFileRule rule = new TriggerFileRule(Format.JSON, "*.json", Map.of("contract_number", "/n"), "/files",
                null, null, null, "/p", Map.of(), "/l", Map.of(), null, null);
        TriggerFileReading r = read(rule, "{\"n\": 4471200981, \"files\": [\"a.pdf\", \"b.pdf\"], \"p\": \"low\", \"l\": \"highly_confidential\"}");
        assertEquals("4471200981", r.identifiers().get("contract_number"));
        assertEquals(2, r.files().size());
        assertEquals(PipelinePriority.LOW, r.priority(), "our own word needs no table entry");
        assertEquals(SensitivityLevel.HIGHLY_CONFIDENTIAL, r.level());
    }

    @Test
    void noFileListMeansEveryPdf() {
        TriggerFileRule rule = new TriggerFileRule(Format.JSON, "*.json", Map.of(), "/files", null, null, null, null,
                Map.of(), null, Map.of(), null, null);
        TriggerFileReading r = read(rule, "{}");
        assertNull(r.refusal());
        assertNull(r.files());
        assertEquals(List.of("files"), r.notFound());
    }

    @Test
    void anUnknownPriorityOrLevelWordIsRefusedNeverGuessed() {
        TriggerFileRule rule = xmlRule();
        TriggerFileReading r = read(rule, XML.replace("RUSH", "SOON"));
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, r.refusal());
        assertEquals("priority", r.refusedAt());
        TriggerFileRule level = new TriggerFileRule(Format.JSON, "*.json", Map.of(), null, null, null, null, null,
                Map.of(), "/l", Map.of(), null, null);
        assertEquals("level", read(level, "{\"l\": \"Secret\"}").refusedAt());
    }

    @Test
    void aListOrObjectWhereOneValueIsWantedIsRefused() {
        TriggerFileRule rule = new TriggerFileRule(Format.JSON, "*.json", Map.of(), null, null, null, null, "/p",
                Map.of(), null, Map.of(), null, null);
        assertEquals("priority", read(rule, "{\"p\": [\"LOW\", \"URGENT\"]}").refusedAt());
        assertEquals("priority", read(rule, "{\"p\": {\"x\": \"LOW\"}}").refusedAt());
        TriggerFileRule xml = new TriggerFileRule(Format.XML, "*.xml", Map.of(), null, null, null, null,
                "/Package/Contract", Map.of(), null, Map.of(), null, null);
        assertEquals("priority", read(xml, XML).refusedAt(), "an element holding elements is not one value");
    }

    @Test
    void aDoctypeIsRefusedAndNoEntityIsEverRead(@TempDir Path dir) throws Exception {
        Path secret = dir.resolve("outside.txt");
        Files.writeString(secret, "OUTSIDE-VALUE");
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE p [<!ENTITY x SYSTEM \"" + secret.toUri() + "\">]>"
                + "<Package><Contract><Number>&x;</Number></Contract></Package>";
        TriggerFileReading r = read(xmlRule(), xxe);
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, r.refusal());
        assertEquals("file", r.refusedAt());
        String bomb = "<?xml version=\"1.0\"?><!DOCTYPE p [<!ENTITY a \"aaaa\"><!ENTITY b \"&a;&a;&a;&a;\">]><Package>&b;</Package>";
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, read(xmlRule(), bomb).refusal());
    }

    @Test
    void aFileOverOneMebibyteIsRefusedUnread() {
        byte[] big = new byte[TriggerFileReaderPort.MAX_BYTES + 1];
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, reader.read(xmlRule(), big).refusal());
    }

    @Test
    void unreadableContentIsRefused() {
        assertEquals("file", read(xmlRule(), "<Package><unclosed></Package>").refusedAt());
        TriggerFileRule json = new TriggerFileRule(Format.JSON, "*.json", Map.of("a", "/a"), null, null, null, null,
                null, Map.of(), null, Map.of(), null, null);
        assertEquals("file", read(json, "{not json").refusedAt());
        assertEquals("file", read(json, "\"just text\"").refusedAt());
    }

    @Test
    void theEntityCheckRefusesAFileMeantForAnotherEntity() {
        TriggerFileRule rule = new TriggerFileRule(Format.XML, "*.xml", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), "/Package/Entity", "NORTH");
        assertNull(read(rule, "<Package><Entity> NORTH </Entity></Package>").refusal());
        assertEquals(IntakeRejectionCode.WRONG_ENTITY, read(rule, "<Package><Entity>SOUTH</Entity></Package>").refusal());
        assertEquals(IntakeRejectionCode.WRONG_ENTITY, read(rule, "<Package/>").refusal(), "missing: refused too");
    }

    @Test
    void aFileEntryWithoutANameIsRefused() {
        assertEquals("files", read(xmlRule(), XML.replace("<File>ach-authorisation.pdf</File>", "")).refusedAt());
    }

    @Test
    void severalValuesForOneFieldAreKeptForTheFieldRulesToJudge() {
        TriggerFileRule rule = new TriggerFileRule(Format.XML, "*.xml", Map.of("borrower", "/P/B"), null, null, null,
                null, null, Map.of(), null, Map.of(), null, null);
        TriggerFileReading r = read(rule, "<P><B>Dana Lee</B><B>Sam Lee</B></P>");
        assertEquals(com.securedoc.platform.application.casefields.CaseFieldText.several(List.of("Dana Lee", "Sam Lee")),
                r.identifiers().get("borrower"));
    }

    @Test
    void aMarkersContentIsNotRead() {
        TriggerFileRule marker = new TriggerFileRule(Format.MARKER, "*.lck", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null);
        TriggerFileReading r = read(marker, "anything <at all>");
        assertNull(r.refusal());
        assertNull(r.files());
        assertTrue(r.identifiers().isEmpty());
    }
}
