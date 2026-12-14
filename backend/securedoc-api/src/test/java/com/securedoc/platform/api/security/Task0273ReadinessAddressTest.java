package com.securedoc.platform.api.security;

import org.junit.jupiter.api.Test;
import org.springframework.util.AntPathMatcher;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0273: a load balancer asks the readiness and liveness addresses without signing in; nothing else is opened. */
class Task0273ReadinessAddressTest {
    private final AntPathMatcher paths = new AntPathMatcher();

    private boolean open(String address) {
        return SecurityConfig.PUBLIC_PATHS.stream().anyMatch(p -> paths.match(p, address));
    }

    @Test
    void readinessAndLivenessAreOpen() {
        for (String address : List.of("/actuator/health/readiness", "/actuator/health/liveness", "/actuator/health")) {
            assertTrue(open(address), address);
        }
    }

    @Test
    void theRestOfTheActuatorAndTheApiStayClosed() {
        for (String address : List.of("/actuator/info", "/actuator/env", "/api/v1/platform/health")) {
            assertFalse(open(address), address);
        }
    }
}
