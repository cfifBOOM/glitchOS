package app.contouros.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** OpenAI-compatible chat completions client (Gemini, OpenAI, DeepSeek, OpenRouter, Ollama...). */
final class CloudBrain {
    static final String PREFS = "brain";
    static final String KEY_URL = "url", KEY_MODEL = "model", KEY_KEY = "api_key", KEY_ENABLED = "cloud_enabled";
    static final String DEFAULT_URL = "https://generativelanguage.googleapis.com/v1beta/openai/";
    static final String DEFAULT_MODEL = "gemini-flash-latest";

    static final class Reply {
        final String content;
        final List<ToolCatalog.Call> calls;
        final List<Object> rawToolCalls;
        Reply(String content, List<ToolCatalog.Call> calls, List<Object> rawToolCalls) {
            this.content = content; this.calls = calls; this.rawToolCalls = rawToolCalls;
        }
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    static String url(Context c) { return prefs(c).getString(KEY_URL, DEFAULT_URL); }
    static String model(Context c) { return prefs(c).getString(KEY_MODEL, DEFAULT_MODEL); }
    static String key(Context c) { return prefs(c).getString(KEY_KEY, ""); }

    static boolean configured(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, true) && !key(c).isEmpty() && !url(c).isEmpty();
    }

    static boolean online(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        if (cm == null || cm.getActiveNetwork() == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    static Map<String, Object> msg(String role, String content) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("content", content);
        return m;
    }

    /** Blocking call; run off the main thread. Throws on network/API failure. */
    static Reply chat(Context c, List<Object> messages, boolean withTools) throws Exception {
        StringBuilder body = new StringBuilder("{\"model\":").append(MiniJson.quote(model(c)))
                .append(",\"messages\":").append(MiniJson.write(messages))
                .append(",\"temperature\":0.6");
        if (withTools) body.append(",\"tools\":").append(ToolCatalog.openAiToolsJson()).append(",\"tool_choice\":\"auto\"");
        body.append('}');
        String base = url(c);
        URL endpoint = new URL(base.endsWith("/") ? base + "chat/completions" : base + "/chat/completions");
        HttpURLConnection http = (HttpURLConnection) endpoint.openConnection();
        try {
            http.setConnectTimeout(12000);
            http.setReadTimeout(60000);
            http.setRequestMethod("POST");
            http.setDoOutput(true);
            http.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            http.setRequestProperty("Authorization", "Bearer " + key(c));
            try (OutputStream out = http.getOutputStream()) { out.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            int code = http.getResponseCode();
            String text = read(code >= 400 ? http.getErrorStream() : http.getInputStream());
            if (code >= 400) throw new IllegalStateException("HTTP " + code + ": " + shorten(text));
            return parse(text);
        } finally {
            http.disconnect();
        }
    }

    static Reply parse(String json) {
        Map<String, Object> root = MiniJson.obj(MiniJson.parse(json));
        List<Object> choices = MiniJson.arr(root, "choices");
        if (choices == null || choices.isEmpty()) throw new IllegalStateException("Empty response");
        Map<String, Object> message = MiniJson.obj(MiniJson.obj(choices.get(0)), "message");
        String content = MiniJson.str(message, "content");
        List<Object> raw = MiniJson.arr(message, "tool_calls");
        List<ToolCatalog.Call> calls = new ArrayList<>();
        if (raw != null) {
            for (Object o : raw) {
                Map<String, Object> tc = MiniJson.obj(o);
                Map<String, Object> fn = MiniJson.obj(tc, "function");
                String name = MiniJson.str(fn, "name");
                if (name == null || !ToolCatalog.known(name)) continue;
                Object args = fn.get("arguments");
                Map<String, Object> a = args instanceof String ? MiniJson.obj(MiniJson.parse(((String) args).isEmpty() ? "{}" : (String) args)) : MiniJson.obj(args);
                String id = MiniJson.str(tc, "id");
                calls.add(new ToolCatalog.Call(name, a == null ? new LinkedHashMap<>() : a, id == null ? "call_" + calls.size() : id));
            }
        }
        return new Reply(content == null ? "" : content.trim(), calls, raw);
    }

    private static String read(InputStream in) throws java.io.IOException {
        if (in == null) return "";
        try (InputStream s = in) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = s.read(buf)) > 0) {
                b.write(buf, 0, n);
                if (b.size() > 2_000_000) throw new java.io.IOException("Response too large");
            }
            return b.toString("UTF-8");
        }
    }

    private static String shorten(String s) { return s.length() > 300 ? s.substring(0, 300) + "…" : s; }
}
