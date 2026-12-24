package app.contouros.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.graphics.Typeface;
import android.widget.TextView;
import java.io.File;

/**
 * MintGlitchØS cohesive visual system:
 * - Nothing OS-inspired dot-matrix font (MintDot-Regular.ttf with full Latin + Cyrillic + Ø)
 * - Soft eye-friendly OLED obsidian-mint-lavender palette
 */
final class MintTypography {
    static final int BG_OLED = 0xff090C12;
    static final int SURFACE = 0xff131822;
    static final int SURFACE_ELEVATED = 0xff1A2130;
    static final int MINT = 0xffA8F0C6;
    static final int LAVENDER = 0xffC4B5FD;
    static final int TEXT_PRIMARY = 0xffEAEEF5;
    static final int TEXT_MUTED = 0xff9BA6B8;
    static final int BORDER_SUBTLE = Color.argb(46, 196, 181, 253);
    static final int BORDER_MINT = Color.argb(92, 168, 240, 198);

    private static final String PREFS = "mintglitch_style_v1";
    private static final String KEY_DOT_FONT = "dot_font_enabled";
    private static Typeface sDotFont;
    private static boolean sDotLoaded;

    private MintTypography() { }

    static final int SYSTEM = 0, DOT = 1, STYLED = 2;
    private static final String KEY_HEADING = "heading_font_v2";
    private static final String SECURE_HEADING = "glitchos_heading_font";

    static int heading(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int fallback = p.contains(KEY_DOT_FONT)
                ? (p.getBoolean(KEY_DOT_FONT, true) ? DOT : SYSTEM) : SYSTEM;
        int value = p.getInt(KEY_HEADING, fallback);
        try {
            value = Settings.Secure.getInt(c.getContentResolver(), SECURE_HEADING, value);
        } catch (SecurityException ignored) {
            // The local selection also works before the secure setting is initialized.
        }
        return value >= SYSTEM && value <= STYLED ? value : fallback;
    }

    static String headingName(int style) {
        if (style == DOT) return "Точечный · MintDot";
        if (style == STYLED) return "Стилизованный · MintCut";
        return "Системный";
    }

    static void setHeading(Context c, int style) {
        if (style < SYSTEM || style > STYLED) return;
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY_HEADING, style).putBoolean(KEY_DOT_FONT, style == DOT).apply();
        try {
            Settings.Secure.putInt(c.getContentResolver(), SECURE_HEADING, style);
        } catch (SecurityException ignored) {
            // No privileged setting in a standalone launcher install.
        }
    }

    static void syncHeading(Context c) {
        // Migrate an explicit choice once. Never reset a newer selection on launcher resume.
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!p.contains(KEY_HEADING) && !p.contains(KEY_DOT_FONT)) return;
        try {
            if (Settings.Secure.getInt(c.getContentResolver(), SECURE_HEADING, -1) == -1) {
                Settings.Secure.putInt(c.getContentResolver(), SECURE_HEADING, heading(c));
            }
        } catch (SecurityException ignored) { }
    }

    static Typeface face(Context c, int style) {
        if (style == DOT) return dotFont(c);
        if (style == STYLED && c != null) {
            try {
                return c.getResources().getFont(R.font.mint_cut);
            } catch (RuntimeException ignored) {
                // A missing face must never prevent access to the launcher.
            }
        }
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    static synchronized Typeface dotFont(Context c) {
        if (!sDotLoaded) {
            sDotLoaded = true;
            try {
                if (c != null) {
                    sDotFont = c.getResources().getFont(R.font.mint_dot);
                }
            } catch (Throwable ignored) {
                sDotFont = null;
            }
            if (sDotFont == null) {
                try {
                    File sys = new File("/system/fonts/MintDot-Regular.ttf");
                    if (!sys.isFile()) sys = new File("/product/fonts/MintDot-Regular.ttf");
                    if (sys.isFile()) sDotFont = Typeface.createFromFile(sys);
                } catch (Throwable ignored) { }
            }
        }
        return sDotFont != null ? sDotFont : Typeface.MONOSPACE;
    }

    static void applyDotHeader(Context c, TextView tv) {
        if (tv == null) return;
        // The framework overlays attached TextViews. Preserve the actual system face for undo.
        tv.setTypeface(face(c, SYSTEM));
        tv.setLetterSpacing(0f);
    }

    /** Canvas lettering bypasses TextView. Keep it in sync without reading settings per frame. */
    static void bindCanvas(View owner, Paint paint) {
        owner.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private boolean observing;
            private final ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override public void onChange(boolean selfChange) { update(); }
            };
            private void update() {
                int mode = heading(owner.getContext());
                paint.setTypeface(mode == SYSTEM ? Typeface.MONOSPACE : face(owner.getContext(), mode));
                owner.invalidate();
            }
            @Override public void onViewAttachedToWindow(View view) {
                try {
                    view.getContext().getContentResolver().registerContentObserver(
                            Settings.Secure.getUriFor(SECURE_HEADING), false, observer);
                    observing = true;
                } catch (SecurityException ignored) { }
                update();
            }
            @Override public void onViewDetachedFromWindow(View view) {
                if (observing) view.getContext().getContentResolver().unregisterContentObserver(observer);
                observing = false;
            }
        });
    }

    static void applyBody(TextView tv) {
        if (tv == null) return;
        tv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        tv.setLineSpacing(0f, 1.18f);
    }
}
