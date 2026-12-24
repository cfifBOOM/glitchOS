package app.contouros.home;

public final class VpnPolicyTest {
    public static void main(String[] args) {
        VpnPolicy.Profile p1 = VpnPolicy.parseUri("socks5://alex:secret@1.2.3.4:1080#Germany");
        if (p1 == null || !p1.isValid() || !"Germany".equals(p1.name)
                || !VpnPolicy.PROTO_SOCKS5.equals(p1.protocol)
                || !"1.2.3.4".equals(p1.host) || p1.port != 1080
                || !"alex".equals(p1.username) || !"secret".equals(p1.password)) {
            throw new AssertionError("SOCKS5 URI parse failed");
        }

        VpnPolicy.Profile p2 = VpnPolicy.parseUri("http://proxy.example.org:8080#Office");
        if (p2 == null || !p2.isValid() || !VpnPolicy.PROTO_HTTP.equals(p2.protocol)
                || !"proxy.example.org".equals(p2.host) || p2.port != 8080) {
            throw new AssertionError("HTTP CONNECT URI parse failed");
        }

        VpnPolicy.Profile p3 = VpnPolicy.parseUri("127.0.0.1:10808");
        if (p3 == null || !p3.isValid() || !VpnPolicy.PROTO_SOCKS5.equals(p3.protocol) || p3.port != 10808) {
            throw new AssertionError("Bare local proxy core parse failed");
        }

        if (VpnPolicy.parseUri("bad-uri-no-port") != null || VpnPolicy.parseUri("host:99999") != null) {
            throw new AssertionError("Malformed VPN URI must be rejected");
        }

        // Stalled direct internet heuristic
        if (!VpnPolicy.looksLikeStalledConnection(920L, 120L, 4500L)) {
            throw new AssertionError("Repeated TX with tiny RX over 4.5s must trigger stalled heuristic");
        }
        if (VpnPolicy.looksLikeStalledConnection(920L, 120L, 1500L)) {
            throw new AssertionError("Too early (<4s) must not trigger stalled heuristic");
        }
        if (VpnPolicy.looksLikeStalledConnection(1200L, 8500L, 5000L)) {
            throw new AssertionError("Healthy RX traffic must not trigger stalled heuristic");
        }

        System.out.println("PASS: VpnPolicy URI parser and stalled direct-internet connection heuristic");
    }
}
