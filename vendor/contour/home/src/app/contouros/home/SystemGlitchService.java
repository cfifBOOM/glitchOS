package app.contouros.home;

import android.animation.ValueAnimator;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;

/** System-wide touch-transparent Simulacra glitch layer over all apps when overlay permission is granted. */
public final class SystemGlitchService extends Service {
    private static volatile boolean running;
    private WindowManager windowManager;
    private GlitchOverlayView overlay;
    private SharedPreferences prefs;
    private boolean screenOn = true;
    private boolean receiverRegistered;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener = (p, key) -> updateState();
    private final BroadcastReceiver systemReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) screenOn = false;
            else if (Intent.ACTION_SCREEN_ON.equals(action)) screenOn = true;
            updateState();
        }
    };

    private static final String ACTION_GLITCH_STATE = "app.contouros.home.ACTION_GLITCH_STATE";

    private static boolean hasSystemUiGlitchLayer() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            return Boolean.TRUE.equals(
                    sp.getMethod("getBoolean", String.class, boolean.class)
                            .invoke(null, "ro.glitchos.systemui_glitch", false));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isActiveSystemWide(Context context) {
        return hasSystemUiGlitchLayer() || (running && Settings.canDrawOverlays(context));
    }

    static void sync(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences p = app.getSharedPreferences(QuietTile.PREFERENCES, MODE_PRIVATE);
        boolean enabled = ChoiceProfile.glitchesAllowed(app)
                && ChoiceProfile.glitchSystemWide(app)
                && !p.getBoolean(QuietTile.QUIET, false)
                && !AssistantPresence.read(app).isAway();
        try {
            Intent state = new Intent(ACTION_GLITCH_STATE);
            state.setPackage("com.android.systemui");
            state.putExtra("enabled", enabled);
            app.sendBroadcast(state);
        } catch (RuntimeException ignored) { }

        Intent intent = new Intent(app, SystemGlitchService.class);
        if (hasSystemUiGlitchLayer()) {
            if (running) {
                try { app.stopService(intent); } catch (RuntimeException ignored) { }
            }
            return;
        }
        boolean shouldRun = Settings.canDrawOverlays(app) && enabled;
        try {
            if (shouldRun) app.startService(intent);
            else if (running) app.stopService(intent);
        } catch (RuntimeException ignored) { }
    }

    @Override public void onCreate() {
        super.onCreate();
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return; }
        prefs = getSharedPreferences(QuietTile.PREFERENCES, MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(prefListener);

        PowerManager pm = getSystemService(PowerManager.class);
        screenOn = pm == null || pm.isInteractive();

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(systemReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(systemReceiver, filter);
        receiverRegistered = true;

        windowManager = getSystemService(WindowManager.class);
        overlay = new GlitchOverlayView(this);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.setFitInsetsTypes(0);
        try {
            windowManager.addView(overlay, lp);
            running = true;
            updateState();
        } catch (RuntimeException failure) {
            overlay = null;
            stopSelf();
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        updateState();
        return START_STICKY;
    }

    private void updateState() {
        if (overlay == null || prefs == null) return;
        PowerManager pm = getSystemService(PowerManager.class);
        boolean powerSave = pm != null && pm.isPowerSaveMode();
        boolean quiet = prefs.getBoolean(QuietTile.QUIET, false);
        boolean allowed = screenOn && !powerSave && !quiet
                && ValueAnimator.areAnimatorsEnabled()
                && ChoiceProfile.glitchesAllowed(this)
                && ChoiceProfile.glitchSystemWide(this)
                && !AssistantPresence.read(this).isAway();
        overlay.setActive(allowed);
    }

    @Override public void onDestroy() {
        running = false;
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        if (receiverRegistered) { unregisterReceiver(systemReceiver); receiverRegistered = false; }
        if (overlay != null && windowManager != null) {
            overlay.setActive(false);
            try { windowManager.removeViewImmediate(overlay); } catch (RuntimeException ignored) { }
            overlay = null;
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
