package app.contouros.home;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;

/**
 * Manages MintGlitchØS dark OLED wallpapers so Desktop, Lockscreen, and Recents share one cohesive canvas.
 */
final class WallpaperManagerHelper {
    private static final String PREFS = "mintglitch_style_v1";
    private static final String KEY_WALLPAPER_ID = "wallpaper_id";
    private static final String KEY_APPLIED_V130 = "wallpaper_applied_v130";

    static final String[] NAMES = {
        "Обсидиан и Точки (MintGlitchØS)",
        "Ночной дождь и Мята",
        "Лавандовый сигнал",
        "Чистый OLED Глич"
    };

    static final int[] DRAWABLES = {
        R.drawable.wallpaper_obsidian_dot,
        R.drawable.wallpaper_mint_rain,
        R.drawable.wallpaper_lavender_signal,
        R.drawable.wallpaper_pure_oled_glitch
    };

    private WallpaperManagerHelper() { }

    static int currentIndex(Context c) {
        int idx = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_WALLPAPER_ID, 0);
        return idx < 0 || idx >= DRAWABLES.length ? 0 : idx;
    }

    static String currentName(Context c) {
        return NAMES[currentIndex(c)];
    }

    static void ensureDefaultAppliedOnce(final Context c) {
        final SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (p.getBoolean(KEY_APPLIED_V130, false)) return;
        p.edit().putBoolean(KEY_APPLIED_V130, true).apply();
        applyAsync(c.getApplicationContext(), currentIndex(c), null);
    }

    static void applyAsync(final Context c, final int index, final Runnable onDone) {
        final int safe = index < 0 || index >= DRAWABLES.length ? 0 : index;
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_WALLPAPER_ID, safe).apply();
        new Thread(() -> {
            try {
                WallpaperManager wm = WallpaperManager.getInstance(c);
                if (wm != null) {
                    wm.setResource(DRAWABLES[safe], WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK);
                }
            } catch (IOException | RuntimeException ignored) { }
            if (onDone != null) onDone.run();
        }, "mintglitch-wallpaper").start();
    }
}
