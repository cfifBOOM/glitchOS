package app.contouros.home;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.PowerManager;

final class AssistantPresence {
    static final String KEY = "assistant_presence_v1";
    static final String KEY_GLITCHES = "assistant_glitches_v1";
    static final String KEY_BATTERY_TIER = "assistant_battery_tier_v1";
    static final String KEY_PENDING_BATTERY = "assistant_pending_battery_v1";
    static final String KEY_LAST_INTERACTION = "assistant_last_interaction_v1";
    static final String KEY_LAST_MISSED_HINT = "assistant_last_missed_hint_v1";
    static final String KEY_MISSED_INDEX = "assistant_missed_idx_v1";
    static final String PERMISSION_QUESTION = "Хорошо, посижу в углу. Могу предложить помощь, если замечу что-то важное?";
    static final String BATTERY_QUESTION = "Заряд на исходе. Открыть настройки энергосбережения?";

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(QuietTile.PREFERENCES, Context.MODE_PRIVATE);
    }

    static PresenceMode read(Context context) {
        try {
            return PresenceMode.valueOf(prefs(context).getString(KEY, PresenceMode.HERE.name()));
        } catch (IllegalArgumentException | ClassCastException e) {
            return PresenceMode.ALONE;
        }
    }

    static void set(Context context, PresenceMode mode) {
        if (mode != read(context)) {
            prefs(context).edit().putString(KEY, mode.name()).apply();
        }
        SystemGlitchService.sync(context);
    }

    static boolean glitchesEnabled(Context context) {
        return prefs(context).getBoolean(KEY_GLITCHES, true);
    }

    static void setGlitchesEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_GLITCHES, enabled).apply();
    }

    static int percent(Intent battery) {
        if (battery == null) return -1;
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        return level < 0 || scale <= 0 ? -1 : Math.min(100, Math.round(level * 100f / scale));
    }

    static boolean plugged(Intent battery) {
        return battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    static PresenceMode observe(Context context) {
        Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        PowerManager power = context.getSystemService(PowerManager.class);
        int level = percent(battery);
        boolean charging = plugged(battery);
        PresenceMode mode = observe(context, level, charging, power != null && power.isPowerSaveMode());
        observeBatteryCue(context, level, charging);
        return mode;
    }

    static PresenceMode observe(Context context, int level, boolean plugged, boolean savingPower) {
        PresenceMode previous = read(context);
        PresenceMode mode = previous.withBattery(level, plugged, savingPower);
        if (mode != previous) {
            set(context, mode);
            if (mode == PresenceMode.BATTERY_OFFER && soundAllowed(context)) {
                context.getSystemService(AudioManager.class).playSoundEffect(AudioManager.FX_KEY_CLICK);
            }
        }
        return mode;
    }

    static AssistantCue.BatteryTier observeBatteryCue(Context context, int level, boolean plugged) {
        SharedPreferences p = prefs(context);
        AssistantCue.BatteryTier prev = readTier(p.getString(KEY_BATTERY_TIER, AssistantCue.BatteryTier.NONE.name()));
        AssistantCue.BatteryTier updated = AssistantCue.nextReportedTier(prev, level, plugged);
        if (updated != prev) {
            SharedPreferences.Editor editor = p.edit().putString(KEY_BATTERY_TIER, updated.name());
            if (AssistantCue.shouldTriggerBattery(prev, updated, level, plugged)
                    && read(context) == PresenceMode.HERE) {
                editor.putString(KEY_PENDING_BATTERY, updated.name());
            } else if (updated == AssistantCue.BatteryTier.NONE) {
                editor.remove(KEY_PENDING_BATTERY);
            }
            editor.apply();
        }
        return AssistantCue.batteryTier(level, plugged);
    }

    static String consumePendingBatterySpeech(Context context) {
        if (read(context) != PresenceMode.HERE) return null;
        SharedPreferences p = prefs(context);
        String raw = p.getString(KEY_PENDING_BATTERY, null);
        if (raw == null) return null;
        p.edit().remove(KEY_PENDING_BATTERY).apply();
        String speech = AssistantCue.batterySpeech(readTier(raw));
        return speech.isEmpty() ? null : speech;
    }

    static void recordInteraction(Context context) {
        prefs(context).edit().putLong(KEY_LAST_INTERACTION, System.currentTimeMillis()).apply();
    }

    static String consumeMissedGreeting(Context context) {
        SharedPreferences p = prefs(context);
        long now = System.currentTimeMillis();
        long lastInteraction = p.getLong(KEY_LAST_INTERACTION, 0L);
        long lastHint = p.getLong(KEY_LAST_MISSED_HINT, 0L);
        boolean quiet = p.getBoolean(QuietTile.QUIET, false);
        if (!AssistantCue.isMissed(now, lastInteraction, lastHint, read(context), quiet)) {
            p.edit().putLong(KEY_LAST_INTERACTION, now).apply();
            return null;
        }
        int idx = p.getInt(KEY_MISSED_INDEX, 0);
        p.edit()
                .putLong(KEY_LAST_INTERACTION, now)
                .putLong(KEY_LAST_MISSED_HINT, now)
                .putInt(KEY_MISSED_INDEX, idx + 1)
                .apply();
        return AssistantCue.missedGreeting(idx);
    }

    static String tileCaption(Context context, PresenceMode mode, int percent, boolean plugged, boolean quiet) {
        if (mode == PresenceMode.BATTERY_OFFER) return "Заряд на исходе";
        if (mode.isAway()) return "";
        AssistantCue.BatteryTier tier = AssistantCue.batteryTier(percent, plugged);
        if (tier != AssistantCue.BatteryTier.NONE) return AssistantCue.batteryTileHint(tier);
        SharedPreferences p = prefs(context);
        long now = System.currentTimeMillis();
        long lastInteraction = p.getLong(KEY_LAST_INTERACTION, 0L);
        if (lastInteraction == 0L) {
            p.edit().putLong(KEY_LAST_INTERACTION, now).apply();
            return "";
        }
        long lastHint = p.getLong(KEY_LAST_MISSED_HINT, 0L);
        if (AssistantCue.isMissed(now, lastInteraction, lastHint, mode, quiet)) {
            return AssistantCue.missedTileHint(p.getInt(KEY_MISSED_INDEX, 0));
        }
        return "";
    }

    private static AssistantCue.BatteryTier readTier(String raw) {
        try {
            return raw == null ? AssistantCue.BatteryTier.NONE : AssistantCue.BatteryTier.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return AssistantCue.BatteryTier.NONE;
        }
    }

    static boolean soundAllowed(Context context) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        return audio != null && notifications != null
                && notifications.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_ALL
                && audio.getRingerMode() == AudioManager.RINGER_MODE_NORMAL
                && !audio.isStreamMute(AudioManager.STREAM_NOTIFICATION)
                && audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) > 0;
    }
}
