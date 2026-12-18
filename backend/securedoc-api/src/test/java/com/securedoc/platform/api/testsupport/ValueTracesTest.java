package com.securedoc.platform.api.testsupport;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ValueTracesTest {

    private static final String SSN = "412-55-7531";
    private static final String DOB = "03/14/1962";

    @Test
    void idsTimesHashesAndLongerNumbersHoldNoTrace() {
        for (String text : List.of("at=2026-11-24T05:58:19.637957531Z id=03fe7531-6f6e-46cf-857c-75183b064848",
                "fileSha256=431346f53aea09768279c65d7531f63c2a000a9c65adbe7a2eb23e33bc93d0b1", "pages 175310",
                "ref 4567531")) {
            assertNull(ValueTraces.traceOf(SSN, text), text);
        }
        for (String text : List.of("fingerprint=9410f1176a7b2bd829fabe9adea0fffee13145435b24ae38c17d4eddda99d1962",
                "1196202")) {
            assertNull(ValueTraces.traceOf(DOB, text), text);
        }
    }

    @Test
    void theValueItsDigitsAndItsTailAreTraces() {
        assertEquals(SSN, ValueTraces.traceOf(SSN, "Borrower 412-55-7531"));
        assertEquals("412557531", ValueTraces.traceOf(SSN, "ssn=412557531"));
        for (String text : List.of("last4=7531", "***-**-7531", "ref-7531-x", "2026-11-24 7531Z", "x7531")) {
            assertEquals("7531", ValueTraces.traceOf(SSN, text), text);
        }
        assertEquals("57531", ValueTraces.traceOf(SSN, "tail 57531"), "more than the last four is a trace too");
        assertEquals("1962", ValueTraces.traceOf(DOB, "born 1962"));
    }
}
