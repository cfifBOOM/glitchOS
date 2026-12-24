package app.contouros.home;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import java.util.Random;

/**
 * Prominent random button-level glitch effect (0.5s .. 60s random interval, faster on key action buttons).
 * Cleanly respects the user's CAT_GLITCH preference (completely disabled in "Без глюков" mode).
 */
final class GlitchButtonEffect {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Random RNG = new Random();

    private GlitchButtonEffect() { }

    static void attach(final View view, final boolean prominent) {
        if (view == null) return;
        final Runnable pulse = new Runnable() {
            @Override public void run() {
                if (!view.isAttachedToWindow()) return;
                Context c = view.getContext();
                boolean enabled = ChoiceProfile.get(c, ChoiceProfile.CAT_GLITCH) != ChoiceProfile.FAMILIAR;
                if (enabled && view.getVisibility() == View.VISIBLE && view.hasWindowFocus()) {
                    float d = view.getResources().getDisplayMetrics().density;
                    float shift = (RNG.nextBoolean() ? 1f : -1f) * ((prominent ? 4.8f : 2.8f) * d);
                    float skewY = (RNG.nextBoolean() ? 1f : -1f) * (prominent ? 1.4f : 0.8f) * d;
                    view.animate().translationX(shift).translationY(skewY).alpha(prominent ? 0.82f : 0.90f)
                            .setDuration(42L)
                            .withEndAction(() -> {
                                if (!view.isAttachedToWindow()) return;
                                view.animate().translationX(-shift * 0.6f).translationY(-skewY * 0.4f).alpha(1f)
                                        .setDuration(38L)
                                        .withEndAction(() -> {
                                            if (view.isAttachedToWindow()) {
                                                view.animate().translationX(0f).translationY(0f).setDuration(48L).start();
                                            }
                                        }).start();
                            }).start();
                }
                // Random delay from 0.5s to 60s (prominent buttons bias towards more frequent visible hits!)
                long minMs = 500L;
                long maxMs = prominent ? 24_000L : 60_000L;
                long next = minMs + (long) (RNG.nextDouble() * (maxMs - minMs));
                MAIN.postDelayed(this, next);
            }
        };

        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                MAIN.removeCallbacks(pulse);
                long first = 700L + RNG.nextInt(prominent ? 5500 : 14000);
                MAIN.postDelayed(pulse, first);
            }
            @Override public void onViewDetachedFromWindow(View v) {
                MAIN.removeCallbacks(pulse);
                v.setTranslationX(0f);
                v.setTranslationY(0f);
                v.setAlpha(1f);
            }
        });
        if (view.isAttachedToWindow()) {
            MAIN.postDelayed(pulse, 900L + RNG.nextInt(4000));
        }
    }
}
