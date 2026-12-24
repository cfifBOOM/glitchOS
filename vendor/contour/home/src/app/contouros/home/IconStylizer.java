package app.contouros.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/**
 * Harmonizes app icons into a unified MintGlitchØS aesthetic:
 * 0 = MintGlitchØS Glass (obsidian squircle with subtle mint/lavender rim)
 * 1 = Classic (original unmodified icons)
 * 2 = Mint Monochrome (stylized mint-tinted dot-aesthetic glyphs)
 * 3 = Contour (mint line art for the bundled clients, original artwork otherwise)
 */
final class IconStylizer {
    static final int STYLE_GLASS = 0;
    static final int STYLE_CLASSIC = 1;
    static final int STYLE_MINT_MONO = 2;
    static final int STYLE_CONTOUR = 3;
    private static final int[] CONTOUR = {
        R.drawable.mint_cut_phone, R.drawable.mint_cut_chat, R.drawable.mint_cut_camera,
        R.drawable.mint_cut_gallery, R.drawable.mint_cut_music, R.drawable.mint_cut_clock,
        R.drawable.mint_cut_browser, R.drawable.mint_cut_settings
    };

    static int contourResource(String component) {
        int slot = TileSpec.contourSlot(component);
        return slot >= 0 && slot < CONTOUR.length ? CONTOUR[slot] : 0;
    }

    private static final String PREFS = "mintglitch_style_v1";
    private static final String KEY_ICON_STYLE = "icon_style";

    private IconStylizer() { }

    static int style(Context c) {
        if (c == null) return STYLE_GLASS;
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_ICON_STYLE, STYLE_CONTOUR);
    }

    static void setStyle(Context c, int style) {
        if (c == null) return;
        int clamped = style < 0 || style > STYLE_CONTOUR ? STYLE_CONTOUR : style;
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_ICON_STYLE, clamped).apply();
    }

    static String styleLabel(int s) {
        if (s == STYLE_CONTOUR) return "Контур · мятные линии";
        if (s == STYLE_CLASSIC) return "Привычные иконки";
        if (s == STYLE_MINT_MONO) return "Мятный монохром";
        return "MintGlitchØS Стекло";
    }

    static Drawable stylize(Context c, Drawable raw, int sizePx) {
        if (raw == null || c == null) return raw;
        int mode = style(c);
        if (mode == STYLE_CLASSIC || mode == STYLE_CONTOUR) return raw;
        int sz = Math.max(48, sizePx);
        Bitmap out = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);

        float r = sz * 0.28f;
        RectF box = new RectF(1.5f, 1.5f, sz - 1.5f, sz - 1.5f);

        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setShader(new LinearGradient(0, 0, sz, sz,
                mode == STYLE_MINT_MONO ? 0xff0D1518 : 0xff141B27,
                mode == STYLE_MINT_MONO ? 0xff10221C : 0xff0C1018,
                Shader.TileMode.CLAMP));
        cv.drawRoundRect(box, r, r, bg);

        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1.6f, sz * 0.025f));
        stroke.setShader(new LinearGradient(0, 0, sz, sz,
                Color.argb(145, 168, 240, 198),
                Color.argb(115, 196, 181, 253),
                Shader.TileMode.CLAMP));
        cv.drawRoundRect(box, r, r, stroke);

        int inset = Math.round(sz * 0.19f);
        Drawable copy = raw.getConstantState() != null ? raw.getConstantState().newDrawable(c.getResources()).mutate() : raw;
        if (mode == STYLE_MINT_MONO) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(0f);
            copy.setColorFilter(new ColorMatrixColorFilter(cm));
            Bitmap iconBmp = Bitmap.createBitmap(sz - inset * 2, sz - inset * 2, Bitmap.Config.ARGB_8888);
            Canvas ic = new Canvas(iconBmp);
            copy.setBounds(0, 0, iconBmp.getWidth(), iconBmp.getHeight());
            copy.draw(ic);
            Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG);
            tint.setColorFilter(new PorterDuffColorFilter(0xffA8F0C6, PorterDuff.Mode.SRC_ATOP));
            cv.drawBitmap(iconBmp, inset, inset, tint);
        } else {
            copy.setBounds(inset, inset, sz - inset, sz - inset);
            copy.draw(cv);
        }
        return new BitmapDrawable(c.getResources(), out);
    }
}
