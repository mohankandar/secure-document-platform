package com.securedoc.platform.infrastructure.intake.trigger;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Task 0304: a made-up .xlsx built in memory for tests (no library): the parts a spreadsheet program writes. */
final class TestXlsx {

    private TestXlsx() { }

    static final String CONTENT_TYPES = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
            <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
            </Types>""";

    static final String WORKBOOK = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
             xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
            <sheets><sheet name="Deal" sheetId="1" r:id="rId1"/><sheet name="Other" sheetId="2" r:id="rId2"/></sheets>
            </workbook>""";

    static final String RELS = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
            <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
            <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>
            <Relationship Id="rId4" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
            </Relationships>""";

    static final String SHARED = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="6" uniqueCount="6">
            <si><t>Contract No</t></si><si><t>File</t></si><si><t>Signed</t></si>
            <si><r><t>a</t></r><r><t>.pdf</t></r></si><si><t>b.pdf</t></si><si><t>Total</t></si>
            </sst>""";

    /** Style 0: general; style 1: a built-in date (14). */
    static final String STYLES = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
            <cellXfs count="2"><xf numFmtId="0"/><xf numFmtId="14"/></cellXfs>
            </styleSheet>""";

    /**
     * Header row; two document rows with the same contract (a number cell), a date cell (serial 45999 = 2025-12-08) and
     * a formula whose stored result is taken and never worked out.
     */
    static final String SHEET = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>
            <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1" t="s"><v>2</v></c><c r="D1" t="s"><v>5</v></c></row>
            <row r="2"><c r="A2"><v>4471200981</v></c><c r="B2" t="s"><v>3</v></c><c r="C2" s="1"><v>45999</v></c><c r="D2"><f>WEBSERVICE("http://example.invalid")</f><v>7</v></c></row>
            <row r="3"><c r="A3"><v>4471200981</v></c><c r="B3" t="inlineStr"><is><t>b.pdf</t></is></c><c r="C3" s="1"><v>45999</v></c></row>
            </sheetData></worksheet>""";

    static final String OTHER_SHEET = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>
            <row r="1"><c r="A1" t="inlineStr"><is><t>never read</t></is></c></row></sheetData></worksheet>""";

    static Map<String, byte[]> parts() {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", bytes(CONTENT_TYPES));
        parts.put("xl/workbook.xml", bytes(WORKBOOK));
        parts.put("xl/_rels/workbook.xml.rels", bytes(RELS));
        parts.put("xl/sharedStrings.xml", bytes(SHARED));
        parts.put("xl/styles.xml", bytes(STYLES));
        parts.put("xl/worksheets/sheet1.xml", bytes(SHEET));
        parts.put("xl/worksheets/sheet2.xml", bytes(OTHER_SHEET));
        return parts;
    }

    static byte[] workbook() { return zip(parts()); }

    static byte[] zip(Map<String, byte[]> parts) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(out)) {
            for (var part : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(part.getKey()));
                zip.write(part.getValue());
                zip.closeEntry();
            }
            zip.finish();
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] bytes(String s) { return s.strip().getBytes(StandardCharsets.UTF_8); }
}
