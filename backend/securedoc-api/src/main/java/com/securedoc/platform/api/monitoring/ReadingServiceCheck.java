package com.securedoc.platform.api.monitoring;

import com.documentplatform.monitoring.DependencyCheck;
import com.documentplatform.monitoring.MonitoringCode;
import com.documentplatform.monitoring.Verdict;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;

/**
 * Task 0263 (owner 6 Dec 18:13, 18:14): the reading service ({@code securedoc.reading.engine=PYTHON}), asked for its
 * health ({@code GET /v1/health}: 200 with contract 1). Down when it does not answer so; it is never required at start:
 * the app runs without it and reads every page the standard way, so DOWN is a warning, the Support status shows it and
 * the "Python reader down" condition tells IT. No page is sent.
 *
 * <p>Task 0330 (a): the same service as the page layout reader ({@link #layout}): its health must also say
 * {@code "regions":"docling"}, the layout the context layer was set to use.
 */
public final class ReadingServiceCheck implements DependencyCheck {

    public static final String NAME = "service-reading";
    /** Task 0330 (a): the reading service as the page layout reader ({@code securedoc.detection.context-layer.regions}). */
    public static final String LAYOUT_NAME = "service-page-layout";
    private static final String LAYOUT_REGIONS = "docling";
    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final String CONTRACT = "1";

    private final String name;
    private final String regions;
    private final URI health;
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(TIMEOUT).version(HttpClient.Version.HTTP_1_1).build();

    /** @param serviceUrl the reading service's address ({@code securedoc.reading.python.url}) */
    public ReadingServiceCheck(String serviceUrl) {
        this(NAME, serviceUrl, null);
    }

    /** Task 0330 (a): the page layout reader at this address: working only when its health names the docling layout. */
    public static ReadingServiceCheck layout(String serviceUrl) {
        return new ReadingServiceCheck(LAYOUT_NAME, serviceUrl, LAYOUT_REGIONS);
    }

    private ReadingServiceCheck(String name, String serviceUrl, String regions) {
        this.name = name;
        this.regions = regions;
        this.health = URI.create(serviceUrl.strip().replaceAll("/+$", "") + "/v1/health");
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String group() {
        return "services";
    }

    @Override
    public boolean requiredAtStartup() {
        return false;
    }

    @Override
    public Duration timeout() {
        return TIMEOUT.plusSeconds(2);
    }

    @Override
    public Verdict check() {
        Map<String, String> where = Map.of("service", "reading-service", "address", shown(health),
                "timeout", TIMEOUT.toSeconds() + " s");
        if (health.getHost() == null || !"http".equalsIgnoreCase(health.getScheme())
                && !"https".equalsIgnoreCase(health.getScheme())) {
            return Verdict.down(MonitoringCode.MON_HTTP_ADDRESS_INVALID, where);
        }
        try {
            HttpResponse<String> answer = http.send(HttpRequest.newBuilder(health).timeout(TIMEOUT).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            JsonNode said = said(answer.body());
            boolean expected = answer.statusCode() == 200 && CONTRACT.equals(said.path("contract").asString(""))
                    && (regions == null || regions.equals(said.path("regions").asString("")));
            if (!expected) {
                return Verdict.down(MonitoringCode.MON_HTTP_UNEXPECTED_ANSWER, Map.of("service", "reading-service",
                        "address", shown(health), "status", String.valueOf(answer.statusCode()),
                        "expected", "200, contract " + CONTRACT + (regions == null ? "" : ", regions " + regions)));
            }
            return Verdict.working();
        } catch (HttpTimeoutException e) {
            return Verdict.down(MonitoringCode.MON_HTTP_TIMEOUT, where);
        } catch (IOException e) {
            return Verdict.down(MonitoringCode.MON_HTTP_UNREACHABLE, where);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Verdict.down(MonitoringCode.MON_HTTP_TIMEOUT, where);
        }
    }

    private static JsonNode said(String body) {
        try {
            return JsonMapper.builderWithJackson2Defaults().build().readTree(body);
        } catch (RuntimeException notJson) {
            return MissingNode.getInstance();
        }
    }

    /** The address as the model server's check shows one: scheme, host and port only. */
    private static String shown(URI address) {
        return ModelServerCheck.shown(address);
    }
}
