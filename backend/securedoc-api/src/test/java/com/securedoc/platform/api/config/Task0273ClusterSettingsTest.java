package com.securedoc.platform.api.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Task 0273: the cluster defaults of an installed server, read from application.yml as it ships. */
class Task0273ClusterSettingsTest {

    private static String value(String key) throws IOException {
        List<PropertySource<?>> documents = new YamlPropertySourceLoader().load("application.yml",
                new ClassPathResource("application.yml"));
        Object found = documents.getFirst().getProperty(key);
        return found == null ? null : found.toString();
    }

    @Test
    void theServerNameIsEmptyUnlessSetSoTheStartMakesOne() throws IOException {
        assertEquals("${SECUREDOC_NODE_ID:}", value("securedoc.logging.node-id"));
        assertEquals("${SECUREDOC_WATCHED_FOLDER_NODE_ID:}", value("securedoc.platform-admin.watched-folder-node-id"));
    }

    @Test
    void watchedFolderCoordinationAndRunOnceAreOnUnlessTurnedOff() throws IOException {
        assertEquals("${SECUREDOC_WATCHED_FOLDER_COORDINATION_ENABLED:true}",
                value("securedoc.platform-admin.watched-folder-coordination-enabled"));
        assertEquals("${SECUREDOC_CLUSTER_RUN_ONCE:true}", value("securedoc.cluster.run-once"));
    }

    @Test
    void aLoadBalancerHasAReadinessAddressOpenWithoutSignIn() throws IOException {
        assertEquals("true", value("management.endpoint.health.probes.enabled"));
        assertEquals("never", value("management.endpoint.health.show-details"));
        // Open without sign-in: Task0273ReadinessAddressTest (security).
    }
}
