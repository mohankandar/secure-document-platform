package com.securedoc.platform.application.detection.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Owner 14 Dec 08:51, the hold's bar: {@link IdPages#signs} on pages read in earlier rounds. Runs only with
 * {@code ID_REPLAY_DIR} set: a folder of {@code <n>.txt} page readings (test-set documents only). Writes
 * {@code <n>\t<signs>} to {@code signs.tsv} there; never a word of a page.
 */
class IdPagesReplayTool {

    @Test
    @EnabledIfEnvironmentVariable(named = "ID_REPLAY_DIR", matches = ".+")
    void replay() throws Exception {
        Path dir = Path.of(System.getenv("ID_REPLAY_DIR"));
        List<String> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.getFileName().toString().matches("\\d+\\.txt")).toList()) {
                String n = f.getFileName().toString().replace(".txt", "");
                out.add(n + "\t" + IdPages.signs(Files.readString(f, StandardCharsets.UTF_8)));
            }
        }
        Files.write(dir.resolve("signs.tsv"), out, StandardCharsets.UTF_8);
    }
}
