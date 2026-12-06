package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.WordLabellerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Task 0259 (shadow mode): asks the reading service's labeller ({@code POST /v1/label}, contract 1) for one page's word
 * tags. Any answer that is not one well-formed label per word is {@link WordLabellerPort.Unavailable} with a reason code
 * (fail closed). Nothing about the page is logged here.
 */
public class ReadingServiceLabellerClient implements WordLabellerPort {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern ERROR_CODE = Pattern.compile("[A-Z_]{1,40}");
    private static final Pattern TAG = Pattern.compile("O|[BI]-[A-Z_]{1,20}-(VALUE|LABEL)");

    private final URI endpoint;
    private final HttpClient http;
    private final Duration answerTimeout;

    public ReadingServiceLabellerClient(String url, Duration connectTimeout, Duration answerTimeout) {
        if (url == null || url.isBlank()) throw new IllegalArgumentException("The labeller's URL is not set");
        this.endpoint = URI.create(url.strip().replaceAll("/+$", "") + "/v1/label");
        this.http = HttpClient.newBuilder().connectTimeout(connectTimeout).version(HttpClient.Version.HTTP_1_1).build();
        this.answerTimeout = answerTimeout;
    }

    @Override
    public Labels label(List<Word> words) throws Unavailable {
        ObjectNode request = JSON.createObjectNode();
        ArrayNode list = request.putArray("words");
        for (Word w : words) {
            list.addObject().put("text", w.text()).put("left", w.left()).put("top", w.top()).put("width", w.width())
                    .put("height", w.height()).put("confidence", w.confidence());
        }
        HttpRequest http = HttpRequest.newBuilder(endpoint)
                .timeout(answerTimeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(request)))
                .build();
        HttpResponse<byte[]> response;
        try {
            response = this.http.send(http, HttpResponse.BodyHandlers.ofByteArray());
        } catch (HttpConnectTimeoutException e) {
            throw new Unavailable("CONNECT_TIMEOUT");
        } catch (HttpTimeoutException e) {
            throw new Unavailable("TIMEOUT");
        } catch (IOException e) {
            throw new Unavailable("CONNECT_FAILED");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable("INTERRUPTED");
        }
        JsonNode body;
        try {
            body = JSON.readTree(response.body());
        } catch (RuntimeException e) {
            body = null;
        }
        if (response.statusCode() != 200) {
            String code = body == null ? "" : body.path("error").asString("");
            throw new Unavailable("HTTP_" + response.statusCode() + (ERROR_CODE.matcher(code).matches() ? "_" + code : ""));
        }
        if (body == null || !body.isObject()) throw new Unavailable("BAD_ANSWER");
        if (!ReadingServiceClient.CONTRACT.equals(body.path("contract").asString(""))) throw new Unavailable("OTHER_CONTRACT");
        JsonNode labels = body.path("labels");
        if (!labels.isArray() || labels.size() != words.size()) throw new Unavailable("BAD_ANSWER");
        List<Label> out = new ArrayList<>(labels.size());
        for (JsonNode l : labels) {
            String tag = l.path("tag").asString("");
            JsonNode p = l.path("p");
            if (!TAG.matcher(tag).matches() || !p.isNumber() || !(p.asDouble() >= 0 && p.asDouble() <= 1)) {
                throw new Unavailable("BAD_ANSWER");
            }
            out.add(new Label(tag, p.asDouble()));
        }
        return new Labels(body.path("labeller").asString(""), out);
    }
}
