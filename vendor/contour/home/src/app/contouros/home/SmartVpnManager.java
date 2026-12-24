package app.contouros.home;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.TrafficStats;
import android.net.VpnService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Manages built-in VPN proxy profiles, per-app split-tunnel routing list, and automatic
 * detection/suggestion of apps that fail to open over normal direct internet.
 */
final class SmartVpnManager {
    private static final String PREFS = "glitchos_smart_vpn_v1";
    private static final String KEY_PROFILES = "profiles_json";
    private static final String KEY_ACTIVE_IDX = "active_index";
    private static final String KEY_ENABLED = "vpn_enabled";
    private static final String KEY_PER_APP_ONLY = "per_app_only";
    private static final String KEY_ALLOWED_APPS = "allowed_apps";
    private static final String KEY_FAILED_SUGGESTED = "failed_suggested_apps";
    private static final String KEY_AUTO_ADD_FAILED = "auto_add_failed_apps";
    private static final String KEY_LAST_NON_HOME_PKG = "last_non_home_pkg";
    private static final String CHANNEL_VPN = "glitchos_smart_vpn";
    private static final int NOTIF_VPN_SUGGEST = 2077;

    // Transient foreground traffic probe state
    private static String trackedPkg = "";
    private static int trackedUid = -1;
    private static long trackedStartMs;
    private static long trackedStartTx;
    private static long trackedStartRx;
    private static final Set<String> notifiedThisBoot = new HashSet<>();

    private SmartVpnManager() { }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static List<VpnPolicy.Profile> profiles(Context c) {
        String raw = prefs(c).getString(KEY_PROFILES, "");
        List<VpnPolicy.Profile> out = new ArrayList<>();
        if (!raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    VpnPolicy.Profile p = new VpnPolicy.Profile(
                            o.optString("name", ""),
                            o.optString("protocol", VpnPolicy.PROTO_SOCKS5),
                            o.optString("host", ""),
                            o.optInt("port", 1080),
                            o.optString("username", ""),
                            o.optString("password", ""));
                    if (p.isValid()) out.add(p);
                }
            } catch (JSONException ignored) { }
        }
        return out;
    }

    static void saveProfiles(Context c, List<VpnPolicy.Profile> list, int activeIndex) {
        JSONArray arr = new JSONArray();
        for (VpnPolicy.Profile p : list) {
            if (!p.isValid()) continue;
            try {
                arr.put(new JSONObject()
                        .put("name", p.name)
                        .put("protocol", p.protocol)
                        .put("host", p.host)
                        .put("port", p.port)
                        .put("username", p.username)
                        .put("password", p.password));
            } catch (JSONException ignored) { }
        }
        int clamped = list.isEmpty() ? 0 : Math.max(0, Math.min(activeIndex, list.size() - 1));
        prefs(c).edit().putString(KEY_PROFILES, arr.toString()).putInt(KEY_ACTIVE_IDX, clamped).apply();
    }

    static int activeIndex(Context c) {
        List<VpnPolicy.Profile> list = profiles(c);
        if (list.isEmpty()) return -1;
        int idx = prefs(c).getInt(KEY_ACTIVE_IDX, 0);
        return (idx < 0 || idx >= list.size()) ? 0 : idx;
    }

    static VpnPolicy.Profile activeProfile(Context c) {
        List<VpnPolicy.Profile> list = profiles(c);
        int idx = activeIndex(c);
        return (idx >= 0 && idx < list.size()) ? list.get(idx) : null;
    }

    static void addProfile(Context c, VpnPolicy.Profile profile) {
        if (profile == null || !profile.isValid()) return;
        List<VpnPolicy.Profile> list = profiles(c);
        list.add(profile);
        saveProfiles(c, list, list.size() - 1);
    }

    static void removeProfile(Context c, int index) {
        List<VpnPolicy.Profile> list = profiles(c);
        if (index < 0 || index >= list.size()) return;
        list.remove(index);
        saveProfiles(c, list, Math.max(0, index - 1));
        if (list.isEmpty() && isEnabled(c)) {
            setEnabled(c, false);
        }
    }

    static boolean isEnabled(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ENABLED, on).apply();
        Intent i = new Intent(c, GlitchVpnService.class);
        i.setAction(on ? GlitchVpnService.ACTION_START : GlitchVpnService.ACTION_STOP);
        try { c.startService(i); } catch (RuntimeException ignored) { }
    }

    static void reloadIfRunning(Context c) {
        if (!isEnabled(c)) return;
        Intent i = new Intent(c, GlitchVpnService.class).setAction(GlitchVpnService.ACTION_RELOAD);
        try { c.startService(i); } catch (RuntimeException ignored) { }
    }

    static boolean isPerAppOnly(Context c) {
        return prefs(c).getBoolean(KEY_PER_APP_ONLY, true);
    }

    static void setPerAppOnly(Context c, boolean perAppOnly) {
        prefs(c).edit().putBoolean(KEY_PER_APP_ONLY, perAppOnly).apply();
        reloadIfRunning(c);
    }

    static boolean isAutoAddFailedApps(Context c) {
        return prefs(c).getBoolean(KEY_AUTO_ADD_FAILED, false);
    }

    static void setAutoAddFailedApps(Context c, boolean auto) {
        prefs(c).edit().putBoolean(KEY_AUTO_ADD_FAILED, auto).apply();
    }

    static Set<String> allowedApps(Context c) {
        return new HashSet<>(prefs(c).getStringSet(KEY_ALLOWED_APPS, Collections.<String>emptySet()));
    }

    static void setAppRouted(Context c, String pkg, boolean routed) {
        if (pkg == null || pkg.isEmpty() || pkg.equals(c.getPackageName())) return;
        Set<String> set = allowedApps(c);
        if (routed) set.add(pkg);
        else set.remove(pkg);
        Set<String> failed = failedSuggestedApps(c);
        if (routed) failed.remove(pkg);
        prefs(c).edit()
                .putStringSet(KEY_ALLOWED_APPS, set)
                .putStringSet(KEY_FAILED_SUGGESTED, failed)
                .apply();
        reloadIfRunning(c);
    }

    static Set<String> failedSuggestedApps(Context c) {
        return new HashSet<>(prefs(c).getStringSet(KEY_FAILED_SUGGESTED, Collections.<String>emptySet()));
    }

    static void clearFailedSuggestions(Context c) {
        prefs(c).edit().putStringSet(KEY_FAILED_SUGGESTED, Collections.<String>emptySet()).apply();
    }

    static String lastNonHomePackage(Context c) {
        return prefs(c).getString(KEY_LAST_NON_HOME_PKG, "");
    }

    static String statusSummary(Context c) {
        VpnPolicy.Profile prof = activeProfile(c);
        int count = allowedApps(c).size();
        int failed = failedSuggestedApps(c).size();
        if (prof == null) return "VPN-профиль не добавлен · нажми, чтобы добавить";
        String state = GlitchVpnService.isRunning() ? "Активен" : (isEnabled(c) ? "Ожидание" : "Выключен");
        String routing = isPerAppOnly(c)
                ? (count > 0 ? "через VPN: " + count + " прил." : "выбери приложения")
                : "все приложения";
        return state + " · " + prof.name + " (" + routing + ")"
                + (failed > 0 ? " · не открылись: " + failed : "");
    }

    /**
     * Called every ~2.5s while screen is ON by PerformanceGovernor.
     * Detects internet apps that repeatedly transmit SYN/TLS bytes with almost zero RX response
     * over normal direct internet, marks them as failed-to-open, and optionally adds them to VPN.
     */
    static void observeForegroundApp(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.equals(c.getPackageName())
                || pkg.equals("com.android.systemui") || pkg.equals("com.android.settings")) {
            return;
        }
        prefs(c).edit().putString(KEY_LAST_NON_HOME_PKG, pkg).apply();

        if (!hasValidatedInternet(c)) return;
        if (allowedApps(c).contains(pkg)) return;

        int uid = resolveInternetAppUid(c, pkg);
        if (uid < 10000) return;

        long now = System.currentTimeMillis();
        long tx = TrafficStats.getUidTxBytes(uid);
        long rx = TrafficStats.getUidRxBytes(uid);
        if (tx == TrafficStats.UNSUPPORTED || rx == TrafficStats.UNSUPPORTED) return;

        if (!pkg.equals(trackedPkg) || uid != trackedUid) {
            trackedPkg = pkg;
            trackedUid = uid;
            trackedStartMs = now;
            trackedStartTx = tx;
            trackedStartRx = rx;
            return;
        }

        long dt = now - trackedStartMs;
        long dTx = tx - trackedStartTx;
        long dRx = rx - trackedStartRx;
        if (VpnPolicy.looksLikeStalledConnection(dTx, dRx, dt)) {
            markFailedToOpen(c, pkg);
            trackedStartMs = now + 30000L; // cooldown before re-evaluating same app
            trackedStartTx = tx;
            trackedStartRx = rx;
        } else if (dRx >= 2048L) {
            // App loaded normally over direct internet; reset probe baseline.
            trackedStartMs = now;
            trackedStartTx = tx;
            trackedStartRx = rx;
        }
    }

    static void markFailedToOpen(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.equals(c.getPackageName())) return;
        String label = appLabel(c, pkg);
        Set<String> failed = failedSuggestedApps(c);
        failed.add(pkg);
        prefs(c).edit().putStringSet(KEY_FAILED_SUGGESTED, failed).apply();

        if (isAutoAddFailedApps(c) && activeProfile(c) != null) {
            setAppRouted(c, pkg, true);
            if (!isEnabled(c) && VpnService.prepare(c) == null) {
                setEnabled(c, true);
            }
            CareReceiver.postHint(c, "«" + label + "» не открылось напрямую — добавила в VPN.");
            return;
        }

        if (notifiedThisBoot.add(pkg)) {
            postVpnSuggestionNotification(c, pkg, label);
        }
    }

    private static void postVpnSuggestionNotification(Context c, String pkg, String label) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL_VPN, "Умный VPN MintGlitchØS", NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(ch);

            Intent addIntent = new Intent(c, CareReceiver.class)
                    .setAction(CareReceiver.ACTION_VPN_ADD_APP)
                    .putExtra("pkg", pkg);
            PendingIntent addPi = PendingIntent.getBroadcast(c, Math.abs(pkg.hashCode()) % 10000 + 5000,
                    addIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Intent openSettings = HomeSettingsActivity.page(c, "network");
            PendingIntent openPi = PendingIntent.getActivity(c, NOTIF_VPN_SUGGEST,
                    openSettings, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Notification n = new Notification.Builder(c, CHANNEL_VPN)
                    .setSmallIcon(R.drawable.ic_contour)
                    .setContentTitle("Не открывается «" + label + "»?")
                    .setContentText("Через обычный интернет нет ответа. Пустить через VPN?")
                    .setContentIntent(openPi)
                    .addAction(new Notification.Action.Builder(null, "Пустить через VPN", addPi).build())
                    .setAutoCancel(true)
                    .build();
            nm.notify(NOTIF_VPN_SUGGEST, n);
        } catch (SecurityException ignored) { }
    }

    private static boolean hasValidatedInternet(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            if (cm == null) return false;
            Network net = cm.getActiveNetwork();
            NetworkCapabilities caps = net == null ? null : cm.getNetworkCapabilities(net);
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (SecurityException e) {
            return false;
        }
    }

    private static int resolveInternetAppUid(Context c, String pkg) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
            if (pi.requestedPermissions == null) return -1;
            boolean hasInet = false;
            for (String perm : pi.requestedPermissions) {
                if (android.Manifest.permission.INTERNET.equals(perm)) { hasInet = true; break; }
            }
            return hasInet && pi.applicationInfo != null ? pi.applicationInfo.uid : -1;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return -1;
        }
    }

    static String appLabel(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }
}
