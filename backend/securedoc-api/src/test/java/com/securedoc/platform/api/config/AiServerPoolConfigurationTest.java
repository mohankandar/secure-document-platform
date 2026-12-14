package com.securedoc.platform.api.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AiServerPoolConfigurationTest {

    @Test
    void parsesStableIdsAndAutomaticIds() {
        var nodes = AiServerPoolConfiguration.parse(
                "gpu-east=http://ai-east:8000,https://ai-west:8000");

        assertEquals(2, nodes.size());
        assertEquals("gpu-east", nodes.get(0).id());
        assertEquals("http://ai-east:8000", nodes.get(0).baseUrl());
        assertEquals("ai-2", nodes.get(1).id());
        assertEquals("https://ai-west:8000", nodes.get(1).baseUrl());
    }

    @Test
    void rejectsDuplicateEndpoints() {
        assertThrows(IllegalArgumentException.class, () -> AiServerPoolConfiguration.parse(
                "ai-1=http://localhost:8000,ai-2=http://localhost:8000"));
    }

    @Test
    void rejectsLoopbackAliasesAsDuplicateCapacity() {
        assertThrows(IllegalArgumentException.class, () -> AiServerPoolConfiguration.parse(
                "ai-1=http://127.0.0.1:8000,ai-2=http://localhost:8000"));
    }
}
