package com.securedoc.platform.infrastructure.pdf;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A plain working copy of a document (a page image, OCR text, a decrypted PDF) is made only in a folder the code names:
 * the server's work folder, readable by the app account only and swept at start and by age. A temporary file or folder
 * made without naming its folder lands in the operating system's temp folder, outside those rights and sweeps, so main
 * code never makes one. Only the work folder itself reads where the system's temp folder is.
 */
class WorkCopiesStayInTheWorkFolderTest {

    private static final Pattern CALL = Pattern.compile("\\b(Files\\.createTempDirectory|Files\\.createTempFile|File\\.createTempFile)\\s*\\(");
    private static final Path WORK_FOLDER = Path.of("pdf", "WorkFolder.java");

    @Test
    void noMainCodeMakesATemporaryFileWithoutNamingItsFolder() throws IOException {
        List<String> found = new ArrayList<>();
        for (Path file : mainSources()) {
            String source = Files.readString(file, StandardCharsets.UTF_8);
            Matcher m = CALL.matcher(source);
            while (m.find()) {
                int args = topLevelArguments(source, m.end());
                boolean namesNoFolder = switch (m.group(1)) {
                    case "Files.createTempDirectory" -> args == 1;
                    case "Files.createTempFile" -> args == 2;
                    default -> args < 3; // File.createTempFile(prefix, suffix[, directory])
                };
                if (namesNoFolder) found.add(backend().relativize(file) + ":" + line(source, m.start()));
            }
        }
        assertEquals(List.of(), found, "temporary files made in the system temp folder");
    }

    @Test
    void onlyTheWorkFolderReadsWhereTheSystemTempFolderIs() throws IOException {
        List<String> found = new ArrayList<>();
        for (Path file : mainSources()) {
            if (file.endsWith(WORK_FOLDER)) continue;
            String source = Files.readString(file, StandardCharsets.UTF_8);
            int at = source.indexOf("java.io.tmpdir");
            if (at >= 0) found.add(backend().relativize(file) + ":" + line(source, at));
        }
        assertEquals(List.of(), found, "main code that reads the system temp folder itself");
    }

    @Test
    void theCheckSeesACallThatNamesNoFolder() {
        String source = "dir = Files.createTempDirectory(\"x-\"); f = Files.createTempFile(\"a\", \".png\");"
                + " ok = Files.createTempDirectory(root, \"x-\"); ok2 = Files.createTempFile(root, call(1, 2), \".png\");";
        Matcher m = CALL.matcher(source);
        List<Integer> counts = new ArrayList<>();
        while (m.find()) counts.add(topLevelArguments(source, m.end()));
        assertEquals(List.of(1, 2, 2, 3), counts);
    }

    private static List<Path> mainSources() throws IOException {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> modules = Files.list(backend())) {
            for (Path module : modules.filter(Files::isDirectory).toList()) {
                Path main = module.resolve("src/main/java");
                if (!Files.isDirectory(main)) continue;
                try (Stream<Path> walk = Files.walk(main)) {
                    walk.filter(p -> p.toString().endsWith(".java")).forEach(files::add);
                }
            }
        }
        assertTrue(files.size() > 100, "the backend's main sources were found");
        return files;
    }

    private static Path backend() {
        Path here = Path.of("").toAbsolutePath();
        return here.getFileName().toString().startsWith("securedoc-") ? here.getParent() : here;
    }

    /** The number of arguments of the call whose opening bracket ends at {@code from}; nested brackets and strings skipped. */
    static int topLevelArguments(String source, int from) {
        int depth = 0;
        int commas = 0;
        boolean any = false;
        boolean inString = false;
        for (int i = from; i < source.length(); i++) {
            char c = source.charAt(i);
            if (inString) {
                if (c == '\\') i++;
                else if (c == '"') inString = false;
                continue;
            }
            if (c == '"') {
                inString = true;
                any = true;
            } else if (c == '(') {
                depth++;
                any = true;
            } else if (c == ')') {
                if (depth == 0) return any ? commas + 1 : 0;
                depth--;
            } else if (c == ',' && depth == 0) {
                commas++;
            } else if (!Character.isWhitespace(c)) {
                any = true;
            }
        }
        return commas + 1;
    }

    private static int line(String source, int at) {
        int n = 1;
        for (int i = 0; i < at; i++) if (source.charAt(i) == '\n') n++;
        return n;
    }
}
