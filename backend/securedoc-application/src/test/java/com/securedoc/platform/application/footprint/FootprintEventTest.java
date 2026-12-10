package com.securedoc.platform.application.footprint;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0311: the footprint keeps counts, codes, names and receipt numbers only, from each kind's allow-list. */
class FootprintEventTest {

    /** A keyed fingerprint in the Fingerprinter's form (made up). */
    private static final String KEY = "f1." + "Ab3_-x".repeat(7) + "Q";

    private static FootprintEvent event(FootprintEvent.Kind kind, String key, Map<String, Object> about) {
        return new FootprintEvent(UUID.randomUUID(), UUID.randomUUID(), Instant.now(), UUID.randomUUID(), kind, key,
                null, about);
    }

    @Test
    void anEventKeepsTheFactsItsKindAllows() {
        FootprintEvent e = event(FootprintEvent.Kind.INTAKE, KEY,
                Map.of("sourceKind", "WATCHED_FOLDER", "sourceName", "Branch 12 scans", "intakeType", "MIGRATION",
                        "documents", 3, "pages", 7));
        assertEquals(5, e.about().size());
        assertEquals("MIGRATION", e.about().get("intakeType"));
    }

    @Test
    void everyKindHasAnAllowList() {
        assertEquals(EnumSet.allOf(FootprintEvent.Kind.class), EnumSet.copyOf(FootprintEvent.ALLOWED.keySet()));
    }

    @Test
    void aFactTheKindDoesNotAllowIsRefused() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> event(FootprintEvent.Kind.PROCESSED, null, Map.of("comment", "ok")));
        assertTrue(e.getMessage().contains("PROCESSED may not hold 'comment'"));
    }

    @Test
    void freeTextOrAStructuredValueIsRefusedAndNeverRepeatedInTheMessage() {
        String sentence = "The buyer's number is 512-48-3976; please call back tomorrow about the closing statement.";
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> event(FootprintEvent.Kind.DELIVERY_FAILED, null, Map.of("code", sentence)));
        assertFalse(e.getMessage().contains("512-48-3976"), "the refused value is never in the message");
        assertThrows(IllegalArgumentException.class,
                () -> event(FootprintEvent.Kind.DELIVERED, null, Map.of("receipt", Map.of("a", 1))));
        assertThrows(IllegalArgumentException.class,
                () -> event(FootprintEvent.Kind.DELIVERED, null, Map.of("documents", -1)));
    }

    @Test
    void theIdentifierIsKeptAsAFingerprintNeverAsItself() {
        assertThrows(IllegalArgumentException.class, () -> event(FootprintEvent.Kind.INTAKE, "TS-104857", Map.of()));
        assertThrows(UnsupportedOperationException.class, () -> event(FootprintEvent.Kind.INTAKE, null, null)
                .about().put("pages", 1));
    }

    @Test
    void theKeyHasTheFingerprintersFormAndFitsItsColumn() {
        assertEquals(KEY, event(FootprintEvent.Kind.INTAKE, KEY, Map.of()).identifierKey());
        assertTrue(("f123456789." + "A".repeat(43)).length() <= 64, "the longest form fits identifier_key varchar(64)");
        for (String bad : new String[] {"a3f09c1d2b4e5f60", "000000104857", "f0." + "A".repeat(43), "f1." + "A".repeat(42),
                "f1." + "A".repeat(42) + "="}) {
            assertThrows(IllegalArgumentException.class, () -> event(FootprintEvent.Kind.INTAKE, bad, Map.of()), bad);
        }
    }
}
