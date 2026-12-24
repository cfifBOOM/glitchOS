package app.contouros.home;

import java.util.Locale;

/**
 * Pure host-testable parser for VPN proxy URIs (SOCKS5 / HTTP CONNECT / local proxy core)
 * and stalled direct-internet connection heuristic.
 */
final class VpnPolicy {
    static final String PROTO_SOCKS5 = "socks5";
    static final String PROTO_HTTP = "http";

    static final class Profile {
        final String name;
        final String protocol;
        final String host;
        final int port;
        final String username;
        final String password;

        Profile(String name, String protocol, String host, int port, String username, String password) {
            this.name = (name == null || name.trim().isEmpty()) ? (host + ":" + port) : name.trim();
            this.protocol = PROTO_HTTP.equalsIgnoreCase(protocol) ? PROTO_HTTP : PROTO_SOCKS5;
            this.host = host == null ? "" : host.trim();
            this.port = port;
            this.username = username == null ? "" : username;
            this.password = password == null ? "" : password;
        }

        boolean isValid() {
            return !host.isEmpty() && port > 0 && port <= 65535;
        }

        String summary() {
            return protocol.toUpperCase(Locale.ROOT) + " · " + host + ":" + port;
        }
    }

    private VpnPolicy() { }

    /**
     * Parses socks5://[user:pass@]host:port[#name], http://[user:pass@]host:port[#name],
     * or bare host:port into a validated Profile, or null if malformed.
     */
    static Profile parseUri(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;

        String name = "";
        int hash = s.indexOf('#');
        if (hash >= 0) {
            name = s.substring(hash + 1).trim();
            s = s.substring(0, hash).trim();
        }

        String proto = PROTO_SOCKS5;
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.startsWith("socks5://")) {
            proto = PROTO_SOCKS5;
            s = s.substring(9);
        } else if (lower.startsWith("socks://")) {
            proto = PROTO_SOCKS5;
            s = s.substring(8);
        } else if (lower.startsWith("http://")) {
            proto = PROTO_HTTP;
            s = s.substring(7);
        } else if (lower.startsWith("https://")) {
            proto = PROTO_HTTP;
            s = s.substring(8);
        }

        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);

        String user = "";
        String pass = "";
        int at = s.lastIndexOf('@');
        if (at >= 0) {
            String creds = s.substring(0, at);
            s = s.substring(at + 1);
            int colon = creds.indexOf(':');
            if (colon >= 0) {
                user = creds.substring(0, colon);
                pass = creds.substring(colon + 1);
            } else {
                user = creds;
            }
        }

        int colon = s.lastIndexOf(':');
        if (colon <= 0 || colon >= s.length() - 1) return null;
        String host = s.substring(0, colon).trim();
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        int port;
        try {
            port = Integer.parseInt(s.substring(colon + 1).trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (host.isEmpty() || port <= 0 || port > 65535) return null;
        for (int i = 0; i < host.length(); i++) {
            char ch = host.charAt(i);
            if (ch <= 32 || ch == '/' || ch == '?' || ch == '\\') return null;
        }
        return new Profile(name, proto, host, port, user, pass);
    }

    /**
     * Heuristic detecting apps failing to open over normal direct internet (DPI drop / TCP timeout):
     * repeated outbound SYN / TLS ClientHello (>= 450 B TX) over >= 4s with near-zero RX (< 500 B).
     */
    static boolean looksLikeStalledConnection(long txBytesDelta, long rxBytesDelta, long elapsedMs) {
        if (elapsedMs < 4000L) return false;
        if (txBytesDelta < 450L) return false;
        return rxBytesDelta >= 0L && rxBytesDelta < 500L;
    }
}
