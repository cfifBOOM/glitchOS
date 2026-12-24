package app.contouros.home;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Inline synthetic fixtures only. No sockets, credentials or Android APIs. */
public final class RouteEstimateTest {
    private static final long NOW = 1_900_000_000_000L;
    private static final long ARRIVE = NOW + 120 * 60_000L;
    private static final String A = " 12.340, 5.60 ", B = "-7.80,9";
    private static final String FAIL = "{\"rows\":[{\"elements\":[{\"status\":\"FAIL\"}]}]}";
    private static int cases;

    private static String seconds(String value) {
        return "{\"rows\":[{\"elements\":[{\"status\":\"OK\",\"distance\":{\"value\":88},"
                + "\"duration\":{\"value\":" + value + "}}]}]}";
    }

    private static String min(int minutes) {
        return seconds(String.valueOf(minutes * 60));
    }

    private static void test(boolean ok) {
        if (!ok) throw new AssertionError("Fixture check " + cases);
        cases++;
    }

    private static final class Fake implements RouteEstimate.Reader {
        final String[] responses;
        final List<String> queries = new ArrayList<>();
        Fake(String... responses) { this.responses = responses; }

        @Override public String read(URL url) throws IOException {
            test("https".equals(url.getProtocol()) && "api.routing.yandex.net".equals(url.getHost()));
            test("/v2/distancematrix".equals(url.getPath()) && url.getPort() == -1 && url.getRef() == null);
            String prefix = "origins=12.34,5.6&destinations=-7.8,9&apikey=fixture&mode=";
            test(url.getQuery().startsWith(prefix));
            String query = url.getQuery().substring(prefix.length());
            test(query.matches("(walking|driving|transit)(?:&departure_time=[0-9]+)?"));
            int i = queries.size();
            test(i < responses.length);
            queries.add(query);
            if (responses[i] == null) throw new IOException("Synthetic transport failure");
            return responses[i];
        }

        int run(String mode, long arrival) {
            return RouteEstimate.minutes("fixture", A, B, mode, arrival, NOW, this);
        }

        void calls(String... expected) { test(queries.equals(Arrays.asList(expected))); }
    }

    public static void main(String[] args) {
        test("12.34,5.6".equals(RouteEstimate.point(A)));
        test("-90,180".equals(RouteEstimate.point("-90.0,180.00")));
        test("0,-0.0000001".equals(RouteEstimate.point("-0,-0.00000010")));
        for (String bad : new String[]{null, "", " ", "0", "|", "1,2|3,4", "1,2&x=3", "1,2#frag", "1,2\n",
                "1,2%7c3,4", "1,2,3", "90.0000000000000001,0", "-91,0", "0,-180.001", "0,181", "NaN,0",
                "Infinity,2", "1e2,2", "x,0", "55,1,37,2", "1;2", "0,2/3"})
            test(RouteEstimate.point(bad).isEmpty());

        Fake none = new Fake();
        test(none.run("cycling", ARRIVE) == -1);
        test(none.run("driving&mode=transit", ARRIVE) == -1);
        test(none.run("walking", NOW) == -1);
        test(none.run("walking", NOW - 1) == -1);
        test(RouteEstimate.minutes("fixture", A, "1,2|3,4", "walking", ARRIVE, NOW, none) == -1);
        for (String key : new String[]{null, "", " ", "x&y", "x\n", "a#frag"})
            test(RouteEstimate.minutes(key, A, B, "mixed", ARRIVE, NOW, none) == -1);
        none.calls();

        for (String invalid : new String[]{"", "{}", "{", FAIL, "{\"errors\":[\"test\"]}",
                "{\"rows\":[{\"elements\":[]}]}", "{\"rows\":[null,null]}", seconds("null"),
                seconds("\"300\""), seconds("0"), seconds("-20"), seconds("28801"), seconds("1e500"),
                seconds("60").replace("\"OK\"", "\"INVALID\""), seconds("60") + "tail",
                String.join("", java.util.Collections.nCopies(40, "[")), null}) {
            Fake broken = new Fake(invalid);
            test(broken.run("walking", ARRIVE) == -1);
            broken.calls("walking");
        }
        test(new Fake(seconds("1")).run("walking", ARRIVE) == 1);
        test(new Fake(seconds("61")).run("walking", ARRIVE) == 2);
        test(new Fake(seconds("28800")).run("walking", ARRIVE) == 480);
        Fake shortWalk = new Fake(min(15));
        test(shortWalk.run("mixed", ARRIVE) == 15);
        shortWalk.calls("walking");
        Fake walkWins = new Fake(min(20), min(26));
        test(walkWins.run("mixed", ARRIVE) == 20);
        walkWins.calls("walking", "transit&departure_time=1900005400");
        Fake mixed = new Fake(min(55), min(20), min(25));
        test(mixed.run("mixed", ARRIVE) == 25);
        mixed.calls("walking", "transit&departure_time=1900005400", "transit&departure_time=1900006000");
        Fake noWalk = new Fake(FAIL, min(30));
        test(noWalk.run("mixed", ARRIVE) == 30);
        noWalk.calls("walking", "transit&departure_time=1900005400");
        Fake noRide = new Fake(min(25), FAIL);
        test(noRide.run("mixed", ARRIVE) == 25);
        noRide.calls("walking", "transit&departure_time=1900005400");
        Fake transportError = new Fake((String) null);
        test(transportError.run("mixed", ARRIVE) == -1);
        transportError.calls("walking");
        Fake traffic = new Fake(min(40), min(35));
        test(traffic.run("driving", ARRIVE) == 40);
        traffic.calls("driving&departure_time=1900005400", "driving&departure_time=1900004800");
        Fake stable = new Fake(min(31));
        test(stable.run("transit", ARRIVE) == 31);
        stable.calls("transit&departure_time=1900005400");
        Fake immediate = new Fake(min(20));
        test(immediate.run("transit", NOW + 5 * 60_000L) == 20);
        immediate.calls("transit");
        Fake delayed = new Fake(min(45), min(47));
        test(delayed.run("transit", NOW + 40 * 60_000L) == 47);
        delayed.calls("transit&departure_time=1900000600", "transit");
        System.out.println("PASS: " + cases + " offline RouteEstimate fixture checks");
    }
}
