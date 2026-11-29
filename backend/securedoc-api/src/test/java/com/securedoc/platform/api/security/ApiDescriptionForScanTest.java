package com.securedoc.platform.api.security;

import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hardening (task 0051): an API description (OpenAPI 3) of every API endpoint, read from the controllers, for the web scan
 * in CI (ZAP's API scan; LexaVault publishes no description of its own). Written to the file that
 * {@code LEXAVAULT_API_DESCRIPTION_OUT} names; without it the test only checks that the description can be made.
 */
class ApiDescriptionForScanTest {
    private static final Pattern VARIABLE = Pattern.compile("\\{([^}:]+)(:[^}]*)?}");

    @Test
    void everyApiEndpointIsInTheDescription() throws Exception {
        JsonMapper json = JsonMapper.builder().build();
        ObjectNode description = json.createObjectNode();
        description.put("openapi", "3.0.3");
        description.putObject("info").put("title", "LexaVault API (for the web scan)").put("version", "1");
        String server = System.getenv().getOrDefault("LEXAVAULT_API_DESCRIPTION_SERVER", "http://localhost:8080");
        description.putArray("servers").addObject().put("url", server);
        ObjectNode paths = description.putObject("paths");
        Map<String, ObjectNode> byPath = new TreeMap<>();
        int operations = 0;
        for (Method method : EveryEndpointHasARuleTest.apiMethods()) {
            RequestMapping onType = AnnotatedElementUtils.findMergedAnnotation(method.getDeclaringClass(), RequestMapping.class);
            RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
            String[] prefixes = onType == null || onType.path().length == 0 ? new String[]{""} : onType.path();
            String[] ends = mapping.path().length == 0 ? new String[]{""} : mapping.path();
            RequestMethod[] verbs = mapping.method().length == 0 ? new RequestMethod[]{RequestMethod.GET} : mapping.method();
            for (String prefix : prefixes) {
                for (String end : ends) {
                    String full = prefix + end;
                    if (!full.startsWith(EveryEndpointHasARuleTest.API)) continue;
                    String path = VARIABLE.matcher(full).replaceAll("{$1}");
                    ObjectNode item = byPath.computeIfAbsent(path, p -> json.createObjectNode());
                    for (RequestMethod verb : verbs) {
                        if (verb == RequestMethod.OPTIONS || verb == RequestMethod.HEAD || verb == RequestMethod.TRACE) continue;
                        ObjectNode operation = item.putObject(verb.name().toLowerCase());
                        operation.put("operationId", EveryEndpointHasARuleTest.name(method) + "_" + verb.name().toLowerCase());
                        ArrayNode parameters = operation.putArray("parameters");
                        Matcher variables = VARIABLE.matcher(path);
                        while (variables.find()) {
                            parameters.addObject().put("name", variables.group(1)).put("in", "path").put("required", true)
                                    .putObject("schema").put("type", "string").put("example", "00000000-0000-0000-0000-000000000051");
                        }
                        if (verb != RequestMethod.GET && verb != RequestMethod.DELETE) {
                            operation.putObject("requestBody").putObject("content").putObject("application/json")
                                    .putObject("schema").put("type", "object");
                        }
                        operation.putObject("responses").putObject("default").put("description", "any");
                        operations++;
                    }
                }
            }
        }
        byPath.forEach(paths::set);
        assertTrue(operations > 150, "operations: " + operations);
        String out = System.getenv("LEXAVAULT_API_DESCRIPTION_OUT");
        if (out != null && !out.isBlank()) Files.writeString(Path.of(out), json.writerWithDefaultPrettyPrinter().writeValueAsString(description));
    }
}
