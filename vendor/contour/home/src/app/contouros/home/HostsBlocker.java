package app.contouros.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Native O(1) DnsResolver hosts adblocker + system telemetry shield + custom whitelist/blacklist.
 * Writes normalized domains to /data/misc/glitchos/hosts (no VPN slot, no root required).
 */
final class HostsBlocker {
    static final String PREFS = "hosts_blocker";
    static final String KEY_ENABLED = "enabled";
    static final String KEY_URL = "url";
    static final String KEY_COUNT = "count";
    static final String KEY_UPDATED = "updated_ms";
    static final String KEY_CUSTOM_BLOCK = "custom_block_domains";
    static final String KEY_CUSTOM_ALLOW = "custom_allow_domains";
    static final String DEFAULT_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts";
    static final String URL_OISD_SMALL = "https://small.oisd.nl/domainswild";
    static final String URL_ADAWAY = "https://adaway.org/hosts.txt";
    static final File SYSTEM_HOSTS = new File("/data/misc/glitchos/hosts");
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // Safe telemetry/analytics endpoints (never blocks Google Play, mtalk push, or connectivity checks).
    static final String[] BUILTIN_TELEMETRY_DOMAINS = {
        "app-measurement.com",
        "firebaselogging.googleapis.com",
        "firebaselogging-pa.googleapis.com",
        "pagead2.googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "ads.google.com",
        "doubleclick.net",
        "stats.g.doubleclick.net",
        "ad.doubleclick.net",
        "analytics.oneplus.cn",
        "open.oneplus.net",
        "metrics.icloud.com",
        "mc.yandex.ru",
        "an.yandex.ru",
        "ads.vk.com",
        "top-fwz1.mail.ru",
        "graph.instagram.com",
        "analytics.tiktok.com"
    };

    interface Callback { void onDone(boolean ok, String message); }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    static boolean isEnabled(Context c) { return prefs(c).getBoolean(KEY_ENABLED, false) && SYSTEM_HOSTS.isFile() && SYSTEM_HOSTS.length() > 0; }
    static String url(Context c) { return prefs(c).getString(KEY_URL, DEFAULT_URL); }
    static int domainCount(Context c) { return prefs(c).getInt(KEY_COUNT, 0); }
    static long lastUpdated(Context c) { return prefs(c).getLong(KEY_UPDATED, 0L); }
    static File cacheFile(Context c) { return new File(c.getFilesDir(), "glitchos_hosts_cache.txt"); }

    static void setUrl(Context c, String newUrl) {
        String clean = newUrl == null ? "" : newUrl.trim();
        prefs(c).edit().putString(KEY_URL, clean.isEmpty() ? DEFAULT_URL : clean).apply();
    }

    static String customBlockRaw(Context c) { return prefs(c).getString(KEY_CUSTOM_BLOCK, ""); }
    static String customAllowRaw(Context c) { return prefs(c).getString(KEY_CUSTOM_ALLOW, ""); }

    static void setCustomLists(Context c, String blockRaw, String allowRaw) {
        prefs(c).edit()
                .putString(KEY_CUSTOM_BLOCK, blockRaw == null ? "" : blockRaw.trim())
                .putString(KEY_CUSTOM_ALLOW, allowRaw == null ? "" : allowRaw.trim())
                .apply();
        applyEffective(c);
    }

    static String extractDomain(String rawLine) {
        return ToolCatalog.extractHostDomain(rawLine);
    }

    static boolean setEnabled(Context c, boolean enable) {
        prefs(c).edit().putBoolean(KEY_ENABLED, enable).apply();
        return applyEffective(c);
    }

    /** Composes effective /data/misc/glitchos/hosts from adblock cache + telemetry shield + custom rules. */
    static boolean applyEffective(Context c) {
        boolean adOn = prefs(c).getBoolean(KEY_ENABLED, false) && ChoiceProfile.get(c, ChoiceProfile.CAT_ADBLOCK) != ChoiceProfile.FAMILIAR;
        boolean telOn = ChoiceProfile.blockTelemetryDns(c);
        Set<String> allow = parseDomainList(customAllowRaw(c));
        Set<String> customBlock = parseDomainList(customBlockRaw(c));
        File cache = cacheFile(c);
        boolean hasCache = adOn && cache.isFile() && cache.length() > 0;
        if (!hasCache && !telOn && customBlock.isEmpty()) {
            return !SYSTEM_HOSTS.exists() || SYSTEM_HOSTS.delete();
        }
        File merged = new File(c.getFilesDir(), "glitchos_hosts_merged.tmp");
        int count = 0;
        try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(merged), StandardCharsets.UTF_8), 32768)) {
            w.write("# glitchOS effective hosts\n");
            Set<String> emitted = new HashSet<>();
            if (telOn) {
                for (int i = 0; i < BUILTIN_TELEMETRY_DOMAINS.length; i++) {
                    String d = BUILTIN_TELEMETRY_DOMAINS[i];
                    if (!allow.contains(d) && emitted.add(d)) { w.write(d); w.write('\n'); count++; }
                }
            }
            for (String d : customBlock) {
                if (!allow.contains(d) && emitted.add(d)) { w.write(d); w.write('\n'); count++; }
            }
            if (hasCache) {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(cache), StandardCharsets.UTF_8), 32768)) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        if (line.isEmpty() || line.charAt(0) == '#') continue;
                        if (!allow.contains(line) && !emitted.contains(line)) {
                            w.write(line); w.write('\n'); count++;
                        }
                    }
                }
            }
        } catch (IOException e) {
            merged.delete();
            return false;
        }
        boolean ok = installAtomic(merged);
        merged.delete();
        if (ok) prefs(c).edit().putInt(KEY_COUNT, count).apply();
        return ok;
    }

    private static Set<String> parseDomainList(String raw) {
        Set<String> out = new HashSet<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        String[] lines = raw.split("[\\r\\n,;\\s]+");
        for (int i = 0; i < lines.length; i++) {
            String d = extractDomain(lines[i]);
            if (d != null) out.add(d);
        }
        return out;
    }

    static void updateAsync(Context c, String sourceUrl, Callback cb) {
        final Context app = c.getApplicationContext();
        final String targetUrl = (sourceUrl == null || sourceUrl.trim().isEmpty()) ? url(app) : sourceUrl.trim();
        setUrl(app, targetUrl);
        IO.execute(new Runnable() {
            @Override public void run() {
                try {
                    int count = downloadAndCache(app, targetUrl);
                    prefs(app).edit()
                            .putInt(KEY_COUNT, count)
                            .putLong(KEY_UPDATED, System.currentTimeMillis())
                            .putBoolean(KEY_ENABLED, true)
                            .apply();
                    final boolean installed = applyEffective(app);
                    final int effectiveCount = domainCount(app);
                    final String msg = installed
                            ? "Обновлено: " + effectiveCount + " доменов заблокировано (0 мс в DnsResolver)."
                            : "Скачано " + count + " доменов, но нет доступа к /data/misc/glitchos.";
                    MAIN.post(new Runnable() {
                        @Override public void run() { cb.onDone(installed, msg); }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        @Override public void run() { cb.onDone(false, "Не удалось загрузить список: " + e.getMessage()); }
                    });
                }
            }
        });
    }

    private static int downloadAndCache(Context c, String sourceUrl) throws IOException {
        if (!sourceUrl.startsWith("https://") && !sourceUrl.startsWith("http://")) {
            throw new IOException("Нужен URL http(s)://");
        }
        HttpURLConnection conn = (HttpURLConnection) new URL(sourceUrl).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "glitchOS-Hosts/1.1");
        File tmp = new File(c.getFilesDir(), "glitchos_hosts_dl.tmp");
        int count = 0;
        long bytes = 0;
        try {
            int code = conn.getResponseCode();
            if (code >= 400) throw new IOException("HTTP " + code);
            try (BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8), 32768);
                 BufferedWriter w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8), 32768)) {
                w.write("# glitchOS hosts blocklist\n");
                String line;
                while ((line = r.readLine()) != null) {
                    bytes += line.length() + 1;
                    if (bytes > 28L * 1024L * 1024L) throw new IOException("Файл больше 28 МБ");
                    String domain = extractDomain(line);
                    if (domain != null) {
                        w.write(domain.toLowerCase(Locale.ROOT));
                        w.write('\n');
                        count++;
                    }
                }
            }
            if (count == 0) throw new IOException("В списке не найдено доменов");
            File cache = cacheFile(c);
            if (!tmp.renameTo(cache)) throw new IOException("Не удалось сохранить кэш");
            return count;
        } finally {
            conn.disconnect();
            if (tmp.exists()) tmp.delete();
        }
    }

    private static boolean installAtomic(File source) {
        File dir = SYSTEM_HOSTS.getParentFile();
        if (dir == null || (!dir.exists() && !dir.mkdirs())) return false;
        File tmp = new File(dir, "hosts.tmp");
        try (FileInputStream in = new FileInputStream(source);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.getFD().sync();
        } catch (IOException e) {
            tmp.delete();
            return false;
        }
        tmp.setReadable(true, false);
        if (!tmp.renameTo(SYSTEM_HOSTS)) {
            tmp.delete();
            return false;
        }
        SYSTEM_HOSTS.setReadable(true, false);
        return true;
    }
}
