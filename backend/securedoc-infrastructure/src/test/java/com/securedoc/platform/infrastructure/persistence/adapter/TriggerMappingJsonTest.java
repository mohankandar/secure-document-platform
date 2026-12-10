package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Format;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0304: the layout and the readiness live in the mapping's JSON; a 0293 row reads with the defaults. */
class TriggerMappingJsonTest {

    @Test
    void everyFormatsLayoutAndReadinessReadBackExactly() {
        TriggerFileRule csv = new TriggerFileRule(Format.DELIMITED, "*.csv", Map.of("contract_number", "Contract No"),
                "File", null, "Doc Id", null, null, Map.of(), null, Map.of(), null, null,
                new TriggerFileRule.Layout("\t", true, TriggerFileRule.Rows.ONE_ROW, "|"),
                new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.MANIFEST_AND_MARKER, "*.ok", 60));
        String json = JpaTriggerMappingRepositoryAdapter.write(csv);
        assertEquals(csv, JpaTriggerMappingRepositoryAdapter.read(Format.DELIMITED, "*.csv", json));
    }

    @Test
    void aRowSavedBefore0304HasNoLayoutAndIsReadyByItsTriggerFile() {
        String older = "{\"fields\":{\"contract_number\":\"/P/N\"},\"filesPath\":null,\"priorityWords\":{},\"levelWords\":{}}";
        TriggerFileRule rule = JpaTriggerMappingRepositoryAdapter.read(Format.XML, "*.xml", older);
        assertEquals(TriggerFileRule.Layout.NONE, rule.layout());
        assertEquals(TriggerFileRule.Readiness.TRIGGER, rule.readiness());
        assertEquals(java.util.List.of(), rule.problems());
    }
}
