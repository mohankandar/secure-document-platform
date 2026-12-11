package com.securedoc.platform.api.monitoring;

import com.documentplatform.monitoring.CheckResult;
import com.documentplatform.monitoring.MonitoringCode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0330 (a) (Path Review §7a, every plug-in has a health check): the vision model and the page layout reader are
 * checked beside the reading service (0263). Each is checked only when it is set up, is never required at start, and
 * shows in Support's status in plain words.
 */
class Task0330HealthItemsTest {

    private HttpServer server;

    private String serve(String path, int status, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(path, exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
        server = null;
    }

    private static String nothingListening() throws IOException {
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return "http://127.0.0.1:" + s.getLocalPort();
        }
    }

    private static ModelServerCheck vision(String link, String model) {
        return new ModelServerCheck(ModelServerCheck.VISION_NAME,
                List.of(MonitoringConfig.server(link, model, "")), false);
    }

    @Test
    void theVisionModelIsWorkingOnlyWhenItsServerOffersIt() throws Exception {
        String link = serve("/v1/models", 200, "{\"data\":[{\"id\":\"text-model\"},{\"id\":\"vision-model\"}]}");
        ModelServerCheck check = vision(link, "vision-model");
        assertEquals(MonitoringCode.MON_WORKING, check.check().code());
        assertEquals("service-vision-model", check.name());
        assertFalse(check.requiredAtStartup());

        ModelServerCheck missing = vision(link, "another-vision-model");
        assertTrue(missing.check().code() != MonitoringCode.MON_WORKING, "a server without the vision model is down");
    }

    @Test
    void theVisionModelIsDownWhenItsServerDoesNotAnswer() throws Exception {
        assertEquals(MonitoringCode.MON_HTTP_UNREACHABLE, vision(nothingListening(), "vision-model").check().code());
    }

    @Test
    void theTextModelCheckKeepsItsName() {
        ModelServerCheck text = new ModelServerCheck(List.of(MonitoringConfig.server("http://127.0.0.1:1", "m", "")), true);
        assertEquals("service-model-server", text.name());
        assertTrue(text.requiredAtStartup());
    }

    @Test
    void thePageLayoutIsWorkingOnlyWhenTheServiceHasTheDoclingLayout() throws Exception {
        String url = serve("/v1/health", 200, "{\"status\":\"ok\",\"contract\":\"1\",\"regions\":\"docling\"}");
        ReadingServiceCheck check = ReadingServiceCheck.layout(url);
        assertEquals(MonitoringCode.MON_WORKING, check.check().code());
        assertEquals("service-page-layout", check.name());
        assertFalse(check.requiredAtStartup());
        // The same answer is a working reading service (0263 unchanged).
        assertEquals(MonitoringCode.MON_WORKING, new ReadingServiceCheck(url).check().code());
    }

    @Test
    void aServiceStartedWithoutTheLayoutIsDownForTheLayoutButWorkingForReading() throws Exception {
        String url = serve("/v1/health", 200, "{\"status\":\"ok\",\"contract\":\"1\",\"regions\":\"off\"}");
        assertEquals(MonitoringCode.MON_HTTP_UNEXPECTED_ANSWER, ReadingServiceCheck.layout(url).check().code());
        assertEquals(MonitoringCode.MON_WORKING, new ReadingServiceCheck(url).check().code());
        stop();
        String older = serve("/v1/health", 200, "{\"status\":\"ok\",\"contract\":\"1\"}");
        assertEquals(MonitoringCode.MON_HTTP_UNEXPECTED_ANSWER, ReadingServiceCheck.layout(older).check().code());
        stop();
        String wrongContract = serve("/v1/health", 200, "{\"contract\":\"2\",\"regions\":\"docling\"}");
        assertEquals(MonitoringCode.MON_HTTP_UNEXPECTED_ANSWER, ReadingServiceCheck.layout(wrongContract).check().code());
    }

    @Test
    void thePageLayoutIsDownWhenTheServiceDoesNotAnswer() throws Exception {
        assertEquals(MonitoringCode.MON_HTTP_UNREACHABLE, ReadingServiceCheck.layout(nothingListening()).check().code());
    }

    @Test
    void supportShowsBothInPlainWordsWithoutModelOrEngineNames() throws Exception {
        String down = nothingListening();
        SupportStatusController.CheckView visionShown = shown(vision(down, "qwen3-vl:8b-instruct"));
        assertEquals("DOWN", visionShown.state());
        assertEquals("The image AI is not answering. Documents that need it are sent to a person; none is passed"
                + " unchecked.", visionShown.cause());
        assertEquals("Check that the AI server runs and offers the image model. Contact support if it keeps happening.",
                visionShown.whatToDo());

        SupportStatusController.CheckView layoutShown = shown(ReadingServiceCheck.layout(down));
        assertEquals("DOWN", layoutShown.state());
        assertEquals("The table layout reader is not answering. Documents kept being processed, checked and redacted;"
                + " tables are read line by line.", layoutShown.cause());
        assertEquals("Restart the LexaVault reading service with table layout on. Contact support if it keeps"
                + " happening.", layoutShown.whatToDo());

        for (SupportStatusController.CheckView v : List.of(visionShown, layoutShown)) {
            String words = (v.cause() + v.whatToDo()).toLowerCase();
            for (String internal : new String[] {"qwen", "docling", "python", "127.0.0.1", "vision-model"}) {
                assertFalse(words.contains(internal), internal);
            }
        }

        String up = serve("/v1/health", 200, "{\"contract\":\"1\",\"regions\":\"docling\"}");
        SupportStatusController.CheckView working = shown(ReadingServiceCheck.layout(up));
        assertEquals("WORKING", working.state());
        assertNull(working.cause());
        assertNull(working.whatToDo());
    }

    private static SupportStatusController.CheckView shown(com.documentplatform.monitoring.DependencyCheck check)
            throws Exception {
        return SupportStatusController.CheckView.of(
                CheckResult.of(check, check.check(), Instant.now(), Duration.ofMillis(5)));
    }

    @Test
    void theVisionModelIsCheckedOnlyWhenAModelAndALinkAreSet() {
        Condition uses = new MonitoringConfig.UsesVisionModel();
        assertFalse(matches(uses, env()));
        assertFalse(matches(uses, env().withProperty("securedoc.ai.vision.model", "v")),
                "a vision model with no link of its own and no AI link");
        assertTrue(matches(uses, env().withProperty("securedoc.ai.vision.model", "v")
                .withProperty("securedoc.ai.base-url", "http://ai:11434")), "the AI link is the vision link");
        assertTrue(matches(uses, env().withProperty("securedoc.ai.vision.model", "v")
                .withProperty("securedoc.ai.vision.base-url", "http://vision:11434")));
        assertFalse(matches(uses, env().withProperty("securedoc.ai.vision.base-url", "http://vision:11434")),
                "no vision model: the pages that need it go to a person; nothing to check");
        assertFalse(matches(uses, env().withProperty("securedoc.ai.provider", "heuristic")
                .withProperty("securedoc.ai.vision.model", "v").withProperty("securedoc.ai.base-url", "http://ai:1")));
    }

    @Test
    void thePageLayoutIsCheckedOnlyWhenTheContextLayerUsesIt() {
        Condition uses = new MonitoringConfig.UsesPageLayout();
        MockEnvironment on = env().withProperty("securedoc.detection.context-layer.enabled", "true")
                .withProperty("securedoc.detection.context-layer.regions", "docling")
                .withProperty("securedoc.reading.python.url", "http://127.0.0.1:8785");
        assertTrue(matches(uses, on));
        assertTrue(matches(uses, env().withProperty("securedoc.detection.context-layer.enabled", "true")
                .withProperty("securedoc.detection.context-layer.regions", "docling")
                .withProperty("securedoc.detection.context-layer.regions-url", "http://127.0.0.1:8786")),
                "its own address");
        assertFalse(matches(uses, on.withProperty("securedoc.detection.context-layer.enabled", "false")));
        assertFalse(matches(uses, env().withProperty("securedoc.detection.context-layer.enabled", "true")
                .withProperty("securedoc.detection.context-layer.regions", "reader-lines")
                .withProperty("securedoc.reading.python.url", "http://127.0.0.1:8785")));
        assertFalse(matches(uses, env().withProperty("securedoc.detection.context-layer.enabled", "true")
                .withProperty("securedoc.detection.context-layer.regions", "docling")), "no address");
    }

    private static MockEnvironment env() {
        return new MockEnvironment();
    }

    private static boolean matches(Condition condition, MockEnvironment environment) {
        ConditionContext context = Mockito.mock(ConditionContext.class);
        Mockito.when(context.getEnvironment()).thenReturn(environment);
        return condition.matches(context, null);
    }
}
