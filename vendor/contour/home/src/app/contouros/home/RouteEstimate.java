package app.contouros.home;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/** Optional background-only duration estimate, never a guaranteed arrival time. */
final class RouteEstimate {
    private static final String ENDPOINT = "https://api.routing.yandex.net/v2/distancematrix";
    private static final String NUMBER = "(-?[0-9]{1,3}(?:\\.[0-9]{1,16})?)";
    private static final Pattern POINT = Pattern.compile(" *" + NUMBER + " *, *" + NUMBER + " *");
    private static final int BODY_LIMIT = 8192;
    private static final int SHORT_WALK = 15;

    private RouteEstimate() {}

    static String point(String input) {
        if (input == null || input.length() > 80) return "";
        Matcher m = POINT.matcher(input);
        if (!m.matches()) return "";
        BigDecimal lat = new BigDecimal(m.group(1)), lon = new BigDecimal(m.group(2));
        if (lat.abs().compareTo(BigDecimal.valueOf(90)) > 0 || lon.abs().compareTo(BigDecimal.valueOf(180)) > 0)
            return "";
        return lat.stripTrailingZeros().toPlainString() + "," + lon.stripTrailingZeros().toPlainString();
    }

    static int minutes(String key, String origin, String destination, String mode, long arrivalMs, long nowMs) {
        if (nowMs <= 0L) return -1;
        return minutes(key, origin, destination, mode, arrivalMs, Math.max(nowMs, System.currentTimeMillis()),
                RouteEstimate::download);
    }

    // Test seam. The caller supplies only a response reader, never a host or an alternate endpoint.
    interface Reader { String read(URL url) throws IOException; }

    static int minutes(String key, String origin, String destination, String mode, long arrivalMs, long nowMs,
            Reader reader) {
        String from = point(origin), to = point(destination);
        if (from.isEmpty() || to.isEmpty() || key == null || !key.matches("[A-Za-z0-9_-]{1,256}")
                || nowMs <= 0 || arrivalMs <= nowMs) return -1;
        boolean mixed = "mixed".equals(mode);
        if (!mixed && !"transit".equals(mode) && !"walking".equals(mode) && !"driving".equals(mode)) return -1;
        String base = ENDPOINT + "?origins=" + from + "&destinations=" + to + "&apikey=" + key + "&mode=";
        try {
            int walk = -1;
            if (mixed || "walking".equals(mode)) {
                // Pedestrian durations do not depend on departure_time.
                walk = query(reader, base + "walking", 0);
                if (!mixed || (walk > 0 && walk <= SHORT_WALK)) return walk;
            }
            String route = base + (mixed ? "transit" : mode);
            long initial = departure(arrivalMs, nowMs, 30);
            int ride = query(reader, route, initial);
            if (ride < 0 || (walk > 0 && walk <= ride)) return walk;
            // One refinement at most. Keep the more conservative duration if traffic differs.
            long refined = departure(arrivalMs, nowMs, ride);
            if (Math.abs(initial - refined) >= 180L) {
                int corrected = query(reader, route, refined);
                if (corrected < 0) return walk;
                ride = Math.max(ride, corrected);
            }
            return walk > 0 ? Math.min(walk, ride) : ride;
        } catch (IOException | RuntimeException ignored) {
            // HTTP failures, malformed responses and transport errors must not expose the URL.
            return -1;
        }
    }

    private static long departure(long arrival, long now, int minutes) {
        long proposed = arrival - minutes * 60_000L;
        // For imminent departures let the server choose its own current time.
        return proposed > now && proposed - now > 20_000L ? proposed / 1000L : 0L;
    }

    private static Map<String, Object> only(Map<String, Object> map, String field) throws IOException {
        List<Object> values = MiniJson.arr(map, field);
        if (values == null || values.size() != 1) throw new IOException();
        return MiniJson.obj(values.get(0));
    }

    private static int query(Reader reader, String route, long departureSeconds) throws IOException {
        String body = reader.read(new URL(route + (departureSeconds > 0 ? "&departure_time=" + departureSeconds : "")));
        if (body == null || body.length() > BODY_LIMIT) throw new IOException();
        // Bound recursion in the small JSON reader. A single route uses only a few containers.
        int containers = 0;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if ((c == '[' || c == '{') && ++containers > 32) throw new IOException();
        }
        Map<String, Object> root = MiniJson.obj(MiniJson.parse(body));
        if (root == null || root.containsKey("errors")) throw new IOException();
        Map<String, Object> item = only(only(root, "rows"), "elements");
        String status = MiniJson.str(item, "status");
        if ("FAIL".equals(status)) return -1;
        if (!"OK".equals(status)) throw new IOException();
        Map<String, Object> duration = MiniJson.obj(item, "duration");
        Object value = duration == null ? null : duration.get("value");
        if (!(value instanceof Number)) throw new IOException();
        double seconds = ((Number) value).doubleValue();
        return seconds > 0 && seconds <= 480 * 60 ? Math.max(1, (int) Math.ceil(seconds / 60.0)) : -1;
    }

    private static String download(URL url) throws IOException {
        HttpsURLConnection http = (HttpsURLConnection) url.openConnection();
        try {
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setRequestMethod("GET");
            http.setConnectTimeout(2500);
            http.setReadTimeout(3000);
            http.setRequestProperty("Accept", "application/json");
            http.setRequestProperty("Cache-Control", "no-store");
            if (http.getResponseCode() != 200 || http.getContentLengthLong() > BODY_LIMIT) throw new IOException();
            try (InputStream stream = http.getInputStream()) {
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                byte[] buf = new byte[1024];
                int n;
                while ((n = stream.read(buf)) != -1) {
                    if (body.size() + n > BODY_LIMIT) throw new IOException();
                    body.write(buf, 0, n);
                }
                return new String(body.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            http.disconnect();
        }
    }
}
