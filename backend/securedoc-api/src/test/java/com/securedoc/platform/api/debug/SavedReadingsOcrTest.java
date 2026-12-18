package com.securedoc.platform.api.debug;

import com.securedoc.platform.application.port.out.OcrPort.OcrPageInput;
import com.securedoc.platform.application.port.out.OcrPort.OcrPageOutput;
import com.securedoc.platform.application.port.out.OcrPort.OcrTextSpan;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedReadingsOcrTest {

    @TempDir
    Path folder;

    private static OcrPageInput page(byte[] image) {
        return new OcrPageInput(1, image, "image/png", 10, 20);
    }

    @Test
    void anyChangeToTheImageTheReadingOrTheReaderMakesANewKey() {
        TesseractOcrProperties settings = new TesseractOcrProperties();
        SavedReadingsOcr reader = new SavedReadingsOcr(settings, folder, "reader-a");
        String key = reader.keyOf(page(new byte[] {1, 2, 3}), "plain");

        assertEquals(key, new SavedReadingsOcr(settings, folder, "reader-a").keyOf(page(new byte[] {1, 2, 3}), "plain"));
        assertNotEquals(key, reader.keyOf(page(new byte[] {1, 2, 4}), "plain"));
        assertNotEquals(key, reader.keyOf(page(new byte[] {1, 2, 3}), "with-sparse-text"));
        assertNotEquals(key, reader.keyOf(new OcrPageInput(2, new byte[] {1, 2, 3}, "image/png", 10, 20), "plain"));
        assertNotEquals(key, new SavedReadingsOcr(settings, folder, "reader-b").keyOf(page(new byte[] {1, 2, 3}), "plain"));
        TesseractOcrProperties otherDpi = new TesseractOcrProperties();
        otherDpi.setRenderDpi(settings.getRenderDpi() + 1);
        assertNotEquals(key, new SavedReadingsOcr(otherDpi, folder, "reader-a").keyOf(page(new byte[] {1, 2, 3}), "plain"));
    }

    @Test
    void everyOcrSettingIsInTheKey() {
        String text = SavedReadingsOcr.settingsText(new TesseractOcrProperties());
        for (String setting : List.of("getExecutable", "getLanguage", "getPageSegmentationMode", "getRenderDpi",
                "getMinimumPageConfidence", "getBlankPageDarkPixelRatio", "getSparseNativeImageCheckDpi")) {
            assertTrue(text.contains(setting + "="), setting);
        }
    }

    @Test
    void withoutTheReadersFingerprintNothingIsSavedOrReused() {
        assertThrows(IllegalArgumentException.class, () -> new SavedReadingsOcr(new TesseractOcrProperties(), folder, " "));
    }

    @Test
    void aSavedReadingIsGivenBackExactlyAsItWasRead() throws Exception {
        SavedReadingsOcr reader = new SavedReadingsOcr(new TesseractOcrProperties(), folder, "reader-a");
        OcrPageInput input = page(new byte[] {9, 8, 7});
        OcrPageOutput read = new OcrPageOutput("Account 0.1 x", List.of(
                new OcrTextSpan(0, 7, 0.1234567890123, 0.2, 0.3, 0.04, 0.91),
                new OcrTextSpan(8, 11, 0.5, 0.25, 0.1, 0.04, 0.333333333333333)), 0.87);
        String key = reader.keyOf(input, "with-sparse-text");
        Path file = folder.resolve(key.substring(0, 2)).resolve(key + ".json");
        Files.createDirectories(file.getParent());
        Files.write(file, JsonMapper.builderWithJackson2Defaults().build().writeValueAsBytes(read));

        assertEquals(read, reader.recognizeWithSparseText(input));
    }
}
