package com.securedoc.platform.api.debug;

import com.securedoc.platform.infrastructure.ocr.TesseractOcrAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The OCR reader with saved readings: a page image read once is read from its saved result after that, when nothing
 * that could change the reading has changed. The key holds the exact image bytes and its size, the page number, the
 * kind of reading (plain or with the sparse second pass), every OCR setting, and the reader's fingerprint given by the
 * caller (the reading code's own classes, the libraries, the OCR program's version and its model files). Any change to
 * one of them makes a new key, so the page is read fresh; a saved result that can't be read is read fresh too.
 *
 * <p>Because the key is the image itself, a redacted page whose covers changed is a new image and is read fresh, and a
 * turned or re-rendered page is a new image too. Results are written whole (to a temporary file, then moved), so
 * readers running side by side never see half a result.</p>
 */
class SavedReadingsOcr extends TesseractOcrAdapter {

    private static final ObjectMapper JSON = JsonMapper.builderWithJackson2Defaults().build();
    private static final AtomicInteger SAVED = new AtomicInteger();
    private static final AtomicInteger REUSED = new AtomicInteger();

    private final Path folder;
    private final String readerKey;

    SavedReadingsOcr(TesseractOcrProperties settings, Path folder, String fingerprint) {
        super(settings);
        if (fingerprint == null || fingerprint.isBlank()) {
            throw new IllegalArgumentException("saved readings need the reader's fingerprint; without it every page reads fresh");
        }
        this.folder = folder;
        this.readerKey = fingerprint.trim() + "\n" + settingsText(settings);
    }

    /** Every OCR setting by its getter, in name order, so a setting added later joins the key without a code change. */
    static String settingsText(TesseractOcrProperties settings) {
        StringBuilder text = new StringBuilder();
        Method[] getters = Arrays.stream(TesseractOcrProperties.class.getMethods())
                .filter(m -> m.getParameterCount() == 0 && m.getDeclaringClass() == TesseractOcrProperties.class)
                .filter(m -> m.getName().startsWith("get") || m.getName().startsWith("is"))
                .sorted(Comparator.comparing(Method::getName))
                .toArray(Method[]::new);
        for (Method getter : getters) {
            try {
                text.append(getter.getName()).append('=').append(getter.invoke(settings)).append('\n');
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("an OCR setting could not be read for the saved readings' key: " + getter.getName(), e);
            }
        }
        return text.toString();
    }

    @Override
    public OcrPageOutput recognize(OcrPageInput input) {
        return savedOrRead(input, "plain", () -> super.recognize(input));
    }

    @Override
    public OcrPageOutput recognizeWithSparseText(OcrPageInput input) {
        return savedOrRead(input, "with-sparse-text", () -> super.recognizeWithSparseText(input));
    }

    /** How many page readings were saved and how many reused in this JVM, for the run's log. */
    static String counts() {
        return "saved=" + SAVED.get() + " reused=" + REUSED.get();
    }

    String keyOf(OcrPageInput input, String reading) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((readerKey + "\nreading=" + reading + "\npage=" + input.pageNumber() + "\ntype=" + input.imageMimeType()
                    + "\nsize=" + input.pixelWidth() + "x" + input.pixelHeight() + "\nimage=").getBytes(StandardCharsets.UTF_8));
            digest.update(input.imageBytes());
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private OcrPageOutput savedOrRead(OcrPageInput input, String reading, java.util.function.Supplier<OcrPageOutput> read) {
        String key = keyOf(input, reading);
        Path file = folder.resolve(key.substring(0, 2)).resolve(key + ".json");
        if (Files.isRegularFile(file)) {
            try {
                OcrPageOutput saved = JSON.readValue(Files.readAllBytes(file), OcrPageOutput.class);
                REUSED.incrementAndGet();
                return saved;
            } catch (Exception unreadable) {
                // A saved result that can't be read is never trusted: the page is read again and saved over it.
            }
        }
        OcrPageOutput output = read.get();
        try {
            Files.createDirectories(file.getParent());
            Path part = file.resolveSibling(key + "." + UUID.randomUUID() + ".part");
            Files.write(part, JSON.writeValueAsBytes(output));
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            SAVED.incrementAndGet();
        } catch (Exception e) {
            throw new IllegalStateException("a page reading could not be saved: " + file, e);
        }
        return output;
    }
}
