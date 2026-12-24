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
import java.net.URI;
import java.net.URISyntaxException;
import java.security.KeyStore;
import java.util.Base64;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * OpenAI-compatible client supporting both local PC servers over LAN (LM Studio Qwen 4 / Ollama)
 * and external cloud providers (Gemini, DeepSeek, ChatGPT) with strict per-provider privacy scoping.
 */
final class CloudBrain {
    static final String PREFS = "brain";
    static final String KEY_URL = "url", KEY_MODEL = "model", KEY_KEY = "api_key", KEY_ENABLED = "cloud_enabled";
    static final String KEY_SCOPE = "context_scope";
    static final int SCOPE_QUERY_ONLY = 0;     // Default for external cloud: sends only current user prompt
    static final int SCOPE_SHORT_HISTORY = 1;  // Last 4 chat messages (never notifications)
    static final int SCOPE_FULL_CHAT = 2;      // Up to 8 chat messages (never notifications)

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
    private static final String BOX = "api_key_box_v1", OWNER = "api_key_endpoint_v1";
    private static final String ALIAS = "app.contouros.home.provider.v1";
    interface KeySource { SecretKey get(boolean create) throws Exception; }

    private static SecretKey androidKey(boolean create) throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) return (SecretKey) ks.getKey(ALIAS, null);
        if (!create) throw new java.security.KeyStoreException("Provider key unavailable");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }

    private static void seal(SharedPreferences.Editor edit, String base, String value,
            KeySource keys) throws Exception {
        if (value.isEmpty()) {
            edit.remove(BOX).remove(OWNER).remove(KEY_KEY);
            return;
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, keys.get(true));
        cipher.updateAAD(base.getBytes(StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV();
        if (iv.length != 12) throw new java.security.GeneralSecurityException("Unexpected GCM IV");
        byte[] sealed = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        String encrypted = Base64.getEncoder().encodeToString(iv) + "." + Base64.getEncoder().encodeToString(sealed);
        edit.putString(BOX, encrypted).putString(OWNER, base).remove(KEY_KEY);
    }

    // Migrate against the original provider before changing presets. Never return plaintext
    // from the legacy preference or reuse it after a failed write or authentication check.
    static synchronized String readKey(SharedPreferences p, String base, KeySource keys) throws Exception {
        if (p.contains(KEY_KEY)) {
            SharedPreferences.Editor edit = p.edit();
            if (!p.contains(BOX)) seal(edit, p.getString(KEY_URL, DEFAULT_URL).trim(), p.getString(KEY_KEY, ""), keys);
            else edit.remove(KEY_KEY);
            if (!edit.commit()) throw new java.io.IOException("Provider key migration failed");
        }
        if (!p.contains(BOX) || !base.equals(p.getString(OWNER, null))) return "";
        String[] fields = p.getString(BOX, "").split("\\.", -1);
        if (fields.length != 2) throw new java.security.GeneralSecurityException("Provider key unavailable");
        byte[] iv = Base64.getDecoder().decode(fields[0]);
        if (iv.length != 12) throw new java.security.GeneralSecurityException("Invalid GCM IV");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, keys.get(false), new GCMParameterSpec(128, iv));
        cipher.updateAAD(base.getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(Base64.getDecoder().decode(fields[1])), StandardCharsets.UTF_8);
    }

    static String key(Context c) {
        try { return readKey(prefs(c), url(c).trim(), CloudBrain::androidKey); }
        catch (Exception failure) { return ""; }
    }

    static synchronized boolean save(SharedPreferences p, String base, String model, int scope,
            String replacement, KeySource keys) {
        if (!transportAllowed(base) || scope < 0 || scope > SCOPE_FULL_CHAT) return false;
        try {
            if (p.contains(KEY_KEY)) readKey(p, p.getString(KEY_URL, DEFAULT_URL).trim(), keys);
            SharedPreferences.Editor edit = p.edit();
            // A preset changes the endpoint, never copies the old credential.
            if (replacement != null) {
                if (!replacement.isEmpty() && (!base.regionMatches(true,0,"https://",0,8)
                        || !replacement.matches("[!-~]+"))) return false;
                seal(edit, base, replacement, keys);
            }
            return edit.putString(KEY_URL, base).putString(KEY_MODEL, model).putInt(KEY_SCOPE, scope)
                    .putBoolean(KEY_ENABLED, replacement == null || !replacement.isEmpty() || isLocalEndpoint(base))
                    .commit();
        } catch (Exception failure) { return false; }
    }

    static boolean save(Context c, String base, String model, int scope, String replacement) {
        return save(prefs(c), base, model, scope, replacement, CloudBrain::androidKey);
    }

    private static URI endpoint(String value) {
        if (value == null || value.length() > 2048) return null;
        try {
            URI u = new URI(value.trim()).parseServerAuthority();
            if (!("http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme()))
                    || u.getHost() == null || u.isOpaque() || u.getRawUserInfo() != null
                    || u.getRawQuery() != null || u.getRawFragment() != null
                    || u.getRawAuthority().contains("%") || u.getRawAuthority().endsWith(":")
                    || u.getPort() == 0 || u.getPort() > 65535) return null;
            String expected = u.getHost() + (u.getPort() < 0 ? "" : ":" + u.getPort());
            if (!expected.equalsIgnoreCase(u.getRawAuthority())) return null;
            return u;
        } catch (URISyntaxException | IllegalArgumentException bad) { return null; }
    }

    private static boolean localHost(String rawHost) {
        String host = rawHost.toLowerCase(Locale.ROOT);
        if (host.equals("localhost") || host.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.local")) return true;
        // URI has validated the IP literal. Loopback has no nonzero digit before its final 1.
        if (host.startsWith("[")) return host.matches("\\[[0:]+:0{0,3}1\\]");
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) return false;
        int[] octets = new int[4];
        for (int i = 0; i < 4; ++i) {
            if (!parts[i].matches("0|[1-9][0-9]{0,2}")) return false;
            octets[i] = Integer.parseInt(parts[i]);
            if (octets[i] > 255) return false;
        }
        return octets[0] == 127 || octets[0] == 10
                || (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31)
                || (octets[0] == 192 && octets[1] == 168);
    }

    static boolean isLocalEndpoint(String rawUrl) {
        URI u = endpoint(rawUrl);
        return u != null && localHost(u.getHost());
    }

    static boolean transportAllowed(String rawUrl) {
        URI u = endpoint(rawUrl);
        return u != null && ("https".equalsIgnoreCase(u.getScheme()) || localHost(u.getHost()));
    }

    // A URI can be private without being on Android's narrower HTTP allowlist.
    static boolean permittedByAndroid(String base) {
        URI u = endpoint(base);
        if (u == null) return false;
        if ("https".equalsIgnoreCase(u.getScheme())) return true;
        return localHost(u.getHost()) && android.security.NetworkSecurityPolicy.getInstance()
                .isCleartextTrafficPermitted(u.getHost());
    }

    static int contextScope(Context c) {
        int def = isLocalEndpoint(url(c)) ? SCOPE_FULL_CHAT : SCOPE_QUERY_ONLY;
        int v = prefs(c).getInt(KEY_SCOPE, def);
        return v < 0 ? 0 : (v > 2 ? 2 : v);
    }

    static void setContextScope(Context c, int scope) {
        int v = scope < 0 ? 0 : (scope > 2 ? 2 : scope);
        prefs(c).edit().putInt(KEY_SCOPE, v).apply();
    }

    static boolean configured(Context c) {
        if (prefs(c).contains(KEY_KEY)) key(c);
        if (!ChoiceProfile.isRemoteAiAllowed(c)) return false;
        String u = url(c).trim();
        if (!permittedByAndroid(u)) return false;
        boolean enabled = prefs(c).getBoolean(KEY_ENABLED, false);
        if (!enabled) return false;
        return isLocalEndpoint(u) || !key(c).trim().isEmpty();
    }

    static boolean online(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        if (cm == null || cm.getActiveNetwork() == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
        if (caps == null) return false;
        if (isLocalEndpoint(url(c))) {
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_USB);
        }
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    static Map<String, Object> msg(String role, String content) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("content", content);
        return m;
    }

    /**
     * Pure host-testable message builder enforcing per-provider privacy boundaries:
     * external cloud receives only allowed chat scope, never notification digests.
     */
    static List<Object> buildMessages(String systemPrompt, List<ConversationStore.Message> prior,
            String input, int scope, boolean localLan) {
        return buildMessages(systemPrompt, prior, input, scope, localLan, AgePolicy.DEFAULT_AGE, true);
    }

    static List<Object> buildMessages(String systemPrompt, List<ConversationStore.Message> prior,
            String input, int scope, boolean localLan, int age, boolean blockProfanity) {
        List<Object> msgs = new ArrayList<>();
        msgs.add(msg("system", systemPrompt + AgePolicy.systemPromptRule(age, blockProfanity)));
        int maxPrior = scope == SCOPE_FULL_CHAT ? 8 : scope == SCOPE_SHORT_HISTORY ? 4 : 0;
        if (prior != null && maxPrior > 0) {
            int start = Math.max(0, prior.size() - maxPrior);
            // Include complete, positively attributed pairs only. A quick reply, tool
            // result, legacy row, or truncated question cannot supply remote context.
            for (int i = start; i < prior.size(); i++) {
                ConversationStore.Message q = prior.get(i);
                if (q.startsNewDialog) msgs.subList(1, msgs.size()).clear();
                if (!q.owner || !q.shareable || i + 1 >= prior.size()) continue;
                ConversationStore.Message a = prior.get(i + 1);
                if (a.owner || !a.shareable || !a.generated) continue;
                msgs.add(msg("user", AgePolicy.sanitizeLearnedHistory(q.text, age, blockProfanity)));
                msgs.add(msg("assistant", AgePolicy.sanitizeLearnedHistory(a.text, age, blockProfanity)));
            }
        }
        msgs.add(msg("user", AgePolicy.sanitizeLearnedHistory(input, age, blockProfanity)));
        return msgs;
    }

    // No transport fallback and no retries against a server selected after the prompt was built.
    static void configureTransport(HttpURLConnection http, boolean lan) throws java.io.IOException {
        http.setInstanceFollowRedirects(false);
        http.setConnectTimeout(lan ? 6000 : 15000);
        http.setReadTimeout(0);
        http.setRequestMethod("POST");
        http.setDoOutput(true);
        http.setRequestProperty("Content-Type", "application/json; charset=utf-8");
    }

    static URL chatUrl(String base, boolean tools) throws java.io.IOException {
        URI u = endpoint(base);
        if (u == null || !transportAllowed(base) || (tools && !localHost(u.getHost())))
            throw new java.io.IOException("Provider policy");
        String safe = u.toASCIIString();
        URL url = new URL(safe + (safe.endsWith("/") ? "" : "/") + "chat/completions");
        if (!u.getRawAuthority().equalsIgnoreCase(url.getAuthority()) || !u.getScheme().equalsIgnoreCase(url.getProtocol()))
            throw new java.io.IOException("Provider mismatch");
        return url;
    }

    /** Blocking call; run off the main thread. Throws on network/API failure. */
    static Reply chat(Context c, List<Object> messages, boolean withTools) throws Exception {
        if (!(messages instanceof BrainRouter.ProviderMessages)) throw new java.io.IOException("Unbound request");
        BrainRouter.ProviderMessages request = (BrainRouter.ProviderMessages) messages;
        String base = request.base;
        URL endpoint = chatUrl(base, withTools);
        boolean lan = isLocalEndpoint(base);
        String credential, selectedModel;
        synchronized (CloudBrain.class) {
            if (!base.equals(url(c).trim()) || !configured(c) || contextScope(c) < request.scope)
                throw new java.io.IOException("Provider changed");
            credential = "https".equalsIgnoreCase(endpoint.getProtocol())
                    ? readKey(prefs(c), base, CloudBrain::androidKey).trim() : "";
            if (!lan && credential.isEmpty()) throw new java.io.IOException("Missing provider key");
            selectedModel = model(c);
        }
        StringBuilder body = new StringBuilder("{\"model\":").append(MiniJson.quote(selectedModel))
                .append(",\"messages\":").append(MiniJson.write(messages))
                .append(",\"temperature\":0.6");
        if (withTools) body.append(",\"tools\":").append(ToolCatalog.openAiToolsJson()).append(",\"tool_choice\":\"auto\"");
        body.append('}');
        HttpURLConnection http = (HttpURLConnection) (lan
                ? endpoint.openConnection(java.net.Proxy.NO_PROXY) : endpoint.openConnection());
        try {
            configureTransport(http, lan);
            http.setRequestProperty("Authorization", "Bearer " + (credential.isEmpty() ? "lm-studio" : credential));
            try (OutputStream out = http.getOutputStream()) { out.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            int code = http.getResponseCode();
            if (code < 200 || code >= 300) throw new java.io.IOException("HTTP " + code);
            return parse(read(http.getInputStream()));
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
                Map<String, Object> a = args instanceof String
                        ? MiniJson.obj(MiniJson.parse(((String) args).trim().isEmpty() ? "{}" : (String) args))
                        : MiniJson.obj(args);
                String id = MiniJson.str(tc, "id");
                calls.add(new ToolCatalog.Call(name, a == null ? new LinkedHashMap<String, Object>() : a, id == null ? "call_" + calls.size() : id));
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

}
