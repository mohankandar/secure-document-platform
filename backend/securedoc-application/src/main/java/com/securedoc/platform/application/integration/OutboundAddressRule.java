package com.securedoc.platform.application.integration;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Task 0110 (hardening: outbound addresses limited). A source or destination address must be https and reach only
 * public addresses. A host the IT Administrator names in the connection's allow-list may also be internal (on-premises
 * systems); it is allowed by name only, never by a written address. Meant to be checked on save and again at connect
 * time, after the name is resolved.
 *
 * <p>Task 0145 (REGISTER LV-004): the allow-list no longer skips the checks. The name is always resolved, and cloud
 * metadata and link-local addresses are refused for every host, listed or not. https stays required for a listed host
 * too, unless IT wrote the entry as {@code http://host}: its explicit choice of plain http for that host.
 */
public final class OutboundAddressRule {

    public enum Refusal { INVALID, NOT_HTTPS, INTERNAL_ADDRESS, NOT_RESOLVED, METADATA_ADDRESS }

    /** The words for a refusal; names no address. */
    public static String message(Refusal refusal) {
        return switch (refusal) {
            case INVALID -> "not a valid https address";
            case NOT_HTTPS -> "must use https, or its host must be in the allowed hosts as http://host (plain http allowed)";
            case INTERNAL_ADDRESS -> "reaches an internal address; add its host name to the allowed hosts to use it";
            case NOT_RESOLVED -> "its host name could not be found";
            case METADATA_ADDRESS -> "reaches a cloud metadata or link-local address, which is never allowed";
        };
    }

    /** Resolves a host to its addresses; the default asks the system resolver each time. */
    @FunctionalInterface
    public interface Resolver {
        List<InetAddress> resolve(String host) throws UnknownHostException;
    }

    public static final Resolver SYSTEM = host -> List.of(InetAddress.getAllByName(host));

    private OutboundAddressRule() {
    }

    public static Optional<Refusal> check(String endpoint, Collection<String> allowedHosts) {
        return check(endpoint, allowedHosts, SYSTEM);
    }

    public static Optional<Refusal> check(String endpoint, Collection<String> allowedHosts, Resolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        URI uri;
        try {
            uri = URI.create(endpoint == null ? "" : endpoint.trim());
        } catch (IllegalArgumentException e) {
            return Optional.of(Refusal.INVALID);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost();
        if (host == null || host.isBlank() || uri.getUserInfo() != null
                || !("https".equals(scheme) || "http".equals(scheme))) {
            return Optional.of(Refusal.INVALID);
        }
        host = host.replace("[", "").replace("]", "").toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        boolean allowListed = !isAddressLiteral(host) && normalized(allowedHosts).contains(host);
        boolean plainHttpAllowed = !isAddressLiteral(host) && plainHttpHosts(allowedHosts).contains(host);
        if (!"https".equals(scheme) && !plainHttpAllowed) return Optional.of(Refusal.NOT_HTTPS);
        List<InetAddress> addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (UnknownHostException e) {
            return Optional.of(Refusal.NOT_RESOLVED);
        }
        if (addresses == null || addresses.isEmpty()) return Optional.of(Refusal.NOT_RESOLVED);
        for (InetAddress address : addresses) {
            if (metadata(address)) return Optional.of(Refusal.METADATA_ADDRESS);
        }
        if (!allowListed) {
            for (InetAddress address : addresses) {
                if (internal(address)) return Optional.of(Refusal.INTERNAL_ADDRESS);
            }
        }
        return Optional.empty();
    }

    /** Task 0145: the hosts written as {@code http://host}: plain http allowed for them (IT's explicit choice). */
    public static Set<String> plainHttpHosts(Collection<String> allowedHosts) {
        if (allowedHosts == null) return Set.of();
        return allowedHosts.stream().filter(Objects::nonNull).map(h -> h.trim().toLowerCase(Locale.ROOT))
                .filter(h -> h.startsWith(HTTP_PREFIX)).map(h -> h.substring(HTTP_PREFIX.length()))
                .map(h -> h.endsWith(".") ? h.substring(0, h.length() - 1) : h)
                .filter(h -> !h.isEmpty() && !isAddressLiteral(h)).collect(Collectors.toUnmodifiableSet());
    }

    /** The prefix of an allow-list entry that allows plain http for its host. */
    public static final String HTTP_PREFIX = "http://";

    /**
     * Task 0145: cloud metadata and link-local addresses, never reachable whatever the allow-list says: IPv4 169.254/16
     * (169.254.169.254 included), IPv6 fe80::/10, the IPv6 metadata address fd00:ec2::254 and 100.100.100.200.
     */
    static boolean metadata(InetAddress address) {
        if (address.isLinkLocalAddress()) return true;
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            return (first == 169 && second == 254)
                    || (first == 100 && second == 100 && (b[2] & 0xff) == 100 && (b[3] & 0xff) == 200);
        }
        byte[] ec2 = {(byte) 0xfd, 0x00, 0x0e, (byte) 0xc2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x02, 0x54};
        return java.util.Arrays.equals(b, ec2);
    }

    /** Names in an allow-list, trimmed and lower case; written addresses are left out (allowed by name only). */
    public static Set<String> normalized(Collection<String> allowedHosts) {
        if (allowedHosts == null) return Set.of();
        return allowedHosts.stream().filter(Objects::nonNull).map(h -> h.trim().toLowerCase(Locale.ROOT))
                .map(h -> h.startsWith(HTTP_PREFIX) ? h.substring(HTTP_PREFIX.length()) : h)
                .map(h -> h.endsWith(".") ? h.substring(0, h.length() - 1) : h)
                .filter(h -> !h.isEmpty() && !isAddressLiteral(h)).collect(Collectors.toUnmodifiableSet());
    }

    /** Loopback, link-local (cloud metadata included), private, shared, unique-local, unspecified or multicast. */
    static boolean internal(InetAddress address) {
        if (address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isAnyLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            return first == 0 || (first == 100 && second >= 64 && second <= 127) // shared (carrier) range
                    || (first == 192 && second == 0 && (b[2] & 0xff) == 0) || first >= 240;
        }
        return (b[0] & 0xfe) == 0xfc; // IPv6 unique-local
    }

    private static boolean isAddressLiteral(String host) {
        return host.contains(":") || host.matches("[0-9.]+") || host.matches("(?i)0x[0-9a-f.x]+");
    }
}
