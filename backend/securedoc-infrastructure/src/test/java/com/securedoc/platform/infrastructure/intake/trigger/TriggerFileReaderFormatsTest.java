package com.securedoc.platform.infrastructure.intake.trigger;

import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReaderPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReading;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Format;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Layout;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Rows;
import com.securedoc.platform.domain.pipeline.PipelinePriority;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0304: DELIMITED, KEY_VALUE, FIXED_WIDTH and XLSX trigger files, read through a folder's rule. Made-up values. */
class TriggerFileReaderFormatsTest {

    private final TriggerFileReader reader = new TriggerFileReader();

    private static TriggerFileRule rule(Format format, Map<String, String> fields, String filesPath, String documentIdPath,
                                        String priorityPath, Layout layout) {
        return new TriggerFileRule(format, "*.dat", fields, filesPath, null, documentIdPath, null, priorityPath,
                Map.of("RUSH", "URGENT"), null, Map.of(), null, null, layout, null);
    }

    private TriggerFileReading read(TriggerFileRule rule, String content) {
        return read(rule, content.getBytes(StandardCharsets.UTF_8));
    }

    private TriggerFileReading read(TriggerFileRule rule, byte[] content) {
        assertEquals(List.of(), rule.problems());
        return reader.read(rule, content);
    }

    private static Map<String, String> fields(String... pairs) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put(pairs[i], pairs[i + 1]);
        return out;
    }

    private static List<String> names(TriggerFileReading r) {
        return r.files().stream().map(TriggerFileReading.ListedFile::name).toList();
    }

    // ---- DELIMITED ----

    private static final Layout CSV_HEADER = new Layout(",", true, Rows.PER_DOCUMENT, ";");

    @Test
    void aCsvWithAHeaderGivesOneDocumentPerRowAndTheCasesFields() {
        String csv = "Contract No,Member,File,Doc Id,Handling\r\n"
                + "4471200981,\"Lee, Dana\",a.pdf,D-1,RUSH\r\n"
                + "4471200981,,b.pdf,D-2,RUSH\r\n";
        TriggerFileReading r = read(rule(Format.DELIMITED, fields("contract_number", "Contract No", "member_name", "member"),
                "File", "Doc Id", "Handling", CSV_HEADER), csv);
        assertFalse(r.isRefused(), r.toString());
        assertEquals("4471200981", r.identifiers().get("contract_number"));
        assertEquals("Lee, Dana", r.identifiers().get("member_name"), "quotes hold the comma; an empty cell agrees");
        assertEquals(List.of("a.pdf", "b.pdf"), names(r));
        assertEquals("D-2", r.files().get(1).documentId());
        assertEquals(PipelinePriority.URGENT, r.priority());
    }

    @Test
    void rowsThatDisagreeOnAFieldRefuseTheFileAtThatField() {
        String csv = "Contract No,File\n4471200981,a.pdf\n4471200982,b.pdf\n";
        TriggerFileReading r = read(rule(Format.DELIMITED, fields("contract_number", "Contract No"), "File", null, null,
                CSV_HEADER), csv);
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, r.refusal());
        assertEquals("contract_number", r.refusedAt());
    }

    @Test
    void withoutAHeaderColumnsAreNumberedAndAnyDelimiterWorks() {
        String tsv = "4471200981\ta.pdf\n4471200981\tb.pdf\n";
        TriggerFileReading tabs = read(rule(Format.DELIMITED, fields("contract_number", "column 1"), "column 2", null, null,
                new Layout("\t", false, Rows.PER_DOCUMENT, ";")), tsv);
        assertEquals("4471200981", tabs.identifiers().get("contract_number"));
        assertEquals(List.of("a.pdf", "b.pdf"), names(tabs));
        TriggerFileReading pipes = read(rule(Format.DELIMITED, fields("contract_number", "column 1"), null, null, null,
                new Layout("|", false, Rows.PER_DOCUMENT, ";")), "4471200981|x\n");
        assertEquals("4471200981", pipes.identifiers().get("contract_number"));
        assertNull(pipes.files(), "no file list: every PDF in the drop");
    }

    @Test
    void oneRowForTheCaseSplitsItsFileList() {
        String csv = "Contract No;Files\n4471200981;\"a.pdf, b.pdf\"\n";
        Layout layout = new Layout(";", true, Rows.ONE_ROW, ",");
        TriggerFileReading r = read(rule(Format.DELIMITED, fields("contract_number", "Contract No"), "Files", null, null,
                layout), csv);
        assertEquals(List.of("a.pdf", "b.pdf"), names(r));
        TriggerFileReading two = read(rule(Format.DELIMITED, Map.of(), "Files", null, null, layout),
                "Contract No;Files\n1;a.pdf\n2;b.pdf\n");
        assertEquals("rows", two.refusedAt(), "one row for the case: a second row is refused");
    }

    @Test
    void aRowWithoutItsFileNameIsRefused() {
        TriggerFileReading r = read(rule(Format.DELIMITED, Map.of(), "File", null, null, CSV_HEADER),
                "Contract No,File\n1,a.pdf\n1,\n");
        assertEquals("files", r.refusedAt());
    }

    @Test
    void brokenQuotingIsRefusedNamingTheLineNeverTheValue() {
        TriggerFileReading r = read(rule(Format.DELIMITED, Map.of(), null, null, null, CSV_HEADER),
                "A,B\n\"123-45-6789\"x,b\n");
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, r.refusal());
        assertEquals("line 2", r.refusedAt());
        assertFalse(r.toString().contains("123-45-6789"));
    }

    @Test
    void textMustBeUtf8OrUtf16WithItsMark() {
        TriggerFileRule rule = rule(Format.DELIMITED, fields("contract_number", "column 1"), null, null, null,
                new Layout(",", false, Rows.PER_DOCUMENT, ";"));
        byte[] utf16 = "\uFEFF4471200981,x\n".getBytes(StandardCharsets.UTF_16LE);
        assertEquals("4471200981", read(rule, utf16).identifiers().get("contract_number"));
        byte[] bom8 = "\uFEFF4471200981,x\n".getBytes(StandardCharsets.UTF_8);
        assertEquals("4471200981", read(rule, bom8).identifiers().get("contract_number"));
        byte[] latin1 = "M\u00fcller,x\n".getBytes(StandardCharsets.ISO_8859_1);
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, read(rule, latin1).refusal());
    }

    @Test
    void tooManyRowsOrColumnsAreRefused() {
        TriggerFileRule rule = rule(Format.DELIMITED, Map.of(), null, null, null, new Layout(",", false, Rows.PER_DOCUMENT, ";"));
        assertEquals("rows", read(rule, "1,a\n".repeat(TriggerTables.MAX_ROWS + 1)).refusedAt());
        assertEquals("columns", read(rule, "x,".repeat(TriggerTables.MAX_COLUMNS + 1) + "\n").refusedAt());
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER,
                reader.read(rule, new byte[TriggerFileReaderPort.MAX_BYTES + 1]).refusal());
    }

    // ---- KEY_VALUE ----

    @Test
    void keyValueLinesWithCommentsRepeatsAndBothSeparators() {
        String text = """
                # made up
                ContractNo = 4471200981
                Handling: RUSH
                Note = a=b: c
                file = a.pdf
                FILE = b.pdf; c.pdf
                """;
        TriggerFileRule rule = new TriggerFileRule(Format.KEY_VALUE, "*.txt", fields("contract_number", "contractno",
                "note", "Note"), "file", null, null, null, "Handling", Map.of("RUSH", "URGENT"), null, Map.of(), null, null);
        TriggerFileReading r = read(rule, text);
        assertEquals("4471200981", r.identifiers().get("contract_number"), "keys: case ignored");
        assertEquals("a=b: c", r.identifiers().get("note"), "a value runs to its line's end, nothing unescaped");
        assertEquals(PipelinePriority.URGENT, r.priority());
        assertEquals(List.of("a.pdf", "b.pdf", "c.pdf"), names(r));
    }

    @Test
    void aLineThatIsNotAKeyIsRefusedByItsNumber() {
        TriggerFileRule rule = new TriggerFileRule(Format.KEY_VALUE, "*.txt", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null);
        assertEquals("line 2", read(rule, "a=1\njust words\n").refusedAt());
    }

    @Test
    void aKeyGivenTwiceForAPriorityIsRefused() {
        TriggerFileRule rule = new TriggerFileRule(Format.KEY_VALUE, "*.txt", Map.of(), null, null, null, null, "p",
                Map.of(), null, Map.of(), null, null);
        assertEquals("priority", read(rule, "p=URGENT\np=LOW\n").refusedAt());
    }

    // ---- FIXED_WIDTH ----

    @Test
    void fixedWidthColumnsByPosition() {
        String text = "CONTRACT   FILE          \n4471200981 a.pdf         \n4471200981 b.pdf\n";
        TriggerFileRule rule = new TriggerFileRule(Format.FIXED_WIDTH, "*.txt", fields("contract_number", "characters 1-10"),
                "characters 12-25", null, null, null, null, Map.of(), null, Map.of(), null, null,
                new Layout(null, true, Rows.PER_DOCUMENT, ";"), null);
        TriggerFileReading r = read(rule, text);
        assertEquals("4471200981", r.identifiers().get("contract_number"));
        assertEquals(List.of("a.pdf", "b.pdf"), names(r), "a short last line is read up to its end");
    }

    // ---- XLSX ----

    @Test
    void theFirstSheetOfAnXlsxByHeaderWithItsDateAndNoFormulaWorkedOut() {
        TriggerFileRule rule = new TriggerFileRule(Format.XLSX, "*.xlsx", fields("contract_number", "Contract No",
                "sale_date", "Signed", "total", "column D"), "File", null, null, null, null, Map.of(), null, Map.of(),
                null, null, new Layout(null, true, Rows.PER_DOCUMENT, ";"), null);
        TriggerFileReading r = read(rule, TestXlsx.workbook());
        assertFalse(r.isRefused(), r.toString());
        assertEquals("4471200981", r.identifiers().get("contract_number"), "a number cell, as written");
        assertEquals("2025-12-08", r.identifiers().get("sale_date"), "a date by the cell's style");
        assertEquals("7", r.identifiers().get("total"), "the stored result; the formula is never worked out");
        assertEquals(List.of("a.pdf", "b.pdf"), names(r), "shared strings, rich text and inline strings");
    }

    @Test
    void anXlsxWithMacrosOrTooManyOrTooLargePartsIsRefused() {
        TriggerFileRule rule = new TriggerFileRule(Format.XLSX, "*.xlsx", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null, new Layout(null, true, Rows.PER_DOCUMENT, ";"), null);
        var macros = TestXlsx.parts();
        macros.put("xl/vbaProject.bin", new byte[] {1, 2, 3});
        assertEquals("macros", read(rule, TestXlsx.zip(macros)).refusedAt());

        var many = TestXlsx.parts();
        for (int i = 0; i < XlsxSheet.MAX_PARTS; i++) many.put("docProps/extra" + i + ".xml", TestXlsx.bytes("<x/>"));
        assertEquals("parts", read(rule, TestXlsx.zip(many)).refusedAt());

        var bomb = TestXlsx.parts();
        // Small once packed, over the limit once unpacked.
        bomb.put("xl/media/padding.xml", new byte[TriggerFileReaderPort.MAX_BYTES + 1]);
        byte[] packed = TestXlsx.zip(bomb);
        assertTrue(packed.length < TriggerFileReaderPort.MAX_BYTES);
        assertEquals("part size", read(rule, packed).refusedAt());
    }

    @Test
    void anXlsxPartWithADoctypeIsRefused() {
        TriggerFileRule rule = new TriggerFileRule(Format.XLSX, "*.xlsx", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null, new Layout(null, true, Rows.PER_DOCUMENT, ";"), null);
        var parts = TestXlsx.parts();
        parts.put("xl/sharedStrings.xml", TestXlsx.bytes("<!DOCTYPE sst [<!ENTITY x SYSTEM \"file:///c:/windows/win.ini\">]><sst><si><t>&x;</t></si></sst>"));
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, read(rule, TestXlsx.zip(parts)).refusal());
    }

    @Test
    void notAZipIsRefused() {
        TriggerFileRule rule = new TriggerFileRule(Format.XLSX, "*.xlsx", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null);
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, read(rule, "a,b\n").refusal());
    }
}
