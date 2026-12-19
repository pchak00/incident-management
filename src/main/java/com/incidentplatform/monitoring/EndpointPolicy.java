package com.incidentplatform.monitoring;

import com.google.common.net.InetAddresses;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class EndpointPolicy {
    private static final Pattern DNS_NAME = Pattern.compile(
            "(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z](?:[a-z0-9-]{0,61}[a-z0-9])?");
    private static final Pattern PATH = Pattern.compile("/[a-zA-Z0-9/._~-]*");

    record Destination(URI uri, boolean internal) {}

    private final Map<URI, Destination> allowed;

    EndpointPolicy(List<String> publicEndpoints, List<String> internalEndpoints) {
        Map<URI, Destination> entries = new HashMap<>();
        publicEndpoints.forEach(url -> add(entries, url, false));
        internalEndpoints.forEach(url -> add(entries, url, true));
        if (entries.isEmpty()) {
            throw new IllegalArgumentException("Enabled monitoring requires at least one approved endpoint.");
        }
        allowed = Map.copyOf(entries);
    }

    Destination destination(String configuredUrl) {
        return allowed.get(canonicalEndpoint(configuredUrl));
    }

    boolean permitsAddresses(Destination destination, InetAddress[] addresses) {
        if (addresses.length == 0) {
            return false;
        }
        for (InetAddress address : addresses) {
            if (!safeAddress(address, destination.internal())) {
                return false;
            }
        }
        return true;
    }

    private static void add(Map<URI, Destination> entries, String value, boolean internal) {
        URI uri = canonicalEndpoint(value);
        Destination existing = entries.putIfAbsent(uri, new Destination(uri, internal));
        if (existing != null && existing.internal() != internal) {
            throw new IllegalArgumentException("An approved endpoint cannot be both public and internal.");
        }
    }

    private static URI canonicalEndpoint(String value) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException ex) {
            throw invalidEndpoint();
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (scheme == null || host == null || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null || uri.getRawQuery() != null) {
            throw invalidEndpoint();
        }
        scheme = scheme.toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        String originalAuthority = host + (port == -1 ? "" : ":" + port);
        if (!(scheme.equals("http") || scheme.equals("https")) || port == 0 || port > 65535
                || !originalAuthority.equals(uri.getRawAuthority())) {
            throw invalidEndpoint();
        }

        String path = uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        if (!PATH.matcher(path).matches() || path.contains("//")
                || Arrays.stream(path.split("/")).anyMatch(part -> part.equals(".") || part.equals(".."))) {
            throw invalidEndpoint();
        }

        String canonicalHost = canonicalHost(host);
        int defaultPort = scheme.equals("https") ? 443 : 80;
        return URI.create(scheme + "://" + canonicalHost
                + (port == -1 || port == defaultPort ? "" : ":" + port) + path);
    }

    private static String canonicalHost(String host) {
        if (InetAddresses.isUriInetAddress(host)) {
            InetAddress literal = InetAddresses.forUriString(host);
            if (host.startsWith("[") && !(literal instanceof Inet6Address)) {
                throw invalidEndpoint();
            }
            return InetAddresses.toUriString(literal);
        }
        String name = host.toLowerCase(Locale.ROOT);
        if (name.equals("localhost") || (name.length() <= 253 && DNS_NAME.matcher(name).matches())) {
            return name;
        }
        throw invalidEndpoint();
    }

    private static boolean safeAddress(InetAddress address, boolean internal) {
        if (address.isAnyLocalAddress() || address.isLinkLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        int first = Byte.toUnsignedInt(bytes[0]);
        int second = Byte.toUnsignedInt(bytes[1]);
        if (bytes.length == 4) {
            if ((first == 100 && second >= 64 && second <= 127) || (first == 192 && second == 0)
                    || first == 0 || first >= 224 || (first == 198 && (second == 18 || second == 19))) {
                return false;
            }
            return !address.isLoopbackAddress() && !address.isSiteLocalAddress() || internal;
        }
        if (address.isLoopbackAddress()) {
            return internal;
        }
        if ((first & 0xfe) == 0xfc) {
            // Even an internal entry must not target the IPv6 instance metadata address.
            return internal && !address.equals(InetAddresses.forString("fd00:ec2::254"));
        }
        // Permit global IPv6 unicast, except transition ranges that embed IPv4 destinations.
        return (first & 0xe0) == 0x20 && !(first == 0x20 && second == 0x02)
                && !(first == 0x20 && second == 0x01 && Byte.toUnsignedInt(bytes[2]) < 2);
    }

    private static IllegalArgumentException invalidEndpoint() {
        return new IllegalArgumentException("Monitoring endpoint is not a supported HTTP or HTTPS URL.");
    }
}
