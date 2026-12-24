package app.contouros.home;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.atomic.AtomicBoolean;

/** The verified model copy lives in credential-encrypted storage and is published by a single rename. */
final class DialogModel {
    // Do not relocate the existing 4B file. A missing preference on older installations means 4B.
    static final String NAME = ModelCatalog.Q4.filename;
    private static final String KEY = "selected";
    private static final long FREE_DISK_RESERVE = 128L << 20;
    private static final AtomicBoolean importing = new AtomicBoolean();
    interface Listener { void finished(String message); }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("assistant_dialog_model_v1", Context.MODE_PRIVATE);
    }

    static java.util.Set<String> protectedPackages(Context context) {
        // An unavailable list is distinct from a confirmed empty list.
        return prefs(context).getStringSet("cache_protected_packages_v1", null);
    }

    static void setProtectedPackages(Context context, java.util.Set<String> packages) {
        prefs(context).edit().putStringSet("cache_protected_packages_v1",
                new java.util.HashSet<>(packages)).apply();
    }

    private static File copy(Context context, ModelCatalog model) {
        return new File(context.getNoBackupFilesDir(), model.filename);
    }

    static boolean present(Context context, ModelCatalog model) {
        if (model == null) return false;
        File f = copy(context, model);
        return f.isFile() && f.length() == model.bytes;
    }

    static ModelCatalog active(Context context) {
        ModelCatalog selected;
        try {
            selected = ModelCatalog.named(prefs(context).getString(KEY, NAME));
        } catch (ClassCastException e) { return null; }
        return present(context, selected) ? selected : null;
    }

    static File file(Context context) {
        ModelCatalog model = active(context);
        return model == null ? null : copy(context, model);
    }

    static boolean installed(Context context) { return active(context) != null; }
    static boolean importing() { return importing.get(); }

    // Selection and deletion run only on the main thread. The import worker never changes selection.
    private static boolean persist(Context context, ModelCatalog model) {
        SharedPreferences store = prefs(context);
        ModelCatalog previous = active(context);
        if (store.edit().putString(KEY, model == null ? "" : model.filename).commit()) return true;
        // A failed commit may already have changed the in-memory preference.
        store.edit().putString(KEY, previous == null ? "" : previous.filename).apply();
        return false;
    }

    static String select(Context context, ModelCatalog model) {
        if (importing()) return "Дождись завершения копирования.";
        if (!present(context, model)) return "Добавь проверенный файл модели заново.";
        if (!persist(context, model)) return "Не удалось сохранить выбор модели.";
        return "Выбрана Qwen3.5 " + model.label + ".";
    }

    static String remove(Context context, ModelCatalog model) {
        if (importing()) return "Дождись завершения копирования.";
        if (!present(context, model)) return "Копия не найдена.";
        boolean current = active(context) == model;
        if (current && !persist(context, null)) return "Не удалось снять выбор. Копия сохранена.";
        if (!copy(context, model).delete()) {
            if (current && !persist(context, model)) return "Копия осталась. Выбери модель заново.";
            return "Не удалось удалить копию.";
        }
        return current ? "Копия удалена. Выбери модель для работы без сети." : "Копия удалена.";
    }

    static String powerRestriction(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        if (power.getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_SEVERE)
            return "Телефон нагрелся. Продолжим разговор, когда он остынет.";
        if (power.isPowerSaveMode()) return "Локальная модель отдыхает, пока включено энергосбережение.";
        return null;
    }

    static String memoryRestriction(Context context, ModelCatalog model) {
        // Model details are read-only, including for an unselected candidate.
        return memoryRestriction(context, model, null);
    }

    static String beforeGeneration(Context context, ModelCatalog model) {
        Context app = context.getApplicationContext();
        // Real app contexts always use the guarded ActivityManager adapter. A
        // non-Application context may supply the host test's synthetic memory source.
        ModelCatalog.CacheTrim candidate = app instanceof android.app.Application
                ? new CacheTrimProvider(app)
                : app instanceof ModelCatalog.CacheTrim ? (ModelCatalog.CacheTrim) app : null;
        return memoryRestriction(context, model, candidate);
    }

    private static String memoryRestriction(Context context, ModelCatalog model, ModelCatalog.CacheTrim candidate) {
        if (model == null) return "Выбери локальную модель в меню Мяты.";
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        if (manager == null) return "Не могу проверить доступную память.";
        manager.getMemoryInfo(info);
        if (model.requestTrim(info.availMem, info.threshold, info.lowMemory, candidate)) {
            // At most one request, never credit estimated or pending savings.
            manager.getMemoryInfo(info);
        }
        if (model.canStart(info.availMem, info.threshold, info.lowMemory)) return null;
        String reason = info.lowMemory ? "Android сообщает о нехватке оперативной памяти."
                : "Свободно " + ModelCatalog.gb(info.availMem) + " оперативной памяти. Для "
                + model.label + " нужно больше " + ModelCatalog.gb(model.requiredRam(info.threshold)) + ".";
        return reason + " Попробуй позже или выбери другую модель.";
    }

    static boolean memoryAvailable(Context context) {
        return memoryRestriction(context, active(context)) == null;
    }

    static void importFile(Context context, Uri uri, Listener listener) {
        if (!importing.compareAndSet(false, true)) { listener.finished("Модель уже копируется."); return; }
        Context app = context.getApplicationContext();
        new Thread(() -> {
            String result;
            try {
                result = copyVerified(app, uri);
            } catch (IOException | RuntimeException | NoSuchAlgorithmException e) {
                result = "Не удалось скопировать модель. Проверь файл и свободное место.";
            } finally {
                importing.set(false);
            }
            String message = result;
            new Handler(Looper.getMainLooper()).post(() -> listener.finished(message));
        }, "glitchos-model-import").start();
    }

    private static String copyVerified(Context app, Uri uri) throws IOException, NoSuchAlgorithmException {
        File dir = app.getNoBackupFilesDir();
        // Reuse the old temporary path so a killed import never strands another full copy.
        File partial = new File(dir, NAME + ".part");
        String mismatch = "Файл не совпал с проверенными моделями Qwen3.5. Проверь версию GGUF.";
        try {
            if (partial.exists() && !partial.delete()) throw new IOException("partial");
            if (dir.getUsableSpace() < ModelCatalog.Q4.bytes + FREE_DISK_RESERVE)
                return "Для самой маленькой модели освободи хотя бы 3,2 ГБ.";
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            long total = 0;
            long max = ModelCatalog.maxBytes();
            try (InputStream in = app.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(partial)) {
                if (in == null) throw new IOException("open");
                byte[] chunk = new byte[256 * 1024];
                int n;
                while ((n = in.read(chunk)) != -1) {
                    if (n == 0) throw new IOException("empty read");
                    if (total + n > max) return mismatch;
                    if ((total >> 25) != ((total + n) >> 25) && dir.getUsableSpace() < FREE_DISK_RESERVE)
                        return "Не хватает места для полной копии модели.";
                    hash.update(chunk, 0, n);
                    out.write(chunk, 0, n);
                    total += n;
                }
                out.getFD().sync();
            }
            ModelCatalog verified = ModelCatalog.identify(total, hash.digest());
            if (verified == null) return mismatch;
            if (partial.length() != total || !partial.renameTo(copy(app, verified)))
                throw new IOException("rename");
            return "Копия " + verified.label + " готова."
                    + (active(app) == verified ? "" : " Чтобы выбрать её, нажми на имя Мяты и открой «Модели».");
        } finally {
            if (partial.exists()) partial.delete();
        }
    }
}
