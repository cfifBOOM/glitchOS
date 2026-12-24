package app.contouros.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** Touch-transparent multi-archetype Simulacra glitch overlay (used system-wide or per-window). */
final class GlitchOverlayView extends View {
    private static final String[] WHISPERS = {
        "0x0F::sync", "SIGNAL_DRIFT", "frame_drop", "// рядом", "ERR_00", "buf::desync"
    };

    private final Paint paint = new Paint();
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean active;
    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!active || !isShown() || !isAttachedToWindow()) return;
            long now = SystemClock.uptimeMillis();
            invalidate();
            postDelayed(this, GlitchSchedule.nextDelayMs(now));
        }
    };

    GlitchOverlayView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        MintTypography.bindCanvas(this, textPaint);
    }

    void setActive(boolean value) {
        if (active == value) return;
        active = value;
        removeCallbacks(frame);
        if (active && isShown() && isAttachedToWindow()) post(frame);
        invalidate();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); if (active) post(frame); }
    @Override protected void onDetachedFromWindow() { removeCallbacks(frame); super.onDetachedFromWindow(); }
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        removeCallbacks(frame);
        if (active && visibility == VISIBLE) post(frame);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!active) return;
        GlitchSchedule.Burst burst = GlitchSchedule.activeAt(
                SystemClock.uptimeMillis(),
                ChoiceProfile.glitchSpeedPermille(getContext()),
                ChoiceProfile.glitchTypeMask(getContext()));
        if (burst == null) return;
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float d = getResources().getDisplayMetrics().density;
        float progress = (float) burst.elapsedMs / Math.max(1f, burst.durationMs);

        switch (burst.type) {
            case GlitchSchedule.TYPE_SCANLINE_TEAR:
                drawScanlineTear(canvas, w, h, d, burst.seed);
                break;
            case GlitchSchedule.TYPE_CRT_ROLL:
                drawCrtRoll(canvas, w, h, d, progress, burst.seed);
                break;
            case GlitchSchedule.TYPE_SIGNAL_FLICKER:
                drawSignalFlicker(canvas, w, h, d, burst.elapsedMs, burst.seed);
                break;
            case GlitchSchedule.TYPE_DATA_BLOCKS:
                drawDataBlocks(canvas, w, h, d, burst.seed);
                break;
            case GlitchSchedule.TYPE_EDGE_SHIFT:
                drawEdgeShift(canvas, w, h, d, burst.seed);
                break;
            case GlitchSchedule.TYPE_WHISPER_HEX:
                drawWhisperHex(canvas, w, h, d, burst.seed);
                break;
            default:
                break;
        }
    }

    private void drawScanlineTear(Canvas canvas, int w, int h, float d, long seed) {
        paint.setColor(0x3a72f2d8);
        canvas.drawRect(0, 0, 3f * d, h, paint);
        paint.setColor(0x34d974ff);
        canvas.drawRect(w - 3f * d, 0, w, h, paint);
        for (int i = 0; i < 3; i++) {
            long s = GlitchSchedule.hash(seed + i * 37L);
            float y = h * (0.12f + (s % 76) / 100f);
            float bh = (2f + (s % 9)) * d;
            float left = (s % 4 == 0) ? 0f : w * ((s % 28) / 100f);
            float right = (s % 3 == 0) ? w : Math.min(w, left + w * (0.48f + (s % 42) / 100f));
            paint.setColor(i == 0 ? 0x5272f2d8 : i == 1 ? 0x48d974ff : 0x6c0a0b14);
            canvas.drawRect(left, y, right, y + bh, paint);
            paint.setColor(0x66eefcf6);
            canvas.drawRect(left, y, right, y + Math.max(1f, d), paint);
        }
    }

    private void drawCrtRoll(Canvas canvas, int w, int h, float d, float progress, long seed) {
        float bandH = h * 0.16f;
        float top = (h * 0.12f) + progress * (h * 0.68f);
        paint.setColor(0x280d111a);
        canvas.drawRect(0, top, w, top + bandH, paint);
        float step = Math.max(3f, 4f * d);
        for (float y = top; y < top + bandH; y += step) {
            long s = GlitchSchedule.hash(seed + (long) y);
            paint.setColor((s & 1) == 0 ? 0x2a72f2d8 : 0x24d974ff);
            canvas.drawRect(0, y, w, y + d, paint);
            if ((s % 5) == 0) {
                float sx = w * ((s >> 4) % 75) / 100f;
                paint.setColor(0x44ffffff);
                canvas.drawRect(sx, y, sx + (18f + (s % 45)) * d, y + 1.5f * d, paint);
            }
        }
        paint.setColor(0x5572f2d8);
        canvas.drawRect(0, top, w, top + 1.5f * d, paint);
    }

    private void drawSignalFlicker(Canvas canvas, int w, int h, float d, long elapsed, long seed) {
        boolean pulse = (elapsed < 75L) || (elapsed >= 135L && elapsed < 215L);
        if (!pulse) return;
        paint.setColor(0x22080a12);
        canvas.drawRect(0, 0, w, h, paint);
        float step = Math.max(4f, 5f * d);
        paint.setColor(0x18101420);
        for (float y = 0; y < h; y += step) canvas.drawRect(0, y, w, y + d, paint);
        float needleY = h * (0.20f + (seed % 60) / 100f);
        paint.setColor(0x78bbf2cf);
        canvas.drawRect(0, needleY, w, needleY + 1.8f * d, paint);
    }

    private void drawDataBlocks(Canvas canvas, int w, int h, float d, long seed) {
        for (int i = 0; i < 8; i++) {
            long s = GlitchSchedule.hash(seed + i * 53L);
            boolean rightEdge = (s & 1) == 0;
            float bw = (16f + (s % 52)) * d;
            float bh = (4f + ((s >> 5) % 16)) * d;
            float x = rightEdge ? (w - bw - ((s >> 9) % 40) * d) : (((s >> 9) % 40) * d);
            float y = h * (0.08f + ((s >> 12) % 82) / 100f);
            int c = (i % 3 == 0) ? 0x5c0c0e18 : (i % 3 == 1) ? 0x4872f2d8 : 0x42c874ff;
            paint.setColor(c);
            canvas.drawRect(x, y, x + bw, y + bh, paint);
        }
    }

    private void drawEdgeShift(Canvas canvas, int w, int h, float d, long seed) {
        boolean left = (seed & 1) == 0;
        float stripW = (10f + (seed % 14)) * d;
        float x = left ? 0f : (w - stripW);
        paint.setColor(0x440b0d16);
        canvas.drawRect(x, 0, x + stripW, h, paint);
        paint.setColor(0x5572f2d8);
        canvas.drawRect(left ? stripW : x - 2f * d, 0, left ? stripW + 2f * d : x, h, paint);
        paint.setColor(0x4ad974ff);
        float y = h * (0.18f + ((seed >> 4) % 58) / 100f);
        canvas.drawRect(0, y, w, y + 2.5f * d, paint);
    }

    private void drawWhisperHex(Canvas canvas, int w, int h, float d, long seed) {
        String label = WHISPERS[(int) (seed % WHISPERS.length)];
        textPaint.setTextSize(11.5f * d);
        float tw = textPaint.measureText(label);
        boolean right = ((seed >> 3) & 1) == 0;
        float x = right ? (w - tw - 18f * d) : 18f * d;
        float y = h * (0.14f + ((seed >> 6) % 72) / 100f);
        paint.setColor(0x780c0f18);
        canvas.drawRect(x - 6f * d, y - 13f * d, x + tw + 6f * d, y + 5f * d, paint);
        textPaint.setColor(0xb8bbf2cf);
        canvas.drawText(label, x, y, textPaint);
        paint.setColor(0x48d974ff);
        canvas.drawRect(x - 6f * d, y + 4f * d, x + tw + 6f * d, y + 5.5f * d, paint);
    }
}
