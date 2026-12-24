package app.contouros.home;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.io.File;

/**
 * 3-Choice Root & Modules manager:
 * 0 = KernelSU-Next (in-kernel), 1 = No Root (managers disabled/not auto-seeded), 2 = Magisk v31.1 (+ addon.d).
 */
final class RootManager {
    static final String KSUN_PACKAGE = "com.rifsxd.ksunext";
    static final String MAGISK_PACKAGE = "com.topjohnwu.magisk";
    static final String BUNDLED_KSUN_APK = "/product/etc/glitchos/KernelSU-Next.apk";
    static final String BUNDLED_MAGISK_APK = "/product/etc/glitchos/Magisk.apk";
    private static final String PREF_SEEDED = "ksun_seeded_v2";
    private static final File STATUS_FILE = new File("/data/misc/glitchos-root/root_status");

    interface RootCallback {
        void onResult(String status);
    }

    static void applyRootModeAsync(final android.app.Activity c, final int choice, final RootCallback cb) {
        final String cmd = MintRootTransition.command(choice);
        if (cmd == null) { cb.onResult("ERR_ROOT_STATE"); return; }
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            long beforeMod = STATUS_FILE.exists() ? STATUS_FILE.lastModified() : 0L;
            if (!ScreenContextCapture.sendPerfdCommand(cmd)) {
                if (cb != null) main.post(() -> cb.onResult("ERR_PERFD"));
                return;
            }
            String finalStatus = "ERR_TIMEOUT";
            for (int i = 0; i < 50; i++) {
                try { Thread.sleep(500L); } catch (InterruptedException ignored) { break; }
                String cur = readRootStatus();
                boolean updated = STATUS_FILE.exists() && STATUS_FILE.lastModified() > beforeMod;
                if (updated && MintRootTransition.accepts(choice, cur)) {
                    finalStatus = cur;
                    break;
                }
            }
            final String out = finalStatus;
            main.post(() -> {
                if (c.isFinishing() || c.isDestroyed()) return;
                if (MintRootTransition.asks(choice, out)) {
                    confirmTransition(c, choice, out, cb);
                } else {
                    if (MintRootTransition.active(out) == choice) {
                        ChoiceProfile.set(c, ChoiceProfile.CAT_ROOT, choice);
                    }
                    cb.onResult(out);
                }
            });
        }, "mintglitch-root-ctl").start();
    }

    private static void confirmTransition(android.app.Activity c, int target, String expected,
            RootCallback cb) {
        String operation = target == ChoiceProfile.CUSTOM ? "Установить Magisk"
                : target == ChoiceProfile.QUALITY ? "Вернуть чистый boot и включить KernelSU-Next"
                : "Вернуть чистый boot и отключить root";
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(c)
                .setTitle(operation + "?")
                .setMessage("Телефон перезагрузится в Recovery без меню и сразу вернётся в Android. "
                        + "Доступ к устройству временно прервётся. Не отключай питание.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Перезагрузить", (d, which) -> {
                    android.app.KeyguardManager lock = c.getSystemService(android.app.KeyguardManager.class);
                    if (lock == null || lock.isKeyguardLocked() || lock.isDeviceLocked()
                            || !expected.equals(readRootStatus())) {
                        cb.onResult("ERR_ROOT_STATE");
                        return;
                    }
                    Intent request = new Intent("android.intent.action.MINT41_TRANSITION")
                            .setPackage("android").putExtra("target", target)
                            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY);
                    try {
                        c.sendOrderedBroadcast(request, null, android.app.BroadcastOptions.makeBasic()
                                .setShareIdentityEnabled(true).toBundle(), new android.content.BroadcastReceiver() {
                                    @Override public void onReceive(Context context, Intent i) {
                                        if (getResultCode() != android.app.Activity.RESULT_OK) {
                                            cb.onResult("ERR_RECOVERY_REQUEST");
                                        }
                                    }
                                }, null, android.app.Activity.RESULT_CANCELED, null, null);
                    } catch (RuntimeException e) {
                        cb.onResult("ERR_RECOVERY_REQUEST");
                    }
                }).show();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }

    static String readRootStatus() {
        if (!STATUS_FILE.isFile()) return "";
        try (java.io.FileInputStream fis = new java.io.FileInputStream(STATUS_FILE)) {
            byte[] buf = new byte[128];
            int n = fis.read(buf);
            return n <= 0 ? "" : new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8).trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    static String statusLabelRu(String status) {
        if ("OK_KSU_ACTIVE".equals(status)) return "KernelSU-Next активен (ручной патч не нужен).";
        if ("OK_MAGISK_ACTIVE".equals(status)) return "Magisk 31.1 активен.";
        if ("OK_NONE_ACTIVE".equals(status)) return "Режим «Без Root» активен.";
        if ("ERR_BOOT_ACCESS".equals(status)) return "Установка Magisk недоступна. Текущий режим сохранён.";
        if ("ERR_MAGISK_UNCONFIRMED".equals(status)) return "Не удалось проверить состояние Magisk.";
        if ("ERR_BOOT_RESTORE".equals(status)) return "Не удалось подтвердить восстановление загрузочного образа.";
        if ("ERR_RECOVERY_REQUEST".equals(status)) return "Не удалось назначить перезагрузку в Recovery.";
        if ("ERR_RECOVERY_UNCONFIRMED".equals(status)) return "Нет подтверждения от Recovery. Переключение заблокировано.";
        if ("ERR_RECOVERY_PENDING".equals(status)) return "Уже есть задание для Recovery.";
        if ("ERR_RECOVERY_FAILED".equals(status)) return "Recovery не подтвердил смену режима.";
        return "Не получилось применить Root: " + status;
    }

    private RootManager() { }

    static boolean isInstalled(Context c, String pkg) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(pkg, 0);
            return pi != null && pi.applicationInfo != null && pi.applicationInfo.enabled;
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            return false;
        }
    }

    static boolean isManagerInstalled(Context c) { return isInstalled(c, KSUN_PACKAGE); }
    static boolean isMagiskInstalled(Context c) { return isInstalled(c, MAGISK_PACKAGE); }
    static boolean hasBundledApk() { return new File(BUNDLED_KSUN_APK).isFile(); }
    static boolean hasBundledMagisk() { return new File(BUNDLED_MAGISK_APK).isFile(); }
    static boolean hasMagiskAddonD() { return new File("/system/addon.d/99-magisk.sh").isFile(); }

    /** Respects user's 3-choice root preference: never auto-seeds root manager in No-Root mode. */
    static void seedOnBootIfNeeded(final Context c) {
        if (MintRootTransition.active(readRootStatus()) != ChoiceProfile.QUALITY) return;
        SharedPreferences p = CareReceiver.prefs(c);
        if (p.getBoolean(PREF_SEEDED, false) || !hasBundledApk()) return;
        if (isManagerInstalled(c)) {
            p.edit().putBoolean(PREF_SEEDED, true).apply();
            return;
        }
        final Context app = c.getApplicationContext();
        AppChoiceInstaller.installApkAsync(app, new File(BUNDLED_KSUN_APK), KSUN_PACKAGE, new AppChoiceInstaller.Callback() {
            @Override public void onResult(boolean ok, String msg) {
                if (ok) CareReceiver.prefs(app).edit().putBoolean(PREF_SEEDED, true).apply();
            }
        });
    }

    static void openOrInstall(final Context c) {
        openOrInstallPkg(c, KSUN_PACKAGE, BUNDLED_KSUN_APK, "KernelSU-Next");
    }

    static void openOrInstallMagisk(final Context c) {
        openOrInstallPkg(c, MAGISK_PACKAGE, BUNDLED_MAGISK_APK, "Magisk");
    }

    static void openOrInstallPkg(final Context c, final String pkg, final String apkPath, final String label) {
        if (isInstalled(c, pkg)) {
            Intent launch = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { c.startActivity(launch); return; } catch (RuntimeException ignored) { }
            }
            Toast.makeText(c, "Не удалось открыть " + label, Toast.LENGTH_SHORT).show();
            return;
        }
        File apk = new File(apkPath);
        if (!apk.isFile()) {
            Toast.makeText(c, "Встроенный APK " + label + " не найден", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(c, "Устанавливаю встроенный " + label + "…", Toast.LENGTH_SHORT).show();
        final Context app = c.getApplicationContext();
        AppChoiceInstaller.installApkAsync(app, apk, pkg, new AppChoiceInstaller.Callback() {
            @Override public void onResult(final boolean ok, final String msg) {
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override public void run() { Toast.makeText(app, msg, Toast.LENGTH_LONG).show(); }
                });
            }
        });
    }

    /** Applies No-Root preference cleanly: disables/uninstalls managers; honestly notes kernel state. */
    static String applyNoRootMode(Context c) {
        boolean anyChanged = false;
        if (isInstalled(c, KSUN_PACKAGE)) {
            AppChoiceInstaller.setPackageEnabled(c, KSUN_PACKAGE, false);
            anyChanged = true;
        }
        if (isInstalled(c, MAGISK_PACKAGE)) {
            AppChoiceInstaller.setPackageEnabled(c, MAGISK_PACKAGE, false);
            anyChanged = true;
        }
        return anyChanged
                ? "Менеджеры Root отключены. Без выданных прав ни одно приложение не получает su. Для полностью чистого boot без KSU в ядре используй boot-unrooted."
                : "Режим «Без Root» активен: менеджеры не установлены и не ставятся автоматически.";
    }
}
