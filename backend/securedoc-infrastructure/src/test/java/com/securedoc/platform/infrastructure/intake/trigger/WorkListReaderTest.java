package com.securedoc.platform.infrastructure.intake.trigger;

import com.securedoc.platform.application.intake.migration.WorkListReaderPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReading;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Format;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Layout;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Rows;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0308: a migration work list read through 0304's reader, one row per contract. Made-up values. */
class WorkListReaderTest {

    private final TriggerFileReader reader = new TriggerFileReader();
    private static final Layout CSV = new Layout(",", true, Rows.PER_DOCUMENT, ";");

    private WorkListReaderPort.Reading read(WorkListReaderPort.Format format, String content) {
        return reader.read(format, content.getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> contracts(WorkListReaderPort.Reading r) {
        return r.rows().stream().map(WorkListReaderPort.Row::contractNumber).toList();
    }

    @Test
    void aCsvWithAHeaderGivesOneRowPerContractInFileOrder() {
        WorkListReaderPort.Reading r = read(new WorkListReaderPort.Format(Format.DELIMITED, CSV, null, "Contract",
                "Entity"), "Entity,Contract,Note\r\nnorth,C-1,\"a, b\"\r\n\r\nNORTH, C-2 ,\r\n,,\r\nnorth,,x\r\n");
        assertFalse(r.isRefused());
        assertEquals(List.of(1, 2, 3), r.rows().stream().map(WorkListReaderPort.Row::number).toList());
        assertEquals(java.util.Arrays.asList("C-1", "C-2", null), contracts(r));
        assertEquals("NORTH", r.rows().get(1).entityId());
        assertEquals("Row[1]", r.rows().get(0).toString(), "a row never prints its values");
    }

    @Test
    void aListOfTwoThousandContractsIsRead() {
        StringBuilder csv = new StringBuilder("contract,entity\n");
        for (int i = 1; i <= 2000; i++) csv.append("C-").append(i).append(",north\n");
        WorkListReaderPort.Reading r = read(new WorkListReaderPort.Format(Format.DELIMITED, CSV, null, "contract",
                "entity"), csv.toString());
        assertFalse(r.isRefused(), r.toString());
        assertEquals(2000, r.rows().size());
        assertEquals("C-2000", r.rows().get(1999).contractNumber());
    }

    @Test
    void aTriggerFileKeepsItsOwnLimitOfAThousandRows() {
        StringBuilder csv = new StringBuilder("Contract No,File\n");
        for (int i = 1; i <= 1001; i++) csv.append("4471200981,f").append(i).append(".pdf\n");
        TriggerFileRule rule = new TriggerFileRule(Format.DELIMITED, "*.csv", Map.of("contract_number", "Contract No"),
                "File", null, null, null, null, Map.of(), null, Map.of(), null, null, CSV, null);
        TriggerFileReading r = reader.read(rule, csv.toString().getBytes(StandardCharsets.UTF_8));
        assertTrue(r.isRefused());
    }

    @Test
    void jsonAndXmlTakeEachItemAtTheRowsPath() {
        WorkListReaderPort.Reading json = read(new WorkListReaderPort.Format(Format.JSON, null, "/contracts",
                "/number", "/entity"), "{\"contracts\":[{\"number\":\"C-1\",\"entity\":\"north\"},{\"number\":42,\"entity\":\"north\"},{\"entity\":\"north\"}]}");
        assertFalse(json.isRefused(), json.toString());
        assertEquals(java.util.Arrays.asList("C-1", "42", null), contracts(json));

        WorkListReaderPort.Reading xml = read(new WorkListReaderPort.Format(Format.XML, null, "/list/contract",
                "number", "@entity"), "<list><contract entity='north'><number>C-7</number></contract>"
                + "<contract entity='south'><number> C-8 </number></contract></list>");
        assertFalse(xml.isRefused(), xml.toString());
        assertEquals(List.of("C-7", "C-8"), contracts(xml));
        assertEquals("south", xml.rows().get(1).entityId());

        WorkListReaderPort.Reading twice = read(new WorkListReaderPort.Format(Format.XML, null, "/list/contract",
                "number", "@entity"), "<list><contract entity='n'><number>1</number><number>2</number></contract></list>");
        assertEquals("contractNumber", twice.refusedAt(), "two contract numbers in one item are refused, never guessed");
    }

    @Test
    void fixedWidthAndXlsxAreReadByColumn() {
        WorkListReaderPort.Reading fixed = read(new WorkListReaderPort.Format(Format.FIXED_WIDTH,
                new Layout(null, false, Rows.PER_DOCUMENT, ";"), null, "characters 1-6", "characters 7-11"),
                "C-0001north\nC-0002north\n");
        assertEquals(List.of("C-0001", "C-0002"), contracts(fixed));
        assertEquals("north", fixed.rows().get(0).entityId());

        WorkListReaderPort.Reading xlsx = reader.read(new WorkListReaderPort.Format(Format.XLSX,
                new Layout(null, true, Rows.PER_DOCUMENT, ";"), null, "Contract No", "File"), TestXlsx.workbook());
        assertFalse(xlsx.isRefused(), xlsx.toString());
        assertEquals(List.of("4471200981", "4471200981"), contracts(xlsx));
    }

    @Test
    void whatCantBeReadIsRefusedWithWhere() {
        WorkListReaderPort.Format csv = new WorkListReaderPort.Format(Format.DELIMITED, CSV, null, "contract", "entity");
        assertEquals("file", reader.read(csv, new byte[0]).refusedAt());
        assertEquals("file", reader.read(csv, new byte[WorkListReaderPort.MAX_LIST_BYTES + 1]).refusedAt());
        assertEquals("format", read(new WorkListReaderPort.Format(Format.KEY_VALUE, null, null, "a", "b"), "a=1").refusedAt());
        assertEquals("format", read(new WorkListReaderPort.Format(Format.JSON, null, null, "/a", "/b"), "[]").refusedAt(),
                "JSON needs the rows path");
        assertEquals("file", read(new WorkListReaderPort.Format(Format.JSON, null, "/a", "/b", "/c"), "{not json").refusedAt());
        assertEquals("file", read(csv, "contract,entity\n\"open,north\n").refusedAt());
        StringBuilder big = new StringBuilder("contract,entity\n");
        for (int i = 0; i <= WorkListReaderPort.MAX_ROWS; i++) big.append(i).append(",n\n");
        assertTrue(read(csv, big.toString()).isRefused(), "over 50,000 rows");
        assertEquals(List.of("contractNumber: where the contract number is", "entityId: where the entity ID is"),
                new WorkListReaderPort.Format(Format.DELIMITED, CSV, null, " ", null).problems());
        assertNull(read(csv, "contract,entity\nC-1,n\n").refusedAt());
    }
}
