package com.securedoc.platform.infrastructure.ocr;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The image on Tesseract's input and the answer on its output give the same bytes as the image in a file and the answer
 * written to a file, for every way the app calls Tesseract: the page reading (TSV, the page mode and the sparse mode),
 * the orientation question, and the turned lines' reading. Made-up pages; skipped where Tesseract is not installed.
 */
class TesseractPipeSameAsFilesTest {

    private static final TesseractOcrProperties SETTINGS = new TesseractOcrProperties();

    @TempDir
    Path temp;

    @BeforeAll
    static void tesseractInstalled() {
        boolean installed;
        try {
            Process p = new ProcessBuilder(SETTINGS.getExecutable(), "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            installed = p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception e) {
            installed = false;
        }
        Assumptions.assumeTrue(installed, "Tesseract is not installed here");
    }

    @Test
    void thePageReadingIsTheSameInBothPageModes() throws Exception {
        byte[] page = png(formPage(false));
        for (int psm : List.of(SETTINGS.getPageSegmentationMode(), TesseractOcrAdapter.SPARSE_TEXT_PSM)) {
            List<String> options = List.of("-l", SETTINGS.getLanguage(), "--psm", Integer.toString(psm), "tsv");
            byte[] fromFiles = byFiles(page, options, "tsv");
            byte[] fromPipe = byPipe(page, options);
            assertTrue(fromFiles.length > 100, "a real reading, psm " + psm);
            assertEquals(asRead(fromFiles), asRead(fromPipe), "psm " + psm);
        }
    }

    @Test
    void anAnswerLongerThanTheMostKeptIsCutAndNotUsed() throws Exception {
        TesseractPipe.Answer answer = TesseractPipe.run(SETTINGS.getExecutable(),
                List.of("-l", SETTINGS.getLanguage(), "--psm", Integer.toString(SETTINGS.getPageSegmentationMode()), "tsv"),
                png(formPage(false)), 120, 64);
        assertEquals(0, answer.exitStatus());
        assertTrue(answer.cut(), "a TSV longer than 64 bytes is cut");
        assertFalse(answer.ok(), "a cut answer is never used");
        assertEquals(0, answer.output().length, "nothing of a cut answer is kept");
    }

    @Test
    void theTurnedLinesReadingIsTheSame() throws Exception {
        byte[] page = png(formPage(true));
        List<String> options = List.of("-l", SETTINGS.getLanguage(), "--psm",
                Integer.toString(SETTINGS.getPageSegmentationMode()), "tsv");
        assertEquals(asRead(byFiles(page, options, "tsv")), asRead(byPipe(page, options)));
    }

    @Test
    void theOrientationAnswerIsTheSame() throws Exception {
        byte[] page = png(turned(formPage(false)));
        List<String> options = List.of("--psm", "0");
        Path image = Files.write(temp.resolve("osd.png"), page);
        Process p = new ProcessBuilder(SETTINGS.getExecutable(), image.toString(), "stdout", "--psm", "0")
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        byte[] fromFile = p.getInputStream().readAllBytes();
        assertTrue(p.waitFor(120, TimeUnit.SECONDS));
        Assumptions.assumeTrue(p.exitValue() == 0, "Tesseract's orientation data is not installed here");
        assertTrue(new String(fromFile).contains("Rotate"), "a real orientation answer");
        assertArrayEquals(fromFile, byPipe(page, options));
    }

    @Test
    void theLinesAreSplitAsAFileIsRead() throws Exception {
        TesseractPipe.Answer answer = new TesseractPipe.Answer(false, false, 0, "a\tb\r\nc\nd\re".getBytes());
        assertEquals(List.of("a\tb", "c", "d", "e"), answer.lines());
    }

    /**
     * The answer as the adapter reads it. On Windows Tesseract ends its lines with CR LF on its output and LF in a
     * file; read as lines, the two are the same.
     */
    private static List<String> asRead(byte[] answer) throws IOException {
        return new TesseractPipe.Answer(false, false, 0, answer).lines();
    }

    /** The old way: the image in a file, the answer in {@code <base>.<extension>}. */
    private byte[] byFiles(byte[] image, List<String> options, String extension) throws Exception {
        Path folder = Files.createTempDirectory(temp, "files-");
        Path file = Files.write(folder.resolve("page.png"), image);
        List<String> command = new ArrayList<>(List.of(SETTINGS.getExecutable(), file.toString(),
                folder.resolve("result").toString()));
        command.addAll(options);
        run(command);
        return Files.readAllBytes(folder.resolve("result." + extension));
    }

    private static byte[] byPipe(byte[] image, List<String> options) throws Exception {
        TesseractPipe.Answer answer = TesseractPipe.run(SETTINGS.getExecutable(), options, image, 120, 64 * 1024 * 1024);
        assertTrue(answer.ok(), "exit " + answer.exitStatus());
        return answer.output();
    }

    private static byte[] run(List<String> command) throws Exception {
        Process p = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        byte[] out = p.getInputStream().readAllBytes();
        assertTrue(p.waitFor(120, TimeUnit.SECONDS));
        assertEquals(0, p.exitValue());
        return out;
    }

    /** A made-up form; with {@code marginNote} a line printed up the left margin too. */
    private static BufferedImage formPage(boolean marginNote) {
        BufferedImage image = new BufferedImage(1700, 2200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.setColor(Color.BLACK);
            g.setFont(new Font(Font.SERIF, Font.PLAIN, 40));
            String[] lines = {"SAMPLE LOAN APPLICATION", "Borrower name: Alex Example", "SSN: 123-45-6789",
                    "Date of birth: 01/02/1980", "Account no. 000123456789", "Card number 4111 1111 1111 1111",
                    "Signed at Sampletown on 14 March 2026"};
            for (int i = 0; i < lines.length; i++) g.drawString(lines[i], 200, 300 + i * 120);
            if (marginNote) {
                AffineTransform before = g.getTransform();
                g.rotate(-Math.PI / 2, 90, 1800);
                g.drawString("File copy 123-45-6789 kept with this form", 90, 1800);
                g.setTransform(before);
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    private static BufferedImage turned(BufferedImage image) {
        BufferedImage out = new BufferedImage(image.getHeight(), image.getWidth(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.translate(image.getHeight(), 0);
            g.rotate(Math.PI / 2);
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static byte[] png(BufferedImage image) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
