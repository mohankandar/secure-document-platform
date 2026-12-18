package com.securedoc.platform.api.security;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every scratch file of the app is made by the work folder ({@code WorkFolder}) or one of its encrypted files
 * ({@code SealedWorkFile}, {@code SealedRandomAccess}). No other main code makes a temporary file or folder, reads the OS
 * temp folder, or lets PDFBox keep plain scratch files.
 */
class ScratchFilesOnlyInTheWorkFolderTest {

    private static final Pattern MAKES_SCRATCH = Pattern.compile(
            "createTemp(File|Directory)\\s*\\(|java\\.io\\.tmpdir|setupTempFileOnly|setupMixed|deleteOnExit|ScratchFile");

    /** The work folder itself: it makes the files every other step asks it for. */
    private static final Set<String> ALLOWED = Set.of("WorkFolder.java", "SealedWorkFile.java");

    @Test
    void noMainCodeOutsideTheWorkFolderMakesAScratchFile() throws IOException {
        Path backend = Path.of("..").toAbsolutePath().normalize();
        List<String> found = new ArrayList<>();
        int scanned = 0;
        try (Stream<Path> modules = Files.list(backend)) {
            for (Path module : modules.toList()) {
                Path main = module.resolve(Path.of("src", "main", "java"));
                if (!Files.isDirectory(main)) continue;
                try (Stream<Path> files = Files.walk(main)) {
                    for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                        scanned++;
                        if (ALLOWED.contains(file.getFileName().toString())) continue;
                        List<String> lines = Files.readAllLines(file);
                        for (int i = 0; i < lines.size(); i++) {
                            if (MAKES_SCRATCH.matcher(lines.get(i)).find()) {
                                found.add(backend.relativize(file) + ":" + (i + 1));
                            }
                        }
                    }
                }
            }
        }
        assertTrue(scanned > 500, "the backend's sources were found (" + scanned + ")");
        assertEquals(List.of(), found, "scratch files outside the work folder");
    }
}
