package com.securedoc.platform.application.lifecycle.hold;

import com.securedoc.platform.application.export.service.PackageDocumentExportService;
import com.securedoc.platform.application.export.service.SplitStoreExportService;
import com.securedoc.platform.application.port.out.DeliveryPort;
import com.securedoc.platform.application.port.out.DerivedDestinationDeliveryPort;
import com.securedoc.platform.application.routing.service.DerivedDeliveryService;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * No send reaches a destination without the delivery hold check. The services that send take only the gated ports
 * (any constructor that takes a destination port takes the gated one), and no other code of the product calls a
 * destination's send. The destinations' own adapters may hand a send on to one another: they sit behind the gate. A
 * new way of sending fails here until it goes through the gate.
 */
class EverySendPassesTheHoldGateTest {

    /** The services that send, by the port they send through. */
    private static final List<Class<?>> SENDERS = List.of(PackageDocumentExportService.class,
            SplitStoreExportService.class, DerivedDeliveryService.class);

    /** The only source files that may call a destination's send: the gated services and the gate itself. */
    private static final Set<String> MAY_SEND = Set.of("PackageDocumentExportService.java",
            "SplitStoreExportService.java", "DerivedDeliveryService.java", "HeldSendGate.java",
            // Kept for its old tests only: nothing in the product builds it (checked below).
            "DocumentExportService.java");

    private static final Pattern SEND_CALL = Pattern.compile("\\.\\s*deliver(Batch)?\\s*\\(");

    @Test
    void theServicesThatSendTakeOnlyTheGatedPorts() {
        List<String> raw = new ArrayList<>();
        for (Class<?> sender : SENDERS) {
            for (Constructor<?> constructor : sender.getConstructors()) {
                for (Class<?> parameter : constructor.getParameterTypes()) {
                    boolean port = DeliveryPort.class.isAssignableFrom(parameter)
                            || DerivedDestinationDeliveryPort.class.isAssignableFrom(parameter);
                    boolean gated = parameter == HeldSendGate.GatedDeliveryPort.class
                            || parameter == HeldSendGate.GatedDerivedPort.class;
                    if (port && !gated) raw.add(sender.getSimpleName() + " takes " + parameter.getSimpleName());
                }
            }
        }
        assertEquals(List.of(), raw, "a sender built with an ungated port would send past the hold check");
    }

    @Test
    void noOtherCodeCallsADestinationsSend() throws IOException {
        Path backend = Path.of("").toAbsolutePath().getParent();
        List<String> found = new ArrayList<>();
        List<String> buildsTheOldService = new ArrayList<>();
        try (Stream<Path> files = Files.walk(backend)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> f.toString().replace('\\', '/').contains("/src/main/java/")).toList()) {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                String name = file.getFileName().toString();
                if (SEND_CALL.matcher(text).find() && !MAY_SEND.contains(name)
                        && !file.toString().replace('\\', '/').contains("/infrastructure/")) {
                    found.add(backend.relativize(file).toString());
                }
                if (Pattern.compile("new\\s+([\\w.]+\\.)?DocumentExportService\\s*\\(").matcher(text).find()) {
                    buildsTheOldService.add(name);
                }
            }
        }
        assertEquals(List.of(), found, "code that sends outside the gated services");
        assertEquals(List.of(), buildsTheOldService, "the old single-document export is built in the product");
    }
}
