package com.securedoc.platform.api.upload;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R27-C2b: no upload part is ever written to a plain file. The servlet's multipart reading stays off, and no main code
 * brings back a way that writes parts to disk: the servlet's parts, Spring's {@code MultipartFile}, or FileUpload's
 * disk items. Uploads go through {@link StreamedUpload} only. The scan bridge is a program of its own (its simulator
 * takes a file the servlet's way) and is left out, as in R27-C1.
 */
class UploadsNeverPlainGuardTest {

    private static final Pattern PLAIN_PARTS = Pattern.compile(
            "\\bMultipartFile\\b|@RequestPart\\b|[Rr]equest\\(?\\)?\\.getParts?\\(|MultipartConfigElement|\\bparseRequest\\(|\\bparseParameterMap\\("
                    + "|DiskFileItemFactory\\.builder|new DiskFileItemFactory|JakartaServletDiskFileUpload|MultipartResolver");

    @Test
    void theServletsMultipartReadingIsOff() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        assertEquals("false", String.valueOf(yaml.getObject().get("spring.servlet.multipart.enabled")));
    }

    @Test
    void noMainCodeReadsUploadPartsAnyOtherWay() throws IOException {
        Path backend = Path.of("..").toAbsolutePath().normalize();
        List<String> found = new ArrayList<>();
        int scanned = 0;
        try (Stream<Path> modules = Files.list(backend)) {
            for (Path module : modules.toList()) {
                Path main = module.resolve(Path.of("src", "main", "java"));
                if (!Files.isDirectory(main) || module.getFileName().toString().equals("securedoc-scan-bridge")) continue;
                try (Stream<Path> files = Files.walk(main)) {
                    for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                        scanned++;
                        List<String> lines = Files.readAllLines(file);
                        for (int i = 0; i < lines.size(); i++) {
                            if (PLAIN_PARTS.matcher(lines.get(i)).find()) found.add(backend.relativize(file) + ":" + (i + 1));
                        }
                    }
                }
            }
        }
        assertTrue(scanned > 500, "the backend's sources were found (" + scanned + ")");
        assertEquals(List.of(), found, "upload parts read another way than StreamedUpload");
    }
}
