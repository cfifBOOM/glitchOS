package app.contouros.home;

import android.app.ActivityManager;
import android.content.Context;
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
    static final String NAME = "Qwen3.5-4B-Q4_K_M.gguf";
    static final long BYTES = 3032091584L;
    private static final String SHA = "217002fa8008ef4fc6d548353a3aebef055a96e6ff8e0e2c0953ef8254a89c14";
    private static final AtomicBoolean importing = new AtomicBoolean();
    interface Listener { void finished(String message); }

    static File file(Context context) { return new File(context.getNoBackupFilesDir(), NAME); }
    static boolean installed(Context context) { return file(context).length() == BYTES; }
    static boolean importing() { return importing.get(); }

    static String powerRestriction(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        if (power.getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_SEVERE)
            return "Телефон нагрелся. Продолжим разговор, когда он остынет.";
        if (power.isPowerSaveMode()) return "Локальная модель отдыхает, пока включено энергосбережение.";
        return null;
    }

    static boolean memoryAvailable(Context context) {
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        context.getSystemService(ActivityManager.class).getMemoryInfo(info);
        return !info.lowMemory && info.availMem > BYTES + Math.max(info.threshold, 512L << 20);
    }

    static void importFile(Context context, Uri uri, Listener listener) {
        if (!importing.compareAndSet(false, true)) { listener.finished("Модель уже копируется."); return; }
        Context app = context.getApplicationContext();
        new Thread(() -> {
            File target = file(app);
            File partial = new File(target.getParentFile(), NAME + ".part");
            String result;
            try {
                if (partial.exists() && !partial.delete()) throw new IOException("partial");
                if (target.getParentFile().getUsableSpace() < BYTES + (128L << 20)) {
                    result = "Для копирования освободи хотя бы 3,2 ГБ.";
                } else {
                    MessageDigest hash = MessageDigest.getInstance("SHA-256");
                    long total = 0;
                    try (InputStream in = app.getContentResolver().openInputStream(uri);
                         FileOutputStream out = new FileOutputStream(partial)) {
                        if (in == null) throw new IOException("open");
                        byte[] chunk = new byte[256 * 1024];
                        int n;
                        while ((n = in.read(chunk)) != -1) {
                            total += n;
                            if (total > BYTES) break;
                            hash.update(chunk, 0, n);
                            out.write(chunk, 0, n);
                        }
                        out.getFD().sync();
                    }
                    if (total != BYTES || !MessageDigest.isEqual(hash.digest(), expectedHash())) {
                        result = "Файл не совпал с проверенной моделью. Выбери " + NAME + ".";
                    } else if (!partial.renameTo(target)) {
                        throw new IOException("rename");
                    } else result = "Модель готова. Можешь задать вопрос без интернета.";
                }
            } catch (IOException | SecurityException | NoSuchAlgorithmException e) {
                result = "Не удалось скопировать модель. Проверь файл и свободное место.";
            } finally {
                if (partial.exists()) partial.delete();
                importing.set(false);
            }
            String message = result;
            new Handler(Looper.getMainLooper()).post(() -> listener.finished(message));
        }, "glitchos-model-import").start();
    }

    private static byte[] expectedHash() {
        byte[] bytes = new byte[SHA.length() / 2];
        for (int i = 0; i < bytes.length; i++)
            bytes[i] = (byte) Integer.parseInt(SHA.substring(i * 2, i * 2 + 2), 16);
        return bytes;
    }
}
