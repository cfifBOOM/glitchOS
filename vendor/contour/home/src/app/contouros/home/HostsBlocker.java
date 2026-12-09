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
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native Energized-style hosts adblocker backed by /data/misc/glitchos/hosts (read in O(1) by DnsResolver). */
final class HostsBlocker {
    static final String PREFS = "hosts_blocker";
    static final String KEY_ENABLED = "enabled";
    static final String KEY_URL = "url";
    static final String KEY_COUNT = "count";
    static final String KEY_UPDATED = "updated_ms";
    static final String DEFAULT_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts";
    static final File SYSTEM_HOSTS = new File("/data/misc/glitchos/hosts");
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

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

    static String extractDomain(String rawLine) {
        return ToolCatalog.extractHostDomain(rawLine);
    }

    static boolean setEnabled(Context c, boolean enable) {
        if (!enable) {
            boolean ok = !SYSTEM_HOSTS.exists() || SYSTEM_HOSTS.delete();
            prefs(c).edit().putBoolean(KEY_ENABLED, false).apply();
            return ok;
        }
        File cache = cacheFile(c);
        if (!cache.isFile() || cache.length() == 0) return false;
        if (!installAtomic(cache)) return false;
        prefs(c).edit().putBoolean(KEY_ENABLED, true).apply();
        return true;
    }

    static void updateAsync(Context c, String sourceUrl, Callback cb) {
        final Context app = c.getApplicationContext();
        final String targetUrl = (sourceUrl == null || sourceUrl.trim().isEmpty()) ? url(app) : sourceUrl.trim();
        setUrl(app, targetUrl);
        IO.execute(() -> {
            try {
                int count = downloadAndCache(app, targetUrl);
                boolean installed = installAtomic(cacheFile(app));
                prefs(app).edit()
                        .putInt(KEY_COUNT, count)
                        .putLong(KEY_UPDATED, System.currentTimeMillis())
                        .putBoolean(KEY_ENABLED, installed)
                        .apply();
                String msg = installed
                        ? "Обновлено: " + count + " доменов заблокировано (вступит в силу через ~2 с)."
                        : "Скачано " + count + " доменов, но нет доступа к /data/misc/glitchos.";
                MAIN.post(() -> cb.onDone(installed, msg));
            } catch (Exception e) {
                MAIN.post(() -> cb.onDone(false, "Не удалось загрузить список: " + e.getMessage()));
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
        conn.setRequestProperty("User-Agent", "glitchOS-Hosts/0.10");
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
                        w.write(domain);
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
