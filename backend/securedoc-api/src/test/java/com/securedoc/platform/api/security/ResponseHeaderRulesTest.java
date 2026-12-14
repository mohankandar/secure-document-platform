package com.securedoc.platform.api.security;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.cors.CorsConfigurationSource;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hardening (task 0051): every answer of the API carries the browser protections (no sniffing, no framing, no referrer, a
 * content policy, HSTS on https), in both sign-in modes and also on a refusal; browser calls are taken from the listed
 * origin only and never with credentials; and LexaVault sets no cookie and keeps no session.
 */
class ResponseHeaderRulesTest {
    private static final String LISTED = "https://lexavault.example";

    @Configuration
    @EnableWebSecurity
    static class Oidc {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> {
                if (!"good".equals(token)) throw new BadJwtException("bad");
                return new Jwt(token, Instant.now(), Instant.now().plusSeconds(60), Map.of("alg", "RS256"), Map.of("sub", "p"));
            };
        }

        @Bean
        CorsConfigurationSource corsConfigurationSource() {
            SecurityProperties properties = new SecurityProperties();
            properties.getCors().setAllowedOrigins(LISTED);
            return new SecurityConfig().corsConfigurationSource(properties);
        }

        @Bean
        SecurityFilterChain chain(HttpSecurity http) throws Exception {
            return new SecurityConfig().oidcSecurityFilterChain(http, JsonMapper.builderWithJackson2Defaults().build());
        }
    }

    @Configuration
    @EnableWebSecurity
    static class Local {
        @Bean
        CorsConfigurationSource corsConfigurationSource() {
            SecurityProperties properties = new SecurityProperties();
            properties.setMode(SecurityMode.LOCAL);
            properties.getCors().setAllowedOrigins(LISTED);
            return new SecurityConfig().corsConfigurationSource(properties);
        }

        @Bean
        SecurityFilterChain chain(HttpSecurity http) throws Exception {
            return new SecurityConfig().localSecurityFilterChain(http);
        }
    }

    @Test
    void everyAnswerCarriesTheBrowserProtectionsInBothModes() throws Exception {
        for (Class<?> mode : List.of(Oidc.class, Local.class)) {
            try (var context = context(mode)) {
                MockHttpServletRequest call = get("/api/v1/packages");
                call.addHeader("Authorization", "Bearer good");
                call.setSecure(true);
                assertProtections(run(context, call), mode.getSimpleName() + " answer", true);
            }
        }
        try (var context = context(Oidc.class)) {
            MockHttpServletResponse refused = run(context, get("/api/v1/packages"));
            assertEquals(401, refused.getStatus());
            assertProtections(refused, "refusal", false);
            MockHttpServletRequest badToken = get("/api/v1/packages");
            badToken.addHeader("Authorization", "Bearer bad");
            assertProtections(run(context, badToken), "refused token", false);
        }
    }

    @Test
    void browserCallsComeFromTheListedOriginOnlyAndNeverWithCredentials() throws Exception {
        try (var context = context(Oidc.class)) {
            MockHttpServletResponse listed = run(context, preflight(LISTED, "authorization,content-type"));
            assertEquals(LISTED, listed.getHeader("Access-Control-Allow-Origin"));
            assertNotEquals("true", listed.getHeader("Access-Control-Allow-Credentials"));

            MockHttpServletResponse other = run(context, preflight("https://other.example", "authorization"));
            assertEquals(403, other.getStatus());
            assertNull(other.getHeader("Access-Control-Allow-Origin"));

            // With sign-in, the development start's identity headers are not taken from a browser.
            MockHttpServletResponse identity = run(context, preflight(LISTED, "x-actor-roles"));
            assertEquals(403, identity.getStatus());
            assertNull(identity.getHeader("Access-Control-Allow-Origin"));

            MockHttpServletRequest simple = get("/api/v1/packages");
            simple.addHeader("Origin", "https://other.example");
            simple.addHeader("Authorization", "Bearer good");
            assertNull(run(context, simple).getHeader("Access-Control-Allow-Origin"));
        }
    }

    @Test
    void noCookieIsSetAndNoSessionIsKept() throws Exception {
        for (Class<?> mode : List.of(Oidc.class, Local.class)) {
            try (var context = context(mode)) {
                for (String token : new String[] {"good", "bad", null}) {
                    MockHttpServletRequest call = get("/api/v1/me");
                    if (token != null) call.addHeader("Authorization", "Bearer " + token);
                    MockHttpServletResponse answer = run(context, call);
                    assertTrue(answer.getHeaders("Set-Cookie").isEmpty(), mode.getSimpleName() + " set a cookie");
                    assertEquals(0, answer.getCookies().length);
                    assertNull(call.getSession(false), mode.getSimpleName() + " kept a session");
                }
            }
        }
    }

    private static void assertProtections(MockHttpServletResponse answer, String what, boolean https) {
        assertEquals("nosniff", answer.getHeader("X-Content-Type-Options"), what);
        assertEquals("DENY", answer.getHeader("X-Frame-Options"), what);
        assertEquals("no-referrer", answer.getHeader("Referrer-Policy"), what);
        String policy = answer.getHeader("Content-Security-Policy");
        assertTrue(policy != null && policy.contains("frame-ancestors 'none'") && policy.contains("object-src 'none'")
                && policy.contains("default-src 'self'"), what + ": " + policy);
        if (https) {
            String hsts = answer.getHeader("Strict-Transport-Security");
            assertTrue(hsts != null && hsts.contains("max-age=31536000") && hsts.contains("includeSubDomains"), what + ": " + hsts);
        }
    }

    private static AnnotationConfigWebApplicationContext context(Class<?> mode) {
        AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(mode);
        context.refresh();
        return context;
    }

    private static MockHttpServletResponse run(AnnotationConfigWebApplicationContext context, MockHttpServletRequest request)
            throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        context.getBean(FilterChainProxy.class).doFilter(request, response, new MockFilterChain());
        return response;
    }

    private static MockHttpServletRequest get(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setServletPath(path);
        return request;
    }

    private static MockHttpServletRequest preflight(String origin, String headers) {
        MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", "/api/v1/packages");
        request.setServletPath("/api/v1/packages");
        request.addHeader("Origin", origin);
        request.addHeader("Access-Control-Request-Method", "POST");
        request.addHeader("Access-Control-Request-Headers", headers);
        return request;
    }
}
