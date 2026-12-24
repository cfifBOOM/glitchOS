package app.contouros.home;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Automatic per-app hardware CPU power governor powered by glitchos_perfd.
 * Scales sdm845 Little/Big cluster frequencies (Max in games / Eco in light apps / Balanced)
 * WITHOUT ever toggling Android Battery Saver or touching system functions.
 * Also coordinates foreground app polling (screen-ON only, 0% standby drain) for SmartVpnManager.
 */
final class PerformanceGovernor {
    private static final String PREFS = "glitchos_perf_v1";
    private static final String KEY_GLOBAL_MODE = "global_mode";
    private static final String KEY_APP_PREFIX = "app_ov_";
    private static final String SOCK_PATH = "/data/misc/glitchos/perfd.sock";
    private static final String PROFILE_FILE = "/data/misc/glitchos/perf_profile";
    private static final String ACTIVE_FILE = "/data/misc/glitchos/perf_active";
    private static final String CPU4_CUR = "/sys/devices/system/cpu/cpufreq/policy4/scaling_cur_freq";
    private static final String CPU4_MAX = "/sys/devices/system/cpu/cpufreq/policy4/scaling_max_freq";
    private static final long POLL_INTERVAL_MS = 2500L;

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean monitorStarted;
    private static volatile boolean screenOn = true;
    private static volatile boolean localLlmActive;
    private static volatile String lastForegroundPkg = "";
    private static volatile String lastAppliedProfile = "";
    private static Context appCtx;

    private static final Runnable POLL_TICK = new Runnable() {
        @Override public void run() {
            if (appCtx == null || !screenOn) return;
            tickForeground(appCtx);
            MAIN.postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    private static final BroadcastReceiver SCREEN_RX = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                screenOn = false;
                MAIN.removeCallbacks(POLL_TICK);
                evaluateAndApply(appCtx != null ? appCtx : context.getApplicationContext());
            } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                screenOn = true;
                MAIN.removeCallbacks(POLL_TICK);
                MAIN.postDelayed(POLL_TICK, 500L);
            }
        }
    };

    private PerformanceGovernor() { }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String globalMode(Context c) {
        return PerformancePolicy.normalizeMode(prefs(c).getString(KEY_GLOBAL_MODE, PerformancePolicy.MODE_AUTO));
    }

    static void setGlobalMode(Context c, String mode) {
        String norm = PerformancePolicy.normalizeMode(mode);
        prefs(c).edit().putString(KEY_GLOBAL_MODE, norm).apply();
        evaluateAndApply(c.getApplicationContext());
    }

    static String appOverride(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        return PerformancePolicy.normalizeAppOverride(prefs(c).getString(KEY_APP_PREFIX + pkg, ""));
    }

    static void setAppOverride(Context c, String pkg, String profile) {
        if (pkg == null || pkg.isEmpty()) return;
        String norm = PerformancePolicy.normalizeAppOverride(profile);
        SharedPreferences.Editor ed = prefs(c).edit();
        if (norm.isEmpty()) ed.remove(KEY_APP_PREFIX + pkg);
        else ed.putString(KEY_APP_PREFIX + pkg, norm);
        ed.apply();
        evaluateAndApply(c.getApplicationContext());
    }

    static Map<String, String> allAppOverrides(Context c) {
        Map<String, ?> all = prefs(c).getAll();
        if (all == null || all.isEmpty()) return Collections.emptyMap();
        Map<String, String> out = new HashMap<>();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (e.getKey().startsWith(KEY_APP_PREFIX) && e.getValue() instanceof String) {
                String v = PerformancePolicy.normalizeAppOverride((String) e.getValue());
                if (!v.isEmpty()) out.put(e.getKey().substring(KEY_APP_PREFIX.length()), v);
            }
        }
        return out;
    }

    static String lastForegroundPackage() { return lastForegroundPkg; }
    static String activeProfile() { return lastAppliedProfile.isEmpty() ? PerformancePolicy.PROFILE_BALANCED : lastAppliedProfile; }

    static void setLocalLlmActive(Context c, boolean active) {
        if (localLlmActive == active) return;
        localLlmActive = active;
        evaluateAndApply(c.getApplicationContext());
    }

    /** Starts lightweight screen-ON foreground monitor (0% drain when screen is off). */
    static synchronized void ensureMonitorStarted(Context c) {
        appCtx = c.getApplicationContext();
        if (monitorStarted) return;
        monitorStarted = true;
        try {
            PowerManager pm = appCtx.getSystemService(PowerManager.class);
            screenOn = pm == null || pm.isInteractive();
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            if (Build.VERSION.SDK_INT >= 33) {
                appCtx.registerReceiver(SCREEN_RX, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                appCtx.registerReceiver(SCREEN_RX, f);
            }
        } catch (RuntimeException ignored) { }
        evaluateAndApply(appCtx);
        if (screenOn) {
            MAIN.removeCallbacks(POLL_TICK);
            MAIN.postDelayed(POLL_TICK, 1000L);
        }
    }

    static void tickForeground(Context c) {
        String fg = detectForegroundPackage(c);
        if (fg != null && !fg.isEmpty()) {
            lastForegroundPkg = fg;
            SmartVpnManager.observeForegroundApp(c, fg);
        }
        evaluateAndApply(c);
    }

    static void evaluateAndApply(Context c) {
        if (c == null) return;
        String pkg = lastForegroundPkg;
        boolean isGame = isAndroidGameCategory(c, pkg);
        String target = PerformancePolicy.resolveProfile(
                globalMode(c), appOverride(c, pkg), pkg, isGame, localLlmActive, screenOn);
        if (!target.equals(lastAppliedProfile)) {
            lastAppliedProfile = target;
            dispatchHardwareProfile(target);
        }
    }

    private static void dispatchHardwareProfile(final String profile) {
        IO.execute(new Runnable() {
            @Override public void run() {
                // Persist fallback profile file so daemon re-applies cleanly after restart.
                try {
                    File f = new File(PROFILE_FILE);
                    FileOutputStream fos = new FileOutputStream(f);
                    try {
                        fos.write((profile + "\n").getBytes(StandardCharsets.UTF_8));
                    } finally {
                        fos.close();
                    }
                } catch (Exception ignored) { }

                // Instant <0.1ms datagram wakeup to glitchos_perfd.
                LocalSocket sock = new LocalSocket(LocalSocket.SOCKET_DGRAM);
                try {
                    sock.connect(new LocalSocketAddress(SOCK_PATH, LocalSocketAddress.Namespace.FILESYSTEM));
                    OutputStream out = sock.getOutputStream();
                    out.write(profile.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                } catch (Exception ignored) {
                } finally {
                    try { sock.close(); } catch (Exception ignored) { }
                }
            }
        });
    }

    private static String detectForegroundPackage(Context c) {
        try {
            UsageStatsManager usm = c.getSystemService(UsageStatsManager.class);
            if (usm == null) return lastForegroundPkg;
            long now = System.currentTimeMillis();
            UsageEvents events = usm.queryEvents(now - 6500L, now);
            if (events == null) return lastForegroundPkg;
            UsageEvents.Event ev = new UsageEvents.Event();
            String latest = lastForegroundPkg;
            while (events.hasNextEvent()) {
                events.getNextEvent(ev);
                if (ev.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED && ev.getPackageName() != null) {
                    latest = ev.getPackageName();
                }
            }
            return latest;
        } catch (RuntimeException e) {
            return lastForegroundPkg;
        }
    }

    private static boolean isAndroidGameCategory(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            ApplicationInfo info = c.getPackageManager().getApplicationInfo(pkg, 0);
            if (info.category == ApplicationInfo.CATEGORY_GAME) return true;
            if ((info.flags & ApplicationInfo.FLAG_IS_GAME) != 0) return true;
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { }
        return false;
    }

    static String readHardwareClockSummary() {
        String activeLine = readFirstLine(ACTIVE_FILE);
        String curKhz = readFirstLine(CPU4_CUR);
        String maxKhz = readFirstLine(CPU4_MAX);
        String curGhz = formatKhz(curKhz);
        String maxGhz = formatKhz(maxKhz);
        if (!activeLine.isEmpty()) {
            String[] p = activeLine.split("\\s+");
            String prof = p.length > 0 ? PerformancePolicy.profileShortRu(p[0]) : PerformancePolicy.profileShortRu(activeProfile());
            String cap = p.length > 1 ? formatKhz(p[1]) : maxGhz;
            return prof + " · потолок " + cap + (curGhz.equals("—") ? "" : " (сейчас " + curGhz + ")");
        }
        return PerformancePolicy.profileShortRu(activeProfile())
                + (maxGhz.equals("—") ? "" : " · потолок " + maxGhz)
                + (curGhz.equals("—") ? "" : " (сейчас " + curGhz + ")");
    }

    static String readBigClockShort() {
        String cur = formatKhz(readFirstLine(CPU4_CUR));
        String cap = formatKhz(readFirstLine(CPU4_MAX));
        if ("—".equals(cur) && "—".equals(cap)) return PerformancePolicy.profileShortRu(activeProfile());
        return cur + " / " + cap;
    }

    private static String formatKhz(String raw) {
        if (raw == null || raw.isEmpty()) return "—";
        try {
            long khz = Long.parseLong(raw.trim());
            if (khz <= 0) return "—";
            return String.format(java.util.Locale.US, "%.2f ГГц", khz / 1_000_000.0);
        } catch (NumberFormatException e) {
            return "—";
        }
    }

    private static String readFirstLine(String path) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader(path));
            String line = br.readLine();
            return line == null ? "" : line.trim();
        } catch (Exception e) {
            return "";
        } finally {
            if (br != null) { try { br.close(); } catch (Exception ignored) { } }
        }
    }
}
