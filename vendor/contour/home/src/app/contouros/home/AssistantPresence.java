package app.contouros.home;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.os.UserManager;
import android.provider.Settings;

final class AssistantPresence {
    static final String KEY = "assistant_presence_v1";
    static final String KEY_GLITCHES = "assistant_glitches_v1";
    static final String KEY_BATTERY_TIER = "assistant_battery_tier_v1";
    static final String KEY_PENDING_BATTERY = "assistant_pending_battery_v1";
    private static final String KEY_OPENING = "myata_opening_pending_v1";
    static final String KEY_LAST_INTERACTION = "assistant_last_interaction_v1";
    static final String KEY_LAST_MISSED_HINT = "assistant_last_missed_hint_v1";
    // Day numbers and a bounded counter only. Never inspect a conversation to infer trust.
    private static final String FIRST_DAY = "myata_start_day_v2";
    private static final String TALK_DAY = "myata_last_talk_day_v2";
    private static final String TALK_COUNT = "myata_talk_days_v2";
    private static final String STAGE = "myata_stage_v2";
    private static final String SHOWN = "myata_stage_shown_v2";
    private static final String PERSONAL_SHOWN = "myata_personal_shown_v1";
    private static final String FAMILIARITY_OVERRIDE = "glitchos_myata_familiarity_override";
    private static final String EVENING_USED = "myata_evening_used_v2";

    private static boolean evening(SharedPreferences p, int current, long now) {
        if (current != 9) return false;
        return AssistantCue.eveningAside(current, p.getInt(SHOWN, 1),
                p.getBoolean(EVENING_USED, false), java.time.LocalTime.now().getHour(),
                now, p.getLong(KEY_LAST_MISSED_HINT, 0L));
    }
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

    // A local, opt-in conversation preference. Never use as proof of identity or authorization.
    static boolean personal(Context context) {
        try {
            UserManager users = context.getSystemService(UserManager.class);
            return users != null && users.isSystemUser()
                    && "10".equals(Settings.Secure.getString(context.getContentResolver(), FAMILIARITY_OVERRIDE));
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static int earned(SharedPreferences p) {
        return AssistantCue.limit(p.getInt(STAGE, 1));
    }

    static int stage(Context context) {
        return stage(context, personal(context));
    }

    static int stage(Context context, boolean personal) {
        return personal ? AssistantCue.STAGES : earned(prefs(context));
    }

    static void completedChat(Context context) {
        completedChat(context, java.time.LocalDate.now().toEpochDay());
    }

    static void completedChat(Context context, long today) {
        SharedPreferences p = prefs(context);
        long first = p.getLong(FIRST_DAY, today);
        long last = p.getLong(TALK_DAY, Long.MIN_VALUE);
        if (today < first || today <= last) return;
        int previous = Math.max(0, Math.min(28, p.getInt(TALK_COUNT, 0)));
        int count = Math.min(28, previous + 1);
        int next = AssistantCue.onTalkDay(earned(p), today - first + 1L, count);
        p.edit().putLong(FIRST_DAY, first).putLong(TALK_DAY, today)
                .putInt(TALK_COUNT, count).putInt(STAGE, next).putBoolean(KEY_OPENING, false).apply();
    }

    static boolean openedChat(Context context, boolean hasMessages) {
        SharedPreferences p = prefs(context);
        if (!p.contains(FIRST_DAY)) {
            p.edit().putLong(FIRST_DAY, java.time.LocalDate.now().toEpochDay()).apply();
        }
        boolean first = p.getBoolean(KEY_OPENING, !p.contains(KEY_LAST_INTERACTION));
        if (!first) return false;
        if (!hasMessages && (read(context) != PresenceMode.HERE || p.getBoolean(QuietTile.QUIET, false))) {
            // Merely visiting in quiet mode does not consume an unseen introduction.
            p.edit().putBoolean(KEY_OPENING, true).apply();
            return false;
        }
        boolean personal = personal(context);
        boolean introduce = !hasMessages && (personal || earned(p) == 1);
        SharedPreferences.Editor edit = p.edit().putBoolean(KEY_OPENING, false)
                .putLong(KEY_LAST_INTERACTION, System.currentTimeMillis());
        if (introduce) edit.putInt(personal ? PERSONAL_SHOWN : SHOWN, personal ? AssistantCue.STAGES : 1);
        edit.apply();
        return introduce;
    }

    static void recordInteraction(Context context) {
        prefs(context).edit().putLong(KEY_LAST_INTERACTION, System.currentTimeMillis()).apply();
    }

    static String consumeMissedGreeting(Context context) {
        SharedPreferences p = prefs(context);
        long now = System.currentTimeMillis();
        boolean personal = personal(context);
        int current = personal ? AssistantCue.STAGES : earned(p);
        String shown = personal ? PERSONAL_SHOWN : SHOWN;
        boolean aside = evening(p, current, now);
        if ((!aside && p.getInt(shown, 1) >= current) || !AssistantCue.isMissed(now,
                p.getLong(KEY_LAST_INTERACTION, 0L), p.getLong(KEY_LAST_MISSED_HINT, 0L),
                read(context), p.getBoolean(QuietTile.QUIET, false))) {
            recordInteraction(context);
            return null;
        }
        SharedPreferences.Editor edit = p.edit().putLong(KEY_LAST_INTERACTION, now)
                .putLong(KEY_LAST_MISSED_HINT, now).putInt(shown, current);
        if (aside) edit.putBoolean(EVENING_USED, true);
        edit.apply();
        return aside ? AssistantCue.EVENING_REPLY : AssistantCue.reply(current);
    }

    static String tileCaption(Context context, PresenceMode mode, int percent, boolean plugged, boolean quiet) {
        if (mode == PresenceMode.BATTERY_OFFER) return "Заряд на исходе";
        if (mode.isAway()) return "";
        AssistantCue.BatteryTier tier = AssistantCue.batteryTier(percent, plugged);
        if (tier != AssistantCue.BatteryTier.NONE) return AssistantCue.batteryTileHint(tier, percent);
        SharedPreferences p = prefs(context);
        long now = System.currentTimeMillis();
        long lastInteraction = p.getLong(KEY_LAST_INTERACTION, 0L);
        // Preserve the history of existing installations. A silent/away state
        // does not count as an interaction and a screen redraw never advances the greeting.
        if (lastInteraction == 0L && !p.contains(KEY_OPENING)) {
            p.edit().putBoolean(KEY_OPENING, true).apply();
        }
        if (p.getBoolean(KEY_OPENING, false)) {
            if (mode != PresenceMode.HERE || quiet) return "";
            return personal(context) ? AssistantCue.tile(AssistantCue.STAGES) : AssistantCue.FIRST_TILE;
        }
        long lastHint = p.getLong(KEY_LAST_MISSED_HINT, 0L);
        if (AssistantCue.isMissed(now, lastInteraction, lastHint, mode, quiet)) {
            boolean personal = personal(context);
            int current = personal ? AssistantCue.STAGES : earned(p);
            if (evening(p, current, now)) return AssistantCue.EVENING_TILE;
            if (current > p.getInt(personal ? PERSONAL_SHOWN : SHOWN, 1)) return AssistantCue.tile(current);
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
