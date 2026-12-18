package com.securedoc.platform.infrastructure.ocr;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Runs Tesseract with the page image on its standard input and its answer on its standard output
 * ({@code tesseract stdin stdout ...}), so no page image and no recognised text is ever written to a file. The image is
 * written and the answer read at the same time, so neither side waits on a full pipe. Tesseract's error output is
 * discarded: it can echo input.
 */
public final class TesseractPipe {

    /**
     * What Tesseract answered: its exit status and everything it wrote, or that it ran out of time (then killed).
     * {@code cut}: the answer is not whole (longer than the most kept, or still being read when the wait ended). A cut
     * answer is never used: words missing from a reading are values never found.
     */
    public record Answer(boolean timedOut, boolean cut, int exitStatus, byte[] output) {
        public boolean ok() {
            return !timedOut && !cut && exitStatus == 0;
        }

        /** The answer's lines, split as {@code Files.readAllLines} splits a file. */
        public List<String> lines() throws IOException {
            List<String> lines = new ArrayList<>();
            try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                    new java.io.ByteArrayInputStream(output), java.nio.charset.StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) lines.add(line);
            }
            return lines;
        }
    }

    private TesseractPipe() {
    }

    /**
     * Runs {@code executable stdin stdout options...} with {@code image} as its input.
     *
     * @param maxOutput the most bytes of the answer kept (the rest is read and dropped, and the answer is {@code cut})
     * @throws IOException when Tesseract can't be started
     */
    public static Answer run(String executable, List<String> options, byte[] image, long timeoutSeconds, int maxOutput)
            throws IOException, InterruptedException {
        Objects.requireNonNull(image, "image");
        List<String> command = new ArrayList<>(options.size() + 3);
        command.add(executable);
        command.add("stdin");
        command.add("stdout");
        command.addAll(options);
        Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        Thread writer = Thread.ofVirtual().start(() -> {
            try (OutputStream in = process.getOutputStream()) {
                in.write(image);
            } catch (IOException closedEarly) {
                // Tesseract stopped reading (it failed or was killed): its exit status says what happened.
            }
        });
        ByteArrayOutputStream answer = new ByteArrayOutputStream();
        java.util.concurrent.atomic.AtomicBoolean overCap = new java.util.concurrent.atomic.AtomicBoolean();
        Thread reader = Thread.ofVirtual().start(() -> {
            byte[] buffer = new byte[8192];
            try (InputStream out = process.getInputStream()) {
                for (int n; (n = out.read(buffer)) > 0; ) {
                    int keep = Math.min(n, maxOutput - answer.size());
                    if (keep > 0) answer.write(buffer, 0, keep);
                    if (keep < n) overCap.set(true);
                }
            } catch (IOException closed) {
                // The process was killed: the answer is not used.
            }
        });
        try {
            if (!process.waitFor(Math.max(1, timeoutSeconds), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
                return new Answer(true, false, -1, new byte[0]);
            }
            boolean readToTheEnd = reader.join(java.time.Duration.ofSeconds(Math.max(1, timeoutSeconds)));
            writer.join(1000);
            if (!readToTheEnd) process.destroyForcibly();
            boolean cut = !readToTheEnd || overCap.get();
            return new Answer(false, cut, process.exitValue(), cut ? new byte[0] : answer.toByteArray());
        } catch (InterruptedException e) {
            process.destroyForcibly();
            throw e;
        }
    }
}
