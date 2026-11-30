package com.securedoc.platform.api.security;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Hardening: endpoints deny by default. Every API endpoint has a rule: a capability, or it is marked and listed as open. */
class EveryEndpointHasARuleTest {

    static final String API = "/api/v1";

    @Test
    void everyApiEndpointHasACapabilityOrIsListedAsOpen() throws Exception {
        List<String> without = new ArrayList<>();
        List<String> open = new ArrayList<>();
        int endpoints = 0;
        for (Method method : apiMethods()) {
            endpoints++;
            if (method.isAnnotationPresent(OpenEndpoint.class)) {
                open.add(name(method));
            } else if (!method.isAnnotationPresent(RequireCapability.class)) {
                // A role mark alone is not a rule: nothing enforces it on its own.
                without.add(name(method));
            }
        }
        assertTrue(endpoints > 100, "the walk found the endpoints: " + endpoints);
        assertEquals(List.of(), without, "API endpoints without a rule");
        assertEquals(OpenEndpoint.LISTED, open.stream().sorted().toList(), "the open endpoints are the listed ones");
    }

    /**
     * Task 0145 (REGISTER LV-012): every handler of the application, wherever it is mapped, is under {@value #API},
     * so the rule above covers all of them. A handler anywhere else would need its own decision here (and is refused
     * without sign-in by the deny-by-default chain, {@code OidcFilterChainTest}).
     */
    @Test
    void everyHandlerIsUnderTheApi() throws Exception {
        List<String> outside = new ArrayList<>();
        int handlers = 0;
        for (Mapped mapped : handlers()) {
            handlers++;
            for (String path : mapped.paths()) if (!path.startsWith(API)) outside.add(name(mapped.method()) + " " + path);
        }
        assertTrue(handlers > 100, "the walk found the handlers: " + handlers);
        assertEquals(List.of(), outside, "handlers outside " + API);
    }

    record Mapped(Method method, List<String> paths) {}

    /** Every handler method of the application's controllers mapped under {@value #API}. */
    static List<Method> apiMethods() throws ClassNotFoundException {
        List<Method> methods = new ArrayList<>();
        for (Mapped mapped : handlers()) {
            if (mapped.paths().stream().anyMatch(path -> path.startsWith(API))) methods.add(mapped.method());
        }
        return methods;
    }

    /** Every handler method of the application's controllers, with its full paths. */
    static List<Mapped> handlers() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
        List<Mapped> methods = new ArrayList<>();
        for (var candidate : scanner.findCandidateComponents("com.securedoc.platform")) {
            Class<?> type = Class.forName(candidate.getBeanClassName());
            // The application's controllers only, not the small ones tests make for themselves.
            if (type.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")) continue;
            RequestMapping onType = AnnotatedElementUtils.findMergedAnnotation(type, RequestMapping.class);
            String[] prefixes = onType == null || onType.path().length == 0 ? new String[]{""} : onType.path();
            for (Method method : type.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping == null) continue;
                String[] paths = mapping.path().length == 0 ? new String[]{""} : mapping.path();
                List<String> full = new ArrayList<>();
                for (String prefix : prefixes) for (String path : paths) full.add(prefix + path);
                methods.add(new Mapped(method, full));
            }
        }
        return methods;
    }

    static String name(Method method) {
        return method.getDeclaringClass().getSimpleName() + "." + method.getName();
    }
}
