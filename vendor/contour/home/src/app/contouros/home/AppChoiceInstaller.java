package app.contouros.home;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Offline 3-Choice app/module installer & AyuGram Russian Vosk auto-provisioner.
 * All heavy packages live offline under /product/etc/glitchos/ and /vendor/etc/glitchos/.
 */
final class AppChoiceInstaller {
    static final String PKG_BRAVE = "com.brave.browser";
    static final String PKG_JELLY = "org.lineageos.jelly";
    static final String PKG_CHROME = "com.android.chrome";
    static final String PKG_YOUTUBE = "com.google.android.youtube";
    static final String PKG_RVX_NONROOT = "anddea.youtube";
    static final String PKG_GMSCORE_RVX = "app.revanced.android.gms";
    static final String PKG_AYUGRAM = "com.radolyn.ayugram";
    static final String PKG_TELEGRAM = "org.telegram.messenger";

    static final String APK_AYUGRAM = "/product/etc/glitchos/AyuGram.apk";
    static final String APK_GMSCORE_RVX = "/product/etc/glitchos/ReVanced-GmsCore.apk";
    static final String APK_NONROOT_RVX = "/product/etc/glitchos/NonRoot-RVX.apk";
    static final String ZIP_VOSK_RU = "/product/etc/glitchos/vosk-model-small-ru-0.22.zip";
    static final String ZIP_RVX_MODULE = "/vendor/etc/glitchos/revanced-module.zip";

    // Verified signer SHA-256 for NonRoot RVX (from real-apk-comparison-522-524.md).
    static final String RVX_NONROOT_SIGNER_SHA256 =
            "637c226c67aec0cdbc6f49cd476d5247f999122606286273e16233a088b4";

    static final String[] GAPPS_PACKAGES = {
        "com.google.android.gms",
        "com.android.vending",
        "com.google.android.gsf",
        "com.google.android.syncadapters.contacts"
    };

    private static final String ACTION_INSTALL_RESULT = "app.contouros.home.ACTION_PKG_INSTALL_RESULT";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    interface Callback { void onResult(boolean ok, String message); }

    private AppChoiceInstaller() { }

    static boolean isInstalled(Context c, String pkg) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(pkg, 0);
            return pi != null && pi.applicationInfo != null && pi.applicationInfo.enabled;
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            return false;
        }
    }

    static boolean setPackageEnabled(Context c, String pkg, boolean enabled) {
        try {
            c.getPackageManager().setApplicationEnabledSetting(pkg,
                    enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0);
            return true;
        } catch (SecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    /** Switches Minimal Google Play <-> De-Googled live without wiping /data. */
    static String applyGappsEnabled(Context c, boolean enableGoogle) {
        int changed = 0;
        for (int i = 0; i < GAPPS_PACKAGES.length; i++) {
            if (setPackageEnabled(c, GAPPS_PACKAGES[i], enableGoogle)) changed++;
        }
        return enableGoogle
                ? "Google-сервисы включены (" + changed + " пакетов)."
                : "Google-сервисы заморожены (" + changed + " пакетов · режим без Google).";
    }

    /** Verifies APK certificate SHA-256 and monotonic versionCode before installing NonRoot RVX. */
    static boolean verifyNonRootRvxArchive(Context c, File apk) {
        try {
            PackageManager pm = c.getPackageManager();
            PackageInfo incoming = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                    PackageManager.GET_SIGNING_CERTIFICATES);
            if (incoming == null || !PKG_RVX_NONROOT.equals(incoming.packageName)) return false;
            if (incoming.signingInfo == null) return false;
            Signature[] sigs = incoming.signingInfo.getApkContentsSigners();
            if (sigs == null || sigs.length == 0) return false;
            String sha = sha256Hex(sigs[0].toByteArray());
            if (!RVX_NONROOT_SIGNER_SHA256.equalsIgnoreCase(sha)) return false;
            // Enforce monotonic versionCode if already installed (never weaken versionCode check).
            try {
                PackageInfo existing = pm.getPackageInfo(PKG_RVX_NONROOT, 0);
                if (existing != null && incoming.getLongVersionCode() < existing.getLongVersionCode()) {
                    return false;
                }
            } catch (PackageManager.NameNotFoundException ignored) { }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static void installApkAsync(final Context c, final File apk, final String expectedPkg, final Callback cb) {
        final Context app = c.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                final StringBuilder err = new StringBuilder();
                final boolean ok = installApkSync(app, apk, expectedPkg, err);
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        cb.onResult(ok, ok ? "Установлено: " + expectedPkg : err.toString());
                    }
                });
            }
        }, "glitchos-pkg-install");
        t.setDaemon(true);
        t.start();
    }

    /** Installs stock YouTube extracted directly from offline /vendor/etc/glitchos/revanced-module.zip! */
    static void installStockYoutubeOfflineAsync(final Context c, final Callback cb) {
        final Context app = c.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                File mod = new File(ZIP_RVX_MODULE);
                if (!mod.isFile()) {
                    post(cb, false, "Встроенный пакет YouTube не найден в /vendor/etc/glitchos/");
                    return;
                }
                File tmp = new File(app.getCacheDir(), "stock_youtube_base.apk");
                try {
                    if (!extractZipEntry(mod, "stock/base.apk", tmp)) {
                        post(cb, false, "В архиве не найден stock/base.apk");
                        return;
                    }
                    StringBuilder err = new StringBuilder();
                    boolean ok = installApkSync(app, tmp, PKG_YOUTUBE, err);
                    post(cb, ok, ok ? "Обычный YouTube установлен офлайн." : err.toString());
                } catch (IOException e) {
                    post(cb, false, "Ошибка распаковки YouTube: " + e.getMessage());
                } finally {
                    tmp.delete();
                }
            }
        }, "glitchos-stock-yt");
        t.setDaemon(true);
        t.start();
    }

    /** Installs NonRoot ReVanced + ReVanced GmsCore offline after explicit user MicroG consent. */
    static void installNonRootRevancedAsync(final Context c, final Callback cb) {
        final Context app = c.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                File gms = new File(APK_GMSCORE_RVX);
                File rvx = new File(APK_NONROOT_RVX);
                if (!gms.isFile() || !rvx.isFile()) {
                    post(cb, false, "Офлайн-пакеты ReVanced/GmsCore не найдены в /product/etc/glitchos/");
                    return;
                }
                if (!verifyNonRootRvxArchive(app, rvx)) {
                    post(cb, false, "Проверка подписи или versionCode NonRoot ReVanced не пройдена.");
                    return;
                }
                StringBuilder err = new StringBuilder();
                if (!isInstalled(app, PKG_GMSCORE_RVX)) {
                    if (!installApkSync(app, gms, PKG_GMSCORE_RVX, err)) {
                        post(cb, false, "Не удалось поставить ReVanced GmsCore: " + err);
                        return;
                    }
                }
                err.setLength(0);
                boolean ok = installApkSync(app, rvx, PKG_RVX_NONROOT, err);
                post(cb, ok, ok ? "YouTube ReVanced + ReVanced GmsCore установлены офлайн. Назначь ссылки YouTube в настройках." : err.toString());
            }
        }, "glitchos-nonroot-rvx");
        t.setDaemon(true);
        t.start();
    }

    /** Installs AyuGram offline AND pre-populates Russian Vosk RU model for offline voice transcription! */
    static void installAyuGramWithVoskRuAsync(final Context c, final Callback cb) {
        final Context app = c.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                File apk = new File(APK_AYUGRAM);
                if (!isInstalled(app, PKG_AYUGRAM)) {
                    if (!apk.isFile()) {
                        post(cb, false, "Встроенный AyuGram.apk не найден.");
                        return;
                    }
                    StringBuilder err = new StringBuilder();
                    if (!installApkSync(app, apk, PKG_AYUGRAM, err)) {
                        post(cb, false, "Не удалось установить AyuGram: " + err);
                        return;
                    }
                }
                boolean voskOk = provisionAyuGramVoskRu();
                post(cb, true, voskOk
                        ? "AyuGram установлен и русская офлайн-модель Vosk RU готова (без скачивания)."
                        : "AyuGram установлен. Запусти его один раз и повтори «Подготовить Vosk RU».");
            }
        }, "glitchos-ayugram-vosk");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Unpacks /product/etc/glitchos/vosk-model-small-ru-0.22.zip directly into AyuGram's exact
     * VoskRecognizer directory (/data/media/0/Android/data/com.radolyn.ayugram/files/Vosk Models/ru/).
     */
    static boolean provisionAyuGramVoskRu() {
        File zip = new File(ZIP_VOSK_RU);
        if (!zip.isFile()) return false;
        File[] roots = {
            new File("/data/media/0/Android/data/" + PKG_AYUGRAM + "/files/Vosk Models/ru"),
            new File("/storage/emulated/0/Android/data/" + PKG_AYUGRAM + "/files/Vosk Models/ru")
        };
        for (int i = 0; i < roots.length; i++) {
            File target = roots[i];
            if (new File(target, "am/final.mdl").isFile() && !new File(target, "model.zip").exists()) {
                return true;
            }
            if (unpackVoskModel(zip, target)) return true;
        }
        return false;
    }

    static boolean unpackVoskModel(File zipFile, File targetDir) {
        try {
            if (!targetDir.exists() && !targetDir.mkdirs()) return false;
            File marker = new File(targetDir, "model.zip");
            if (marker.exists()) marker.delete();
            String canonicalRoot = targetDir.getCanonicalPath() + File.separator;
            try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
                ZipEntry entry;
                byte[] buf = new byte[32768];
                while ((entry = zis.getNextEntry()) != null) {
                    String name = entry.getName();
                    int slash = name.indexOf('/');
                    if (slash >= 0) name = name.substring(slash + 1);
                    if (name.isEmpty()) continue;
                    File out = new File(targetDir, name);
                    if (!out.getCanonicalPath().startsWith(canonicalRoot)) continue;
                    if (entry.isDirectory()) {
                        out.mkdirs();
                    } else {
                        File parent = out.getParentFile();
                        if (parent != null) parent.mkdirs();
                        try (FileOutputStream fos = new FileOutputStream(out)) {
                            int n;
                            while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                        }
                        out.setReadable(true, false);
                    }
                }
            }
            return new File(targetDir, "am/final.mdl").isFile();
        } catch (IOException e) {
            return false;
        }
    }

    static void openLinkDefaults(Context c, String pkg) {
        Intent i = new Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:" + pkg));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(i); }
        catch (RuntimeException e) {
            try {
                c.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) { }
        }
    }

    static void openDefaultAppsSettings(Context c) {
        try {
            c.startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) { }
    }

    /** Blocking privileged PackageInstaller commit with real STATUS_SUCCESS verification. */
    private static boolean installApkSync(Context app, File apk, String expectedPkg, StringBuilder errOut) {
        if (!apk.isFile()) { errOut.append("Файл не найден"); return false; }
        PackageInstaller installer = app.getPackageManager().getPackageInstaller();
        PackageInstaller.Session session = null;
        int sessionId = -1;
        final String action = ACTION_INSTALL_RESULT + "." + System.nanoTime();
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean success = new AtomicBoolean(false);
        final AtomicReference<String> statusMsg = new AtomicReference<>("Тайм-аут установки");
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                int st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (st == PackageInstaller.STATUS_SUCCESS) {
                    success.set(true);
                } else {
                    String m = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    statusMsg.set("Код " + st + (m != null ? ": " + m : ""));
                }
                latch.countDown();
            }
        };
        try {
            IntentFilter f = new IntentFilter(action);
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(receiver, f);
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            if (expectedPkg != null && !expectedPkg.isEmpty()) params.setAppPackageName(expectedPkg);
            params.setSize(apk.length());
            sessionId = installer.createSession(params);
            session = installer.openSession(sessionId);
            try (InputStream in = new FileInputStream(apk);
                 OutputStream out = session.openWrite("base.apk", 0, apk.length())) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                session.fsync(out);
            }
            Intent done = new Intent(action).setPackage(app.getPackageName());
            PendingIntent pi = PendingIntent.getBroadcast(app, (int) (System.nanoTime() & 0x7fff), done,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            session.commit(pi.getIntentSender());
            session.close();
            session = null;
            latch.await(90, TimeUnit.SECONDS);
            if (!success.get()) errOut.append(statusMsg.get());
            return success.get();
        } catch (Exception e) {
            errOut.append(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            if (session != null) {
                try { session.abandon(); } catch (Exception ignored) { }
                try { session.close(); } catch (Exception ignored) { }
            } else if (sessionId >= 0) {
                try { installer.abandonSession(sessionId); } catch (Exception ignored) { }
            }
            return false;
        } finally {
            try { app.unregisterReceiver(receiver); } catch (RuntimeException ignored) { }
        }
    }

    private static boolean extractZipEntry(File zip, String entryName, File dest) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                if (entryName.equals(e.getName())) {
                    try (FileOutputStream fos = new FileOutputStream(dest)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                    }
                    return true;
                }
            }
        }
        return false;
    }

    private static String sha256Hex(byte[] data) {
        try {
            byte[] dig = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(dig.length * 2);
            for (int i = 0; i < dig.length; i++) {
                sb.append(String.format("%02x", dig[i] & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static void post(final Callback cb, final boolean ok, final String msg) {
        MAIN.post(new Runnable() {
            @Override public void run() { cb.onResult(ok, msg); }
        });
    }
}
