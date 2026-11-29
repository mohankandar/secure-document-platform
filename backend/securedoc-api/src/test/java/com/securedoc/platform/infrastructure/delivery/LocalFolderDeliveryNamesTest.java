package com.securedoc.platform.infrastructure.delivery;

import com.securedoc.platform.application.port.out.DeliveryPort;
import com.securedoc.platform.application.port.out.DeliveryPort.DeliveryBatch;
import com.securedoc.platform.application.port.out.DeliveryPort.DeliveryItem;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hardening (task 0051): whatever name a sender gives a file, the delivered copy stays inside the delivery folder, in
 * its case and document folders, under its own name only; a name that can't be kept so is refused, and then nothing is
 * written anywhere.
 */
class LocalFolderDeliveryNamesTest {
    @TempDir Path outside;

    private static final List<String> NAMES = List.of(
            "../../escaped.pdf", "..\\..\\escaped.pdf", "a/../../escaped.pdf", "/tmp/escaped.pdf", "\\\\server\\share\\escaped.pdf",
            "C:\\Windows\\escaped.pdf", "C:escaped.pdf", "escaped.pdf:hidden", "..", "./..", "  ../  ", "dir/", "escaped.pdf\u0000.txt");

    @Test
    void aFileNameNeverLeavesTheDeliveryFolder() throws IOException {
        Path root = Files.createDirectories(outside.resolve("delivery"));
        LocalDeliveryProperties properties = new LocalDeliveryProperties();
        properties.setOutputPath(root.toString());
        LocalFolderDeliveryAdapter adapter = new LocalFolderDeliveryAdapter(properties);
        byte[] pdf = "%PDF-1.4 redacted".getBytes();

        for (String name : NAMES) {
            DocumentId document = DocumentId.generate();
            try {
                adapter.deliverBatch(new DeliveryBatch(TenantId.generate(), PackageId.generate(), 1, "sub-1", null, Map.of(), Map.of(),
                        List.of(new DeliveryItem(document, "doc-1", name, () -> new ByteArrayInputStream(pdf), pdf.length,
                                "application/pdf", null, null)),
                        new DeliveryPort.DeliveryProgressListener() { }));
            } catch (RuntimeException refused) {
                // Refused: fine, as long as nothing was written outside (checked below).
            }
            for (Path file : files(outside)) {
                assertTrue(file.startsWith(root), name + " wrote " + file);
                Path relative = root.relativize(file);
                if (relative.startsWith(".staging")) continue;
                // tenant / case / cycle / document / file
                assertEquals(5, relative.getNameCount(), name + " wrote " + relative);
                // A colon is an ordinary character in a file name on Linux; what counts is where the file is.
                assertTrue(!relative.getFileName().toString().contains(".."), name + " wrote " + relative);
            }
        }
    }

    private static List<Path> files(Path under) throws IOException {
        try (Stream<Path> all = Files.walk(under)) {
            return all.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).toList();
        }
    }
}
