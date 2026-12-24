package app.contouros.home;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Full-screen lockscreen-visible beacon UI displayed when "Мята, ты где?" / "OnePlus, ты где?" triggers.
 * Tapping the giant STOP button silences the alarm and restores the previous alarm volume.
 */
public final class FinderAlertActivity extends Activity {
    static final String EXTRA_PHRASE = "matched_phrase";

    private static final int BG = Color.rgb(9, 13, 18);
    private static final int TEXT = Color.rgb(239, 244, 248);
    private static final int MUTED = Color.rgb(162, 176, 189);
    private static final int MINT = Color.rgb(187, 242, 207);

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);

        String phrase = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_PHRASE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(BG);
        root.setPadding(dp(24), dp(36), dp(24), dp(36));

        TextView badge = text("МЯТА · ПОИСК ТЕЛЕФОНА", 13, MINT);
        badge.setGravity(Gravity.CENTER);
        root.addView(badge);

        TextView headline = text("Я здесь!", 42, TEXT);
        headline.setTypeface(Typeface.DEFAULT_BOLD);
        headline.setGravity(Gravity.CENTER);
        headline.setPadding(0, dp(16), 0, dp(10));
        root.addView(headline);

        TextView sub = text(phrase != null && !phrase.isEmpty()
                ? "Услышала: «" + phrase + "»\nНажми на кнопку ниже, чтобы выключить сигнал и вернуть обычный звук."
                : "Сигнал поиска активен.\nНажми на кнопку ниже, чтобы выключить звук и вибрацию.", 15, MUTED);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, 0, 0, dp(36));
        root.addView(sub);

        TextView stop = text("Я НАШЁЛ ТЕЛЕФОН — СТОП", 17, BG);
        stop.setTypeface(Typeface.DEFAULT_BOLD);
        stop.setGravity(Gravity.CENTER);
        stop.setPadding(dp(24), dp(22), dp(24), dp(22));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(MINT);
        bg.setCornerRadius(dp(18));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(18));
        stop.setBackground(new RippleDrawable(ColorStateList.valueOf(Color.argb(60, 9, 13, 18)), bg, mask));
        stop.setOnClickListener(v -> stopAndClose());
        root.addView(stop, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    @Override public void onBackPressed() {
        stopAndClose();
    }

    private void stopAndClose() {
        Intent i = new Intent(this, PhoneFinderService.class).setAction(PhoneFinderService.ACTION_STOP_BEACON);
        try { startService(i); } catch (RuntimeException ignored) { }
        finish();
    }

    private TextView text(String s, float sp, int color) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
