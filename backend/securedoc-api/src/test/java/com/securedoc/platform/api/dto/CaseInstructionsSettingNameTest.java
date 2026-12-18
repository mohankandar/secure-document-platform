package com.securedoc.platform.api.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The case instructions setting under its name, and its earlier name (documentContextEnabled) for one release. */
class CaseInstructionsSettingNameTest {

    private static UpdateSensitiveDataPolicyRequest sent(Boolean now, Boolean earlier) {
        return new UpdateSensitiveDataPolicyRequest(Set.of("SSN"), 0.80, "UNCERTAIN_ONLY", true, null, null, null,
                null, null, null, null, null, now, null, earlier);
    }

    @Test
    void eitherNameSetsIt() {
        assertEquals(true, sent(true, null).caseInstructions());
        assertEquals(true, sent(null, true).caseInstructions(), "the earlier name is still read");
        assertEquals(false, sent(false, false).caseInstructions());
        assertNull(sent(null, null).caseInstructions(), "neither keeps the stored value");
    }

    @Test
    void bothNamesDisagreeingIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> sent(true, false).caseInstructions());
        assertThrows(IllegalArgumentException.class, () -> sent(false, true).caseInstructions());
    }

    @Test
    void aRequestWithTheEarlierNameIsRead() throws Exception {
        var mapper = new ObjectMapper();
        var earlier = mapper.readValue("{\"enabledEntityTypes\":[\"SSN\"],\"autoRedactThreshold\":0.8,"
                + "\"reviewMode\":\"UNCERTAIN_ONLY\",\"documentContextEnabled\":true}", UpdateSensitiveDataPolicyRequest.class);
        assertEquals(true, earlier.caseInstructions());
        var now = mapper.readValue("{\"enabledEntityTypes\":[\"SSN\"],\"autoRedactThreshold\":0.8,"
                + "\"reviewMode\":\"UNCERTAIN_ONLY\",\"caseInstructionsEnabled\":true}", UpdateSensitiveDataPolicyRequest.class);
        assertEquals(true, now.caseInstructions());
    }
}
