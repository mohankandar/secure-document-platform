package com.securedoc.platform.api.platform;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReaderPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0304: the screen's body with the new formats, the layout, the readiness and samples sent as files. */
class TriggerMappingBodyTest {

    private static TriggerMappingBody body(String format, TriggerMappingBody.LayoutBody layout,
                                           TriggerMappingBody.ReadinessBody readiness) {
        return new TriggerMappingBody(null, format, "*.csv", Map.of("contract_number", "Contract No"), "File", null,
                null, null, null, Map.of(), null, Map.of(), null, null, null, null, layout, readiness);
    }

    @Test
    void theLayoutAndTheReadinessRoundTrip() {
        TriggerMappingBody sent = body("delimited", new TriggerMappingBody.LayoutBody(";", true, "one_row", null),
                new TriggerMappingBody.ReadinessBody("manifest_and_marker", "*.ok", 60));
        TriggerFileRule rule = sent.rule();
        assertEquals(TriggerFileRule.Format.DELIMITED, rule.format());
        assertEquals(";", rule.layout().delimiter());
        assertEquals(TriggerFileRule.Rows.ONE_ROW, rule.layout().rows());
        assertEquals(TriggerFileRule.ReadinessMode.MANIFEST_AND_MARKER, rule.readiness().mode());
        TriggerMappingBody back = TriggerMappingBody.of(3, rule, null, null);
        assertEquals("ONE_ROW", back.layout().rows());
        assertEquals(60, back.readiness().settleSeconds());
        assertEquals(rule, back.rule());
    }

    @Test
    void a0293BodyWithoutLayoutOrReadinessGetsTheDefaults() {
        TriggerFileRule rule = body("XML", null, null).rule();
        assertEquals(TriggerFileRule.Layout.NONE, rule.layout());
        assertEquals(TriggerFileRule.Readiness.TRIGGER, rule.readiness());
    }

    @Test
    void unknownNamesAreRefused() {
        assertThrows(ValidationException.class, () -> body("CSV", null, null).rule());
        assertThrows(ValidationException.class,
                () -> body("DELIMITED", new TriggerMappingBody.LayoutBody(",", true, "SOME", null), null).rule());
        assertThrows(ValidationException.class,
                () -> body("DELIMITED", null, new TriggerMappingBody.ReadinessBody("WHENEVER", null, 0)).rule());
    }

    @Test
    void aSampleIsTextOrAFileNeverBoth() {
        byte[] file = {'P', 'K', 3, 4, (byte) 0xFF};
        assertArrayEquals(file, TriggerMappingBody.sampleBytes(null, Base64.getEncoder().encodeToString(file)));
        assertArrayEquals("a=1".getBytes(StandardCharsets.UTF_8), TriggerMappingBody.sampleBytes("a=1", null));
        assertThrows(ValidationException.class, () -> TriggerMappingBody.sampleBytes("a=1", "YQ=="));
        assertThrows(ValidationException.class, () -> TriggerMappingBody.sampleBytes(null, "not base64 !"));
        assertThrows(ValidationException.class, () -> TriggerMappingBody.sampleBytes(null, null));
        String tooLarge = Base64.getEncoder().encodeToString(new byte[TriggerFileReaderPort.MAX_BYTES + 1024]);
        assertThrows(ValidationException.class, () -> TriggerMappingBody.sampleBytes(null, tooLarge));
    }

    @Test
    void theRequestsNeverPrintTheSample() {
        assertFalse(new TriggerMappingBody.TestRequest(null, "123-45-6789", null).toString().contains("6789"));
        assertFalse(new TriggerMappingBody.DiscoverRequest("MTIzLTQ1LTY3ODk=").toString().contains("MTIz"));
    }
}
