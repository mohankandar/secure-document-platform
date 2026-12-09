package com.securedoc.platform.application.intake.watched.trigger;

import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Format;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0293: what a folder's trigger file rule may say. */
class TriggerFileRuleTest {

    private static TriggerFileRule json(String pattern, Map<String, String> fields) {
        return new TriggerFileRule(Format.JSON, pattern, fields, null, null, null, null, null, Map.of(), null, Map.of(),
                null, null);
    }

    @Test
    void theDefaultIsTodaysLexaVaultJson() {
        TriggerFileRule rule = TriggerFileRule.lexaVaultJson("manifest.json");
        assertEquals(Format.LEXAVAULT_JSON, rule.format());
        assertEquals(List.of(), rule.problems());
        assertTrue(rule.matches("manifest.json"));
        assertTrue(rule.matches("MANIFEST.JSON"));
        assertFalse(rule.matches("manifest.json.tmp"));
    }

    @Test
    void aPatternHasOneStarAtMostAndNeverNamesAPdfOrAFolder() {
        assertEquals(List.of(), json("*.xml", Map.of()).problems());
        assertEquals(List.of(), json("deal-*.json", Map.of()).problems());
        for (String bad : List.of("", "*", "*.pdf", "a*b*.xml", "../x.json", "sub/x.json", "sub\\x.json", "..", "x?.json")) {
            assertFalse(json(bad, Map.of()).problems().isEmpty(), bad);
        }
    }

    @Test
    void patternsMatchCaseIgnored() {
        TriggerFileRule rule = json("deal-*.JSON", Map.of());
        assertTrue(rule.matches("deal-1.json"));
        assertTrue(rule.matches("DEAL-.json"));
        assertFalse(rule.matches("deal.json"));
        assertFalse(rule.matches("x-deal-1.json"));
        assertFalse(rule.matches(null));
    }

    @Test
    void jsonPathsArePointersAndFieldKeysAreOurs() {
        assertEquals(List.of(), json("*.json", Map.of("contract_number", "/deal/id")).problems());
        assertFalse(json("*.json", Map.of("contract_number", "deal.id")).problems().isEmpty());
        assertFalse(json("*.json", Map.of("Contract Number", "/deal/id")).problems().isEmpty());
        assertFalse(json("*.json", Map.of("contract_number", "")).problems().isEmpty());
    }

    @Test
    void xmlPathsOpenNoFileAndUseNoVariable() {
        TriggerFileRule doc = new TriggerFileRule(Format.XML, "*.xml", Map.of("a", "document('x.xml')/a"), null, null,
                null, null, null, Map.of(), null, Map.of(), null, null);
        assertFalse(doc.problems().isEmpty());
        TriggerFileRule variable = new TriggerFileRule(Format.XML, "*.xml", Map.of("a", "/a[$x]"), null, null, null,
                null, null, Map.of(), null, Map.of(), null, null);
        assertFalse(variable.problems().isEmpty());
    }

    @Test
    void wordsMapToOurOwnValuesOnly() {
        TriggerFileRule ok = new TriggerFileRule(Format.XML, "*.xml", Map.of(), null, null, null, null, "/p",
                Map.of("RUSH", "URGENT"), "/l", Map.of("Restricted", "CONFIDENTIAL"), null, null);
        assertEquals(List.of(), ok.problems());
        TriggerFileRule bulk = new TriggerFileRule(Format.XML, "*.xml", Map.of(), null, null, null, null, "/p",
                Map.of("BIG", "BULK"), null, Map.of(), null, null);
        assertFalse(bulk.problems().isEmpty(), "BULK belongs to a Bulk source, never a file");
        TriggerFileRule level = new TriggerFileRule(Format.XML, "*.xml", Map.of(), null, null, null, null, null,
                Map.of(), "/l", Map.of("Restricted", "SECRET"), null, null);
        assertFalse(level.problems().isEmpty());
    }

    @Test
    void perFilePathsNeedAFileListAndTheEntityCheckNeedsBothHalves() {
        TriggerFileRule noList = new TriggerFileRule(Format.JSON, "*.json", Map.of(), null, "/name", null, null, null,
                Map.of(), null, Map.of(), null, null);
        assertFalse(noList.problems().isEmpty());
        TriggerFileRule half = new TriggerFileRule(Format.JSON, "*.json", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), "/entity", null);
        assertFalse(half.problems().isEmpty());
    }

    @Test
    void aMarkerOrLexaVaultJsonReadsNoPaths() {
        TriggerFileRule marker = new TriggerFileRule(Format.MARKER, "*.lck", Map.of("a", "/a"), null, null, null, null,
                null, Map.of(), null, Map.of(), null, null);
        assertFalse(marker.problems().isEmpty());
        assertEquals(List.of(), new TriggerFileRule(Format.MARKER, "*.lck", null, null, null, null, null, null, null,
                null, null, null, null).problems());
    }
}
