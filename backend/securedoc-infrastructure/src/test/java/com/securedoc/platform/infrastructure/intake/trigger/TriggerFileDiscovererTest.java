package com.securedoc.platform.infrastructure.intake.trigger;

import com.securedoc.platform.application.intake.watched.trigger.TriggerFileDiscoveryPort.Discovery;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileDiscoveryPort.FoundField;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReading;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Format;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Rows;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0304: "Start from an example" finds the format by content and every field with the path the rule needs; a value
 * that looks sensitive comes back as its shape only. Each suggested rule then reads the same example. Made-up values.
 */
class TriggerFileDiscovererTest {

    private final TriggerFileDiscoverer discoverer = new TriggerFileDiscoverer();
    private final TriggerFileReader reader = new TriggerFileReader();

    private Discovery discover(String text) { return discoverer.discover(text.getBytes(StandardCharsets.UTF_8)); }

    private static FoundField named(Discovery d, String name) {
        return d.fields().stream().filter(f -> f.name().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no field " + name + " in " + d.fields()));
    }

    /** The suggested rule with one case field picked reads the example back. */
    private TriggerFileReading readBack(Discovery d, byte[] example, String pickedPath) {
        TriggerFileRule suggested = TriggerFileDiscoverer.suggestedRule(d, "*.x");
        TriggerFileRule picked = new TriggerFileRule(suggested.format(), "*.x", Map.of("contract_number", pickedPath),
                suggested.filesPath(), suggested.fileNamePath(), null, null, null, Map.of(), null, Map.of(), null, null,
                suggested.layout(), null);
        assertEquals(List.of(), picked.problems());
        return reader.read(picked, example);
    }

    private static List<String> files(TriggerFileReading r) {
        return r.files().stream().map(TriggerFileReading.ListedFile::name).toList();
    }

    @Test
    void xmlElementsAttributesAndARepeatedGroupOfPdfs() {
        String xml = """
                <Package version="2">
                  <Contract><Number>4471200981</Number><Owner>Dana Lee</Owner><SSN>123-45-6789</SSN><Plan>Gold</Plan></Contract>
                  <Documents>
                    <Document id="D-1"><File>a.pdf</File></Document>
                    <Document id="D-2"><File>b.pdf</File></Document>
                  </Documents>
                </Package>""";
        Discovery d = discover(xml);
        assertEquals(Format.XML, d.format());
        assertEquals("/Package/Contract/Number", named(d, "Number").path());
        assertEquals("/Package/@version", named(d, "version").path());
        FoundField group = named(d, "Document");
        assertTrue(group.repeated());
        assertEquals("/Package/Documents/Document", group.path());
        assertEquals("File", named(d, "File").path());
        assertEquals("/Package/Documents/Document", named(d, "File").group());
        assertEquals("@id", named(d, "id").path());
        assertEquals("/Package/Documents/Document", d.filesPath());
        assertEquals("File", d.fileNamePath());
        assertEquals("Gold", named(d, "Plan").sample());
        assertNull(named(d, "SSN").sample(), "a sensitive name: shape only");
        assertEquals("9 digits", named(d, "SSN").shape());
        assertNull(named(d, "Number").sample(), "ten digits under a harmless name: shape only");
        TriggerFileReading r = readBack(d, xml.getBytes(StandardCharsets.UTF_8), named(d, "Number").path());
        assertEquals("4471200981", r.identifiers().get("contract_number"));
        assertEquals(List.of("a.pdf", "b.pdf"), files(r));
    }

    @Test
    void nestedJsonWithAListOfFileEntries() {
        String json = """
                {"deal": {"contractNo": "4471200981", "plan": "Gold", "dob": "1980-01-02"},
                 "files": [{"name": "a.pdf", "docId": "D-1"}, {"name": "b.pdf"}]}""";
        Discovery d = discover(json);
        assertEquals(Format.JSON, d.format());
        assertEquals("/deal/contractNo", named(d, "contractNo").path());
        assertEquals("/files", d.filesPath());
        assertEquals("/name", d.fileNamePath());
        assertEquals("/files", named(d, "name").group());
        assertNull(named(d, "dob").sample());
        assertEquals("a date", named(d, "dob").shape());
        TriggerFileReading r = readBack(d, json.getBytes(StandardCharsets.UTF_8), "/deal/contractNo");
        assertEquals("4471200981", r.identifiers().get("contract_number"));
        assertEquals(List.of("a.pdf", "b.pdf"), files(r));
    }

    @Test
    void aJsonListOfFileNames() {
        Discovery d = discover("{\"contract\": \"A-1\", \"files\": [\"a.pdf\", \"b.pdf\"]}");
        assertEquals("/files", d.filesPath());
        assertNull(d.fileNamePath());
        assertEquals("A-1", named(d, "contract").sample());
    }

    @Test
    void aCsvWithAHeaderAndQuotes() {
        String csv = "Contract No,Member Name,File\n4471200981,\"Lee, Dana\",a.pdf\n4471200981,\"Lee, Dana\",b.pdf\n";
        Discovery d = discover(csv);
        assertEquals(Format.DELIMITED, d.format());
        assertEquals(",", d.layout().delimiter());
        assertTrue(d.layout().header());
        assertEquals(Rows.PER_DOCUMENT, d.layout().rows());
        assertEquals(2, d.rows());
        assertEquals("Contract No", named(d, "Contract No").path());
        assertEquals("File", d.filesPath());
        assertEquals("Lee, Dana", named(d, "Member Name").sample());
        TriggerFileReading r = readBack(d, csv.getBytes(StandardCharsets.UTF_8), "Contract No");
        assertEquals("4471200981", r.identifiers().get("contract_number"));
        assertEquals(List.of("a.pdf", "b.pdf"), files(r));
    }

    @Test
    void eachDelimiterAndNoHeader() {
        for (String delimiter : List.of(";", "\t", "|")) {
            Discovery d = discover("A-1" + delimiter + "a.pdf\nA-1" + delimiter + "b.pdf\n");
            assertEquals(Format.DELIMITED, d.format(), delimiter);
            assertEquals(delimiter, d.layout().delimiter());
            assertFalse(d.layout().header());
            assertEquals("column 1", d.fields().get(0).path());
            assertEquals("column 2", d.filesPath());
        }
    }

    @Test
    void oneRowForTheCaseWithItsFileList() {
        Discovery d = discover("Contract,Files\nA-1,a.pdf;b.pdf\n");
        assertEquals(Rows.ONE_ROW, d.layout().rows());
        assertEquals("Files", d.filesPath());
        TriggerFileReading r = readBack(d, "Contract,Files\nA-1,a.pdf;b.pdf\n".getBytes(StandardCharsets.UTF_8), "Contract");
        assertEquals(List.of("a.pdf", "b.pdf"), files(r));
    }

    @Test
    void keyValueWithRepeatsAndComments() {
        String text = "# from the sender\ncontract_no = A-1\nplan: Gold\nfile = a.pdf\nfile = b.pdf\n";
        Discovery d = discover(text);
        assertEquals(Format.KEY_VALUE, d.format());
        assertEquals("contract_no", named(d, "contract_no").path());
        assertTrue(named(d, "file").repeated());
        assertEquals("file", d.filesPath());
        TriggerFileReading r = readBack(d, text.getBytes(StandardCharsets.UTF_8), "contract_no");
        assertEquals("A-1", r.identifiers().get("contract_number"));
        assertEquals(List.of("a.pdf", "b.pdf"), files(r));
    }

    @Test
    void fixedWidthColumnsFromTheBlankPlaces() {
        String text = "CONTRACT   PLAN  FILE\n4471200981 Gold  a.pdf\n4471200981 Gold  b.pdf\n";
        Discovery d = discover(text);
        assertEquals(Format.FIXED_WIDTH, d.format());
        assertTrue(d.layout().header());
        assertEquals("characters 1-10", named(d, "CONTRACT").path());
        assertEquals("characters 12-15", named(d, "PLAN").path());
        assertEquals("characters 18-22", d.filesPath());
        TriggerFileReading r = readBack(d, text.getBytes(StandardCharsets.UTF_8), "characters 1-10");
        assertEquals("4471200981", r.identifiers().get("contract_number"));
        assertEquals(List.of("a.pdf", "b.pdf"), files(r));
    }

    @Test
    void anXlsxByItsContentNotItsName() {
        Discovery d = discoverer.discover(TestXlsx.workbook());
        assertEquals(Format.XLSX, d.format());
        assertTrue(d.layout().header());
        assertEquals("Contract No", named(d, "Contract No").path());
        assertEquals("File", d.filesPath());
        assertEquals("a date", named(d, "Signed").shape());
        assertNull(named(d, "Signed").sample());
        TriggerFileReading r = readBack(d, TestXlsx.workbook(), "Contract No");
        assertEquals("4471200981", r.identifiers().get("contract_number"));
    }

    @Test
    void freeTextEmptyAndBinaryFilesAreMarkers() {
        assertEquals(Format.MARKER, discover("Batch finished at night, all files copied.").format());
        assertEquals(Format.MARKER, discoverer.discover(new byte[0]).format());
        assertEquals(Format.MARKER, discoverer.discover(new byte[] {0, 1, 2, (byte) 0xFF, 3}).format());
        assertEquals(Format.MARKER, discover("<not xml").format());
        assertEquals(Format.MARKER, discover("<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///c:/windows/win.ini\">]><x>&e;</x>").format(),
                "a DOCTYPE is never read");
        assertTrue(discover("Batch finished.").fields().isEmpty());
    }

    @Test
    void aSensitiveLookingValueUnderAHarmlessNameShowsOnlyItsShape() {
        Discovery d = discover("reference = 123-45-6789\nnote = hello\nwho = dana@example.invalid\n");
        assertNull(named(d, "reference").sample());
        assertEquals("9 digits", named(d, "reference").shape());
        assertEquals("hello", named(d, "note").sample());
        assertNull(named(d, "who").sample());
    }

    @Test
    void aHarmlessValueUnderASensitiveNameShowsOnlyItsShape() {
        Discovery d = discover("MemberSSN = none\nCardHolder = Dana\naccount_type = savings\npanel = blue\n");
        assertNull(named(d, "MemberSSN").sample());
        assertNull(named(d, "CardHolder").sample());
        assertNull(named(d, "account_type").sample());
        assertEquals("blue", named(d, "panel").sample(), "a short word only as a whole word: panel is not pan");
        assertEquals("text, 4 characters", named(d, "MemberSSN").shape());
    }

    @Test
    void aShownSampleIsCutAndTheTextFormsNameNoValue() {
        Discovery d = discover("comment = " + "x".repeat(80) + "\n");
        assertEquals(41, named(d, "comment").sample().length());
        assertFalse(d.toString().contains("xxx"));
        assertFalse(named(d, "comment").toString().contains("xxx"));
    }
}
