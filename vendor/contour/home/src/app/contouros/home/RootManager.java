package app.contouros.home;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** Native KernelSU-Next integration: seeds bundled manager into /data/app once and opens it from System Settings. */
final class RootManager {
    static final String KSUN_PACKAGE = "com.rifsxd.ksunext";
    static final String BUNDLED_APK = "/product/etc/glitchos/KernelSU-Next.apk";
    private static final String PREF_SEEDED = "ksun_seeded_v1";
    private static final String ACTION_INSTALL_DONE = "app.contouros.home.ACTION_KSUN_INSTALL_DONE";

    private RootManager() { }

    static boolean isManagerInstalled(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(KSUN_PACKAGE, 0);
            return pi != null && pi.applicationInfo != null && pi.applicationInfo.enabled;
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            return false;
        }
    }

    static boolean hasBundledApk() {
        return new File(BUNDLED_APK).isFile();
    }

    /** Seed the official KernelSU-Next Manager into /data/app once so kernel throne_tracker crowns it. */
    static void seedOnBootIfNeeded(final Context c) {
        SharedPreferences p = CareReceiver.prefs(c);
        if (p.getBoolean(PREF_SEEDED, false) || !hasBundledApk()) return;
        p.edit().putBoolean(PREF_SEEDED, true).apply();
        if (isManagerInstalled(c)) return;
        final Context app = c.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                installBundledManager(app);
            }
        }, "ksun-seed");
        t.setDaemon(true);
        t.start();
    }

    static boolean installBundledManager(Context c) {
        File apk = new File(BUNDLED_APK);
        if (!apk.isFile()) return false;
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.Session session = null;
        int sessionId = -1;
        try {
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(KSUN_PACKAGE);
            params.setSize(apk.length());
            sessionId = installer.createSession(params);
            session = installer.openSession(sessionId);
            InputStream in = new FileInputStream(apk);
            try {
                OutputStream out = session.openWrite("ksun.apk", 0, apk.length());
                try {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                    session.fsync(out);
                } finally {
                    out.close();
                }
            } finally {
                in.close();
            }
            Intent done = new Intent(ACTION_INSTALL_DONE).setPackage(c.getPackageName());
            PendingIntent pi = PendingIntent.getBroadcast(c, 904, done,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            session.commit(pi.getIntentSender());
            session.close();
            session = null;
            return true;
        } catch (Exception e) {
            if (session != null) {
                try { session.abandon(); } catch (Exception ignored) { }
                try { session.close(); } catch (Exception ignored) { }
            } else if (sessionId >= 0) {
                try { installer.abandonSession(sessionId); } catch (Exception ignored) { }
            }
            return false;
        }
    }

    static void openOrInstall(final Context c) {
        if (isManagerInstalled(c)) {
            Intent launch = c.getPackageManager().getLaunchIntentForPackage(KSUN_PACKAGE);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    c.startActivity(launch);
                    return;
                } catch (RuntimeException ignored) { }
            }
            Toast.makeText(c, "Не удалось открыть KernelSU-Next", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!hasBundledApk()) {
            Toast.makeText(c, "Встроенный APK KernelSU-Next не найден", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(c, "Устанавливаю встроенный менеджер KernelSU-Next…", Toast.LENGTH_LONG).show();
        final Context app = c.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                final boolean ok = installBundledManager(app);
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(app, ok
                                ? "KernelSU-Next установлен — нажми ещё раз, чтобы открыть"
                                : "Не удалось установить KernelSU-Next", Toast.LENGTH_LONG).show();
                    }
                });
            }
        }, "ksun-install");
        t.setDaemon(true);
        t.start();
    }
}
