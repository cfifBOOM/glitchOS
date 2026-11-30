package app.contouros.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.View;
import java.lang.ref.WeakReference;

/**
 * Pixel-locked living character portrait for glitchOS 0.9.1:
 * - Zero mesh warping or wobble.
 * - Multi-pose scenes (stand, sit, desk, lie, sleepy) and Home tile moods (greet, cheek, sleepy).
 * - Natural 4-stage anatomical top-down eyelid-sweep blink with irregular cadence and double-blinks.
 * - 3 Simulacra portrait-localized glitch styles (Slice Tear, RGB Chromatic Drift, CRT Scanline).
 */
final class PresenceView extends View {
    private static final long[] BLINK_GAPS = {3100L, 4400L, 2900L, 5200L, 3600L, 4900L, 3200L, 5800L};
    private static final SparseArray<WeakReference<Bitmap>> CACHE = new SparseArray<>();
    private static WeakReference<Bitmap> sharedTile = new WeakReference<>(null);
    private static WeakReference<Bitmap> sharedFull = new WeakReference<>(null);
    private static WeakReference<Bitmap> sharedSeated = new WeakReference<>(null);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint blinkPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mintPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint lilacPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect sliceSrc = new Rect();
    private final RectF target = new RectF();
    private final RectF sliceDst = new RectF();

    private Bitmap tileIdle, fullIdle, seated;
    private boolean fullPortrait, moving, compact, away, glitchesEnabled = true;
    private int pose = CharacterMood.POSE_STAND;
    private int tileMood = CharacterMood.TILE_GREET;
    private long blinkStart;
    private int blinkSeq;
    private boolean blinkDouble;

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!moving || !isShown() || !isAttachedToWindow()) return;
            long now = SystemClock.uptimeMillis();
            invalidate();
            postDelayed(this, nextDelay(now));
        }
    };

    PresenceView(Context c) {
        super(c);
        textPaint.setTypeface(Typeface.MONOSPACE);
        mintPaint.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                0.15f, 0f, 0f, 0f, 0f,
                0f, 0.95f, 0f, 0f, 0f,
                0f, 0f, 0.85f, 0f, 0f,
                0f, 0f, 0f, 0.44f, 0f
        })));
        lilacPaint.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                0.90f, 0f, 0f, 0f, 0f,
                0f, 0.35f, 0f, 0f, 0f,
                0f, 0f, 1.00f, 0f, 0f,
                0f, 0f, 0f, 0.42f, 0f
        })));
        ensureBaseCrops();
        blinkStart = SystemClock.uptimeMillis() + 1800L;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private void ensureBaseCrops() {
        tileIdle = sharedTile.get();
        fullIdle = sharedFull.get();
        if (tileIdle == null || fullIdle == null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            Bitmap sheet = BitmapFactory.decodeResource(getResources(), R.drawable.assistant_storyboard, o);
            if (sheet != null) {
                tileIdle = Bitmap.createBitmap(sheet, 708, 282, 269, 266);
                fullIdle = Bitmap.createBitmap(sheet, 1110, 70, 350, 736);
                sheet.recycle();
                sharedTile = new WeakReference<>(tileIdle);
                sharedFull = new WeakReference<>(fullIdle);
            }
        }
    }

    private Bitmap loadRes(int resId) {
        if (resId == 0) return null;
        WeakReference<Bitmap> ref = CACHE.get(resId);
        Bitmap bmp = ref == null ? null : ref.get();
        if (bmp != null && !bmp.isRecycled()) return bmp;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            bmp = BitmapFactory.decodeResource(getResources(), resId, o);
            if (bmp != null) CACHE.put(resId, new WeakReference<>(bmp));
            return bmp;
        } catch (OutOfMemoryError | RuntimeException e) {
            return null;
        }
    }

    void setCompact(boolean value) { compact = value; invalidate(); }
    void setFullPortrait(boolean full) { fullPortrait = full; invalidate(); }
    void setGlitchesEnabled(boolean enabled) { if (glitchesEnabled != enabled) { glitchesEnabled = enabled; invalidate(); } }
    void setPose(int value) { if (pose != value) { pose = value; invalidate(); } }
    void setTileMood(int value) { if (tileMood != value) { tileMood = value; invalidate(); } }

    void setAway(boolean value) {
        if (away == value) return;
        away = value;
        if (away) {
            setMoving(false);
            seated = sharedSeated.get();
            if (seated == null) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inScaled = false;
                o.inSampleSize = 2;
                seated = BitmapFactory.decodeResource(getResources(), R.drawable.assistant_seated, o);
                sharedSeated = new WeakReference<>(seated);
            }
        }
        invalidate();
    }

    void setMoving(boolean value) {
        boolean next = value && !away;
        if (moving == next) return;
        moving = next;
        removeCallbacks(frame);
        if (moving && isShown()) {
            blinkStart = SystemClock.uptimeMillis() + 1400L;
            post(frame);
        }
        invalidate();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); if (moving) post(frame); }
    @Override protected void onDetachedFromWindow() { removeCallbacks(frame); super.onDetachedFromWindow(); }
    @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(v); removeCallbacks(frame); if (moving && v == VISIBLE) post(frame); }

    private Bitmap resolveOpen() {
        ensureBaseCrops();
        if (fullPortrait) {
            int res;
            switch (pose) {
                case CharacterMood.POSE_SIT: res = R.drawable.assistant_full_sit; break;
                case CharacterMood.POSE_DESK: res = R.drawable.assistant_full_desk; break;
                case CharacterMood.POSE_LIE: res = R.drawable.assistant_full_lie; break;
                case CharacterMood.POSE_SLEEPY: res = R.drawable.assistant_full_sleepy; break;
                default: return fullIdle;
            }
            Bitmap bmp = loadRes(res);
            return bmp != null ? bmp : fullIdle;
        }
        if (tileMood == CharacterMood.TILE_CHEEK) {
            Bitmap bmp = loadRes(R.drawable.assistant_tile_cheek);
            return bmp != null ? bmp : tileIdle;
        }
        if (tileMood == CharacterMood.TILE_SLEEPY) {
            Bitmap bmp = loadRes(R.drawable.assistant_tile_sleepy);
            return bmp != null ? bmp : tileIdle;
        }
        return tileIdle;
    }

    private Bitmap resolveBlink() {
        if (fullPortrait) {
            switch (pose) {
                case CharacterMood.POSE_SIT: return loadRes(R.drawable.assistant_full_sit_blink);
                case CharacterMood.POSE_DESK: return loadRes(R.drawable.assistant_full_desk_blink);
                case CharacterMood.POSE_LIE: return loadRes(R.drawable.assistant_full_lie_blink);
                case CharacterMood.POSE_SLEEPY: return loadRes(R.drawable.assistant_full_sleepy_blink);
                default: return loadRes(R.drawable.assistant_full_blink);
            }
        }
        if (tileMood == CharacterMood.TILE_CHEEK) return loadRes(R.drawable.assistant_tile_cheek_blink);
        if (tileMood == CharacterMood.TILE_SLEEPY) return null;
        return loadRes(R.drawable.assistant_tile_blink);
    }

    private float eyeTopFrac() {
        if (fullPortrait) {
            switch (pose) {
                case CharacterMood.POSE_SIT: return 0.16f;
                case CharacterMood.POSE_DESK: return 0.30f;
                case CharacterMood.POSE_LIE:
                case CharacterMood.POSE_SLEEPY: return 0.32f;
                default: return 0.13f;
            }
        }
        return tileMood == CharacterMood.TILE_CHEEK ? 0.22f : 0.24f;
    }

    private float eyeBotFrac() {
        if (fullPortrait) {
            switch (pose) {
                case CharacterMood.POSE_SIT: return 0.26f;
                case CharacterMood.POSE_DESK: return 0.39f;
                case CharacterMood.POSE_LIE:
                case CharacterMood.POSE_SLEEPY: return 0.43f;
                default: return 0.25f;
            }
        }
        return tileMood == CharacterMood.TILE_CHEEK ? 0.59f : 0.60f;
    }

    private float blinkAmount(long now) {
        if (!moving || away) return 0f;
        long dt = now - blinkStart;
        if (dt < 0L) return 0f;
        if (dt < 45L) { float p = dt / 45f; return p * p; }
        if (dt < 110L) return 1f;
        if (dt < 195L) { float p = 1f - (dt - 110L) / 85f; return 1f - (1f - p) * (1f - p); }
        if (blinkDouble) {
            blinkDouble = false;
            blinkStart = now + 170L;
        } else {
            long gap = BLINK_GAPS[blinkSeq % BLINK_GAPS.length];
            blinkDouble = (blinkSeq % 4) == 2;
            blinkSeq++;
            blinkStart = now + gap;
        }
        return 0f;
    }

    private GlitchSchedule.Burst activePortraitGlitch(long now) {
        if (!moving || !glitchesEnabled || away) return null;
        GlitchSchedule.Burst global = GlitchSchedule.activeAt(now);
        if (global != null) return global;
        if (!fullPortrait) return null;
        long cycle = 29000L;
        long slot = now / cycle;
        long h = GlitchSchedule.hash(slot * 83L + 19L);
        if ((h % 100L) >= 48L) return null;
        long start = 3200L + ((h >> 4) % 21000L);
        long dur = 210L + ((h >> 8) % 120L);
        long inCycle = now % cycle;
        if (inCycle >= start && inCycle < start + dur) {
            return new GlitchSchedule.Burst((int) ((h >> 12) % 3L), inCycle - start, dur,
                    GlitchSchedule.hash(slot * 137L + (inCycle - start) / 48L));
        }
        return null;
    }

    private long nextDelay(long now) {
        if (activePortraitGlitch(now) != null) return 28L;
        long dt = now - blinkStart;
        if (dt >= -20L && dt < 205L) return 16L;
        long waitBlink = dt < 0L ? Math.max(16L, -dt) : 32L;
        long wait = Math.min(waitBlink, 1200L);
        if (glitchesEnabled) wait = Math.min(wait, GlitchSchedule.nextDelayMs(now));
        return Math.max(16L, wait);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(0xff1a1929);
        if (away) {
            if (seated != null) {
                int w = getWidth(), h = getHeight();
                float frac = Math.min(w, h) < 88 * getResources().getDisplayMetrics().density ? .82f : .57f;
                float s = Math.min(w * frac / seated.getWidth(), h * frac / seated.getHeight());
                float in = Math.min(w, h) * .035f;
                target.set(w - in - seated.getWidth() * s, h - in - seated.getHeight() * s, w - in, h - in);
                canvas.drawBitmap(seated, null, target, paint);
            }
            return;
        }
        Bitmap openBmp = resolveOpen();
        if (openBmp == null) return;
        float scale = (fullPortrait || compact)
                ? Math.min((float) getWidth() / openBmp.getWidth(), (float) getHeight() / openBmp.getHeight())
                : Math.max((float) getWidth() / openBmp.getWidth(), (float) getHeight() / openBmp.getHeight());
        float w = openBmp.getWidth() * scale, h = openBmp.getHeight() * scale;
        float left = (getWidth() - w) / 2f, top = (getHeight() - h) / 2f;
        target.set(left, top, left + w, top + h);
        canvas.drawBitmap(openBmp, null, target, paint);

        long now = SystemClock.uptimeMillis();
        float bAmt = blinkAmount(now);
        Bitmap blinkBmp = bAmt > 0.02f ? resolveBlink() : null;
        if (blinkBmp != null) {
            float eTop = target.top + target.height() * eyeTopFrac();
            float eH = target.height() * (eyeBotFrac() - eyeTopFrac());
            float sweepH = eH * Math.min(1f, bAmt * 1.15f);
            canvas.save();
            canvas.clipRect(target.left, eTop, target.right, eTop + sweepH);
            blinkPaint.setAlpha(Math.min(255, Math.round(255f * Math.min(1f, bAmt * 1.35f))));
            canvas.drawBitmap(blinkBmp, null, target, blinkPaint);
            canvas.restore();
        }

        GlitchSchedule.Burst burst = activePortraitGlitch(now);
        if (burst != null) drawPortraitGlitch(canvas, openBmp, burst);

        paint.setShader(new LinearGradient(0, getHeight() * .74f, 0, getHeight(), 0x001a1929, 0xbb090d12, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        paint.setShader(null);
    }

    private void drawPortraitGlitch(Canvas canvas, Bitmap bmp, GlitchSchedule.Burst burst) {
        float d = getResources().getDisplayMetrics().density;
        int style = Math.floorMod(burst.type, 3);
        long s = burst.seed;
        if (style == 0) {
            for (int i = 0; i < 3; i++) {
                long si = GlitchSchedule.hash(s + i * 29L);
                float yFrac = 0.16f + (si % 64) * 0.01f;
                float hFrac = 0.03f + ((si >> 4) % 4) * 0.01f;
                float dx = (((si >> 7) & 1L) == 0 ? 1f : -1f) * (5f + (si % 7)) * d;
                int top = Math.round(bmp.getHeight() * yFrac);
                int sh = Math.max(2, Math.round(bmp.getHeight() * hFrac));
                if (top + sh > bmp.getHeight()) continue;
                sliceSrc.set(0, top, bmp.getWidth(), top + sh);
                float dt = target.top + target.height() * yFrac, dh = target.height() * hFrac;
                sliceDst.set(target.left + dx, dt, target.right + dx, dt + dh);
                canvas.drawBitmap(bmp, sliceSrc, sliceDst, paint);
                fxPaint.setColor(0x52bbf2cf);
                canvas.drawRect(0, dt, getWidth(), dt + Math.max(1f, d), fxPaint);
                fxPaint.setColor(0x48cbc3f3);
                canvas.drawRect(0, dt + dh - Math.max(1f, d), getWidth(), dt + dh, fxPaint);
            }
        } else if (style == 1) {
            float shift = (3.5f + (s % 4)) * d;
            sliceDst.set(target.left - shift, target.top, target.right - shift, target.bottom);
            canvas.drawBitmap(bmp, null, sliceDst, mintPaint);
            sliceDst.set(target.left + shift, target.top + d, target.right + shift, target.bottom + d);
            canvas.drawBitmap(bmp, null, sliceDst, lilacPaint);
        } else {
            int vw = getWidth(), vh = getHeight();
            fxPaint.setColor(0x30090d12);
            float step = Math.max(3f, 3.5f * d);
            for (float y = 0; y < vh; y += step) canvas.drawRect(0, y, vw, y + d, fxPaint);
            float bandY = vh * (0.22f + (s % 36) * 0.01f);
            float bandH = vh * 0.12f;
            fxPaint.setColor(0x36bbf2cf);
            canvas.drawRect(0, bandY, vw, bandY + bandH, fxPaint);
            if (fullPortrait || vw >= 200) {
                textPaint.setTextSize(10f * d);
                String tag = (s & 1L) == 0 ? "SIG//FRAME_LOST" : "0x7F::ECHO";
                float tw = textPaint.measureText(tag);
                fxPaint.setColor(0xb8090d12);
                canvas.drawRect(8f * d, bandY + bandH + 4f * d, 16f * d + tw, bandY + bandH + 20f * d, fxPaint);
                textPaint.setColor(0xd8bbf2cf);
                canvas.drawText(tag, 12f * d, bandY + bandH + 15f * d, textPaint);
            }
        }
    }
}
