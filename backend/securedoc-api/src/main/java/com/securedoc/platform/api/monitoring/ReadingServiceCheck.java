package com.securedoc.platform.api.monitoring;

import com.documentplatform.monitoring.DependencyCheck;
import com.documentplatform.monitoring.MonitoringCode;
import com.documentplatform.monitoring.Verdict;
import tools.jackson.databind.json.JsonMapper;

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
 * the "Python reader down" condition tells IT. No page is sent. Task C1 (design chat 11 Dec 19:48): with an expected
 * engine ({@code securedoc.reading.python.engine}), a service that answers with another engine is down too
 * ({@code MON_HTTP_UNEXPECTED_ANSWER}, expected "engine doctr"): the cases wait as for a stopped service, and IT is told.
 */
public final class ReadingServiceCheck implements DependencyCheck {

    public static final String NAME = "service-reading";
    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final String CONTRACT = "1";

    private final URI health;
    /** Task C1: the engine the health answer must name, or null (not checked). */
    private final String expectedEngine;
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(TIMEOUT).version(HttpClient.Version.HTTP_1_1).build();

    /** @param serviceUrl the reading service's address ({@code securedoc.reading.python.url}) */
    public ReadingServiceCheck(String serviceUrl) {
        this(serviceUrl, null);
    }

    /** Task C1: {@code expectedEngine}, the engine the service must run (blank: not checked). */
    public ReadingServiceCheck(String serviceUrl, String expectedEngine) {
        this.health = URI.create(serviceUrl.strip().replaceAll("/+$", "") + "/v1/health");
        this.expectedEngine = expectedEngine == null || expectedEngine.isBlank() ? null : expectedEngine.strip();
    }

    /**
     * Task C1: the engine the service names in its health answer now (plain characters, at most 60), or null when it
     * does not answer 200 with contract 1. Used once at start: a service already up with another engine stops it.
     */
    public String answeredEngine() {
        try {
            HttpResponse<String> answer = http.send(HttpRequest.newBuilder(health).timeout(TIMEOUT).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (answer.statusCode() != 200 || !CONTRACT.equals(contract(answer.body()))) return null;
            String engine = field(answer.body(), "engine").replaceAll("[^A-Za-z0-9 ._+\\-]", "");
            return engine.length() > 60 ? engine.substring(0, 60) : engine;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    @Override
    public String name() {
        return NAME;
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
            if (answer.statusCode() != 200 || !CONTRACT.equals(contract(answer.body()))) {
                return Verdict.down(MonitoringCode.MON_HTTP_UNEXPECTED_ANSWER, Map.of("service", "reading-service",
                        "address", shown(health), "status", String.valueOf(answer.statusCode()),
                        "expected", "200, contract " + CONTRACT));
            }
            if (expectedEngine != null && !com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceClient.sameEngine(
                    expectedEngine, field(answer.body(), "engine"))) {
                return Verdict.down(MonitoringCode.MON_HTTP_UNEXPECTED_ANSWER, Map.of("service", "reading-service",
                        "address", shown(health), "status", String.valueOf(answer.statusCode()),
                        "expected", "engine " + expectedEngine));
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

    private static String contract(String body) {
        return field(body, "contract");
    }

    /** One text field of the health answer, or "" when there is none or the answer is not JSON. */
    private static String field(String body, String name) {
        try {
            return JsonMapper.builderWithJackson2Defaults().build().readTree(body).path(name).asString("");
        } catch (RuntimeException notJson) {
            return "";
        }
    }

    /** The address as the model server's check shows one: scheme, host and port only. */
    private static String shown(URI address) {
        return ModelServerCheck.shown(address);
    }
}
