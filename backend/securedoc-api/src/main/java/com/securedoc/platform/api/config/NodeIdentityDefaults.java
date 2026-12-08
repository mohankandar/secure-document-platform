package com.securedoc.platform.api.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.InetAddress;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Task 0273: every server of a cluster has its own name. When {@code securedoc.logging.node-id}
 * ({@code SECUREDOC_NODE_ID}) is not set (or is the old placeholder {@code unknown}), it is made from the host name and
 * the port ({@code host-8080}), so three servers on one machine differ by their port. The watched folder's
 * {@code securedoc.platform-admin.watched-folder-node-id} takes the same name unless it is set itself. A value that is
 * set is never changed. The name is used in log lines, the work folder, leases and per-server notices (whose
 * conditions are told apart by it: with one shared name a healthy server cleared another server's condition).
 */
public final class NodeIdentityDefaults implements EnvironmentPostProcessor, Ordered {
    static final String NODE_ID = "securedoc.logging.node-id";
    static final String WATCHED_FOLDER_NODE_ID = "securedoc.platform-admin.watched-folder-node-id";
    static final String PLACEHOLDER = "unknown";
    private static final int MAX = 64;

    private final Supplier<String> hostName;

    public NodeIdentityDefaults() {
        this(NodeIdentityDefaults::localHostName);
    }

    NodeIdentityDefaults(Supplier<String> hostName) {
        this.hostName = hostName;
    }

    @Override
    public int getOrder() {
        // Before the logging system starts, so the log lines carry the name too.
        return Ordered.LOWEST_PRECEDENCE - 10;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> decided = new HashMap<>();
        String node = environment.getProperty(NODE_ID);
        if (unset(node)) {
            node = derived(hostName.get(), environment.getProperty("server.port", "8080"));
            decided.put(NODE_ID, node);
        }
        if (blank(environment.getProperty(WATCHED_FOLDER_NODE_ID))) decided.put(WATCHED_FOLDER_NODE_ID, node.trim());
        if (!decided.isEmpty()) environment.getPropertySources().addFirst(new MapPropertySource("lexavault-node-identity", decided));
    }

    /** host-port, letters, digits, dot, dash and underscore only, at most 64 characters, starting with a letter or digit. */
    static String derived(String host, String port) {
        String h = host == null ? "" : host.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-")
                .replaceAll("^[^a-z0-9]+", "");
        String p = port == null ? "" : port.trim().replaceAll("[^0-9]", "");
        if (h.isEmpty()) h = "server";
        String suffix = p.isEmpty() ? "" : "-" + p;
        if (h.length() + suffix.length() > MAX) h = h.substring(0, MAX - suffix.length());
        return h + suffix;
    }

    static boolean unset(String value) {
        return blank(value) || PLACEHOLDER.equalsIgnoreCase(value.trim());
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String localHostName() {
        String named = System.getenv("COMPUTERNAME");
        if (blank(named)) named = System.getenv("HOSTNAME");
        if (!blank(named)) return named;
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception unknown) {
            return "server";
        }
    }
}
