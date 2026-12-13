package com.securedoc.platform.api.platform.engine;

import com.securedoc.platform.application.settings.engine.EngineChoice;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0351: "date last proven" from the release file; anything that does not read is "not proven", never made up. */
class EngineProofsTest {

    @Test
    void theShippedFileReadsAndProvesNothingYet() {
        EngineProofs shipped = EngineProofs.shipped();
        for (EngineChoice c : EngineChoice.values()) {
            assertTrue(shipped.last(c, c.defaultValue()).isEmpty(), c.key());
        }
    }

    @Test
    void theNewestProofOfAValueCountsAndABadLineIsLeftOut() {
        EngineProofs proofs = EngineProofs.of("""
                {"format": 1, "proven": [
                  {"choice": "clerk", "value": "on", "date": "2026-12-10", "round": "r16"},
                  {"choice": "clerk", "value": "on", "date": "2026-12-13", "round": "r18"},
                  {"choice": "clerk", "value": "off", "date": "13 Dec", "round": "r18"},
                  {"choice": "not-a-choice", "value": "on", "date": "2026-12-13", "round": "r18"},
                  {"choice": "docling", "value": "on", "date": "2026-12-13", "round": ""}
                ]}""");
        assertEquals(Optional.of(new EngineProofs.Proof(LocalDate.parse("2026-12-13"), "r18")),
                proofs.last(EngineChoice.CLERK, "on"));
        assertTrue(proofs.last(EngineChoice.CLERK, "off").isEmpty(), "a date that does not read");
        assertTrue(proofs.last(EngineChoice.DOCLING, "on").isEmpty(), "no round");
        assertTrue(proofs.last(EngineChoice.TEXT_AI_MODEL, "").isEmpty());
        assertThrows(RuntimeException.class, () -> EngineProofs.of("{\"format\": 2, \"proven\": []}"));
    }
}
