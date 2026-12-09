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

    private static TriggerFileRule ready(Format format, String pattern, TriggerFileRule.ReadinessMode mode,
                                        String readinessPattern, int settle) {
        return new TriggerFileRule(format, pattern, format == Format.MARKER ? Map.of() : Map.of("contract_number", "/a"),
                null, null, null, null, null, Map.of(), null, Map.of(), null, null, null,
                new TriggerFileRule.Readiness(mode, readinessPattern, settle));
    }

    @Test
    void task0304ADropsNamesSayWhetherItWouldBeTakenNowOrWhyItWaits() {
        var trigger = ready(Format.JSON, "*.json", TriggerFileRule.ReadinessMode.TRIGGER, null, 0);
        assertEquals("trigger", trigger.checkDrop(List.of("a.pdf")).waiting());
        assertTrue(trigger.checkDrop(List.of("a.pdf", "Deal.JSON")).takenNow());
        assertEquals("two-triggers", trigger.checkDrop(List.of("a.pdf", "one.json", "two.json")).waiting());

        var marker = ready(Format.XML, "batch*", TriggerFileRule.ReadinessMode.MANIFEST_AND_MARKER, "batch.ok", 0);
        assertEquals("marker", marker.checkDrop(List.of("a.pdf", "batch.xml")).waiting());
        assertTrue(marker.checkDrop(List.of("a.pdf", "batch.xml", "batch.ok")).takenNow(),
                "the marker matches the trigger pattern too, and is never the trigger");
        assertEquals("trigger", marker.checkDrop(List.of("a.pdf", "batch.ok")).waiting());

        var lock = ready(Format.MARKER, "batch.xml", TriggerFileRule.ReadinessMode.LOCK_WHILE_WRITING, "*.lck", 60);
        assertEquals("lock", lock.checkDrop(List.of("a.pdf", "copy.LCK")).waiting());
        var free = lock.checkDrop(List.of("a.pdf"));
        assertTrue(free.takenNow(), "a marker rule under a lock needs no trigger file");
        assertEquals(60, free.settleSeconds());

        var lockWithManifest = ready(Format.JSON, "batch.json", TriggerFileRule.ReadinessMode.LOCK_WHILE_WRITING, "*.lck", 60);
        assertEquals("trigger", lockWithManifest.checkDrop(List.of("a.pdf")).waiting());
        assertEquals("trigger", lockWithManifest.checkDrop(null).waiting());
        assertEquals("trigger", lockWithManifest.checkDrop(java.util.Arrays.asList(" ", null)).waiting());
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

    // ---- task 0304 ----

    private static TriggerFileRule rows(Format format, Map<String, String> fields, String filesPath,
                                        TriggerFileRule.Layout layout, TriggerFileRule.Readiness readiness) {
        return new TriggerFileRule(format, "*.dat", fields, filesPath, null, null, null, null, Map.of(), null, Map.of(),
                null, null, layout, readiness);
    }

    private static final TriggerFileRule.Layout CSV =
            new TriggerFileRule.Layout(",", true, TriggerFileRule.Rows.PER_DOCUMENT, ";");

    @Test
    void aDelimitedRuleNeedsOneHarmlessDelimiter() {
        assertEquals(List.of(), rows(Format.DELIMITED, Map.of("a", "Contract No"), "File", CSV, null).problems());
        assertEquals(List.of(), rows(Format.DELIMITED, Map.of(), null,
                new TriggerFileRule.Layout("tab", false, TriggerFileRule.Rows.PER_DOCUMENT, ";"), null).problems(),
                "tab is a tab");
        for (String bad : new String[] {null, ",,", "a", "7", "\""}) {
            assertFalse(rows(Format.DELIMITED, Map.of(), null,
                    new TriggerFileRule.Layout(bad, true, TriggerFileRule.Rows.PER_DOCUMENT, ";"), null).problems().isEmpty(),
                    String.valueOf(bad));
        }
        assertFalse(rows(Format.JSON, Map.of(), null, CSV, null).problems().isEmpty(), "JSON has no delimiter or header");
    }

    @Test
    void withoutAHeaderAColumnIsNumbered() {
        TriggerFileRule.Layout noHeader = new TriggerFileRule.Layout(",", false, TriggerFileRule.Rows.PER_DOCUMENT, ";");
        assertEquals(List.of(), rows(Format.DELIMITED, Map.of("a", "column 2"), null, noHeader, null).problems());
        assertFalse(rows(Format.DELIMITED, Map.of("a", "Contract No"), null, noHeader, null).problems().isEmpty());
        assertFalse(rows(Format.DELIMITED, Map.of("a", "column B"), null, noHeader, null).problems().isEmpty());
        TriggerFileRule.Layout sheet = new TriggerFileRule.Layout(null, false, TriggerFileRule.Rows.PER_DOCUMENT, ";");
        assertEquals(List.of(), rows(Format.XLSX, Map.of("a", "column B"), null, sheet, null).problems());
        assertEquals(1, TriggerFileRule.columnIndex("column B"));
        assertEquals(27, TriggerFileRule.columnIndex("column AB"));
        assertEquals(2, TriggerFileRule.columnIndex("Column 3"));
    }

    @Test
    void fixedWidthPathsAreCharacterSpans() {
        TriggerFileRule.Layout none = TriggerFileRule.Layout.NONE;
        assertEquals(List.of(), rows(Format.FIXED_WIDTH, Map.of("a", "characters 1-10"), "characters 12-30", none, null)
                .problems());
        assertFalse(rows(Format.FIXED_WIDTH, Map.of("a", "characters 10-1"), null, none, null).problems().isEmpty());
        assertFalse(rows(Format.FIXED_WIDTH, Map.of("a", "CONTRACT"), null, none, null).problems().isEmpty());
        assertArrayEquals(new int[] {1, 10}, TriggerFileRule.characters("characters 1-10"));
    }

    @Test
    void readinessPatternsAndSettleTime() {
        var marker = new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.MANIFEST_AND_MARKER, "*.done", 0);
        assertEquals(List.of(), rows(Format.XML, Map.of(), null, null, marker).problems());
        var lock = new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.LOCK_WHILE_WRITING, "*.lck", 60);
        assertEquals(List.of(), rows(Format.MARKER, Map.of(), null, null, lock).problems());
        assertFalse(rows(Format.MARKER, Map.of(), null, null,
                new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.LOCK_WHILE_WRITING, "*.lck", 0)).problems()
                .isEmpty(), "a lock needs a settle time");
        assertFalse(rows(Format.XML, Map.of(), null, null,
                new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.MANIFEST_AND_MARKER, null, 0)).problems()
                .isEmpty(), "a marker needs its pattern");
        assertFalse(rows(Format.XML, Map.of(), null, null,
                new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.MANIFEST_AND_MARKER, "*.pdf", 0)).problems()
                .isEmpty(), "never *.pdf");
        assertFalse(rows(Format.XML, Map.of(), null, null,
                new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.MANIFEST_AND_MARKER, "*.dat", 0)).problems()
                .isEmpty(), "not the trigger's own pattern");
        assertFalse(rows(Format.XML, Map.of(), null, null,
                new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.TRIGGER, null, 5)).problems().isEmpty(),
                "10 s to 1 h");
        assertEquals(List.of(), rows(Format.XML, Map.of(), null, null,
                new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.TRIGGER, null, 60)).problems(),
                "a settle time for a trigger file too (0299 F3)");
        assertTrue(rows(Format.XML, Map.of(), null, null, marker).readinessMatches("batch.xml.DONE"));
        assertFalse(rows(Format.XML, Map.of(), null, null, null).readinessMatches("batch.done"));
    }

    @Test
    void anOlderRuleHasNoLayoutAndIsReadyByItsTriggerFile() {
        TriggerFileRule old = json("*.json", Map.of());
        assertEquals(TriggerFileRule.Layout.NONE, old.layout());
        assertEquals(TriggerFileRule.Readiness.TRIGGER, old.readiness());
    }
}
