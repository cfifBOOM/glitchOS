package app.contouros.home;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.PowerManager;
import java.util.Calendar;
import java.util.Map;

/** Background & foreground care engine: reminders, timed DND, sleep protection, battery & morning brief. */
public final class CareReceiver extends BroadcastReceiver {
    static final String PREFS = "care_engine";
    static final String KEY_ENABLED = "care_enabled";
    static final String KEY_HINT = "care_hint_text";
    static final String KEY_HINT_AT = "care_hint_at";
    private static final String KEY_AUTOMATIC_HINT = "care_hint_automatic";
    private static final String KEY_LAST_NIGHT_DND = "last_night_dnd";
    private static final String KEY_LAST_BED_WARN = "last_bed_warn";
    private static final String KEY_LAST_BATT_SAVER = "last_batt_saver";
    private static final String KEY_LAST_SCREEN_WARN = "last_screen_warn";
    private static final String KEY_LAST_MORNING_DAY = "last_morning_day";
    private static final String KEY_SESSION_START = "session_start_ms";
    private static final String KEY_SESSION_LAST = "session_last_ms";

    static final String ACTION_REMINDER = "app.contouros.home.ACTION_REMINDER";
    static final String ACTION_DND_OFF = "app.contouros.home.ACTION_DND_OFF";
    static final String ACTION_CARE_TICK = "app.contouros.home.ACTION_CARE_TICK";
    private static final String CHANNEL_ID = "glitchos_care";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    static boolean isEnabled(Context c) { return prefs(c).getBoolean(KEY_ENABLED, true); }
    private static boolean canActAutomatically(Context c) {
        return isEnabled(c) && AssistantPresence.read(c).allowsAutomaticCare();
    }
    static void setEnabled(Context c, boolean on) { prefs(c).edit().putBoolean(KEY_ENABLED, on).apply(); }

    @Override public void onReceive(Context c, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            ensureScheduled(c);
            RootManager.seedOnBootIfNeeded(c);
        } else if (ACTION_REMINDER.equals(action)) {
            String text = intent.getStringExtra("text");
            if (text == null || text.isEmpty()) text = "Напоминание";
            notifyCare(c, "Напоминание", text, 2001);
            postHint(c, "Напоминаю: " + text);
        } else if (ACTION_DND_OFF.equals(action)) {
            try {
                NotificationManager nm = c.getSystemService(NotificationManager.class);
                if (nm != null && nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL) {
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
                    ActionJournal.add(c, "«Не беспокоить» снят по расписанию", "dnd",
                            String.valueOf(NotificationManager.INTERRUPTION_FILTER_PRIORITY));
                }
            } catch (SecurityException ignored) { }
        } else if (ACTION_CARE_TICK.equals(action)) {
            checkSleepCare(c, false);
            scheduleNextTick(c);
        }
    }

    static void ensureScheduled(Context c) {
        scheduleNextTick(c);
    }

    private static void scheduleNextTick(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 301,
                new Intent(c, CareReceiver.class).setAction(ACTION_CARE_TICK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.setWindow(AlarmManager.RTC, System.currentTimeMillis() + 30L * 60000L, 10L * 60000L, pi);
    }

    static void scheduleReminder(Context c, long atMs, String text) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        int req = (int) (atMs & 0x7fff) + 400;
        PendingIntent pi = PendingIntent.getBroadcast(c, req,
                new Intent(c, CareReceiver.class).setAction(ACTION_REMINDER).putExtra("text", text),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi); }
        catch (SecurityException e) { am.set(AlarmManager.RTC_WAKEUP, atMs, pi); }
    }

    static void scheduleDndOff(Context c, long atMs) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 302,
                new Intent(c, CareReceiver.class).setAction(ACTION_DND_OFF),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi); }
        catch (SecurityException e) { am.set(AlarmManager.RTC_WAKEUP, atMs, pi); }
    }

    /** Lightweight foreground evaluation called from HomeActivity.refreshState(). */
    static void evaluateForeground(Context c, int batteryPct, boolean charging) {
        if (!canActAutomatically(c)) return;
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        PowerManager pm = c.getSystemService(PowerManager.class);

        // 1. Auto battery saver <= 15%
        boolean saving = pm != null && pm.isPowerSaveMode();
        if (CarePolicy.shouldAutoBatterySaver(batteryPct, charging, saving, p.getLong(KEY_LAST_BATT_SAVER, 0L), now)) {
            if (pm != null && AgentTools.setPowerSave(c, pm, true)) {
                p.edit().putLong(KEY_LAST_BATT_SAVER, now).apply();
                ActionJournal.add(c, "Автоэкономия заряда (" + batteryPct + "%)", "saver", "false");
                String msg = "Заряд " + batteryPct + "% — сама включила экономию, чтобы дотянуть до розетки.";
                storeHint(c, msg, true);
                notifyCare(c, "Экономия заряда", msg, 2002);
            }
        }

        // 2. Sleep protection (late screen-on warning & auto night DND)
        checkSleepCare(c, true);

        // 3. Continuous session & daily screen time care
        long lastSeen = p.getLong(KEY_SESSION_LAST, 0L);
        long start = p.getLong(KEY_SESSION_START, 0L);
        if (lastSeen == 0L || (now - lastSeen) > 12L * 60000L) start = now;
        p.edit().putLong(KEY_SESSION_START, start).putLong(KEY_SESSION_LAST, now).apply();
        long continuousMin = (now - start) / 60000L;
        long todayMin = todayScreenMinutes(c);
        if (CarePolicy.shouldWarnScreenTime(continuousMin, todayMin, p.getLong(KEY_LAST_SCREEN_WARN, 0L), now)) {
            p.edit().putLong(KEY_LAST_SCREEN_WARN, now).apply();
            String msg = continuousMin >= 90L
                    ? "Ты уже " + continuousMin + " мин в экране без паузы. Дай глазам передохнуть пару минут."
                    : "Сегодня экран уже " + AgentTools.minutes(todayMin * 60000L) + ". Не забывай про перерывы.";
            storeHint(c, msg, true);
            notifyCare(c, "Перерыв для глаз", msg, 2003);
        }

        // 4. Morning brief (once per morning 05:00..11:30)
        Calendar cal = Calendar.getInstance();
        int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        long todayDay = cal.get(Calendar.YEAR) * 1000L + cal.get(Calendar.DAY_OF_YEAR);
        if (CarePolicy.shouldSendMorningSummary(nowMin, p.getLong(KEY_LAST_MORNING_DAY, 0L), todayDay)) {
            p.edit().putLong(KEY_LAST_MORNING_DAY, todayDay).apply();
            String digest = CareListener.nightDigest(now - 9L * 3600000L);
            String shortBrief = "Доброе утро! " + AgentTools.deviceStatus(c)
                    + (digest.startsWith("[") ? "\nЗа ночь пришли уведомления — напиши «сводка», расскажу." : " За ночь тихо.");
            storeHint(c, shortBrief, true);
            notifyCare(c, "Утренняя сводка glitchOS", shortBrief, 2004);
        }
    }

    private static void checkSleepCare(Context c, boolean screenActive) {
        if (!canActAutomatically(c)) return;
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        Calendar cal = Calendar.getInstance();
        int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        int alarmMin = nextAlarmMinute(c);
        int bedMin = CarePolicy.bedtimeMinute(alarmMin);

        if (CarePolicy.shouldAutoNightDnd(nowMin, bedMin, p.getLong(KEY_LAST_NIGHT_DND, 0L), now)) {
            try {
                NotificationManager nm = c.getSystemService(NotificationManager.class);
                if (nm != null && nm.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_ALL) {
                    int prev = nm.getCurrentInterruptionFilter();
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
                    long wakeAt = alarmMin >= 0 ? AgentTools.nextOccurrence(alarmMin) : AgentTools.nextOccurrence(7 * 60 + 30);
                    scheduleDndOff(c, wakeAt);
                    p.edit().putLong(KEY_LAST_NIGHT_DND, now).apply();
                    String until = CarePolicy.formatMinute(alarmMin >= 0 ? alarmMin : 7 * 60 + 30);
                    ActionJournal.add(c, "Ночной «Не беспокоить» до " + until, "dnd", String.valueOf(prev));
                    storeHint(c, "Включила «Не беспокоить» до " + until + ". Спокойной ночи.", true);
                }
            } catch (SecurityException ignored) { }
        }
        if (screenActive && CarePolicy.shouldWarnBedtime(nowMin, bedMin, p.getLong(KEY_LAST_BED_WARN, 0L), now)) {
            p.edit().putLong(KEY_LAST_BED_WARN, now).apply();
            String msg = alarmMin >= 0
                    ? "Уже поздно, а будильник на " + CarePolicy.formatMinute(alarmMin) + ". Пора отдыхать."
                    : "Уже поздно — пора ложиться спать.";
            storeHint(c, msg, true);
            notifyCare(c, "Пора спать", msg, 2005);
        }
    }

    private static int nextAlarmMinute(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        AlarmManager.AlarmClockInfo next = am == null ? null : am.getNextAlarmClock();
        if (next == null) return -1;
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(next.getTriggerTime());
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
    }

    private static long todayScreenMinutes(Context c) {
        try {
            UsageStatsManager usm = c.getSystemService(UsageStatsManager.class);
            if (usm == null) return 0L;
            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0);
            Map<String, UsageStats> map = usm.queryAndAggregateUsageStats(cal.getTimeInMillis(), System.currentTimeMillis());
            long total = 0L;
            for (UsageStats s : map.values()) {
                if (!c.getPackageName().equals(s.getPackageName())) total += s.getTotalTimeInForeground();
            }
            return total / 60000L;
        } catch (RuntimeException e) { return 0L; }
    }

    static void postHint(Context c, String text) {
        storeHint(c, text, false);
    }

    private static void storeHint(Context c, String text, boolean automatic) {
        prefs(c).edit().putString(KEY_HINT, text).putLong(KEY_HINT_AT, System.currentTimeMillis())
                .putBoolean(KEY_AUTOMATIC_HINT, automatic).apply();
    }

    static String activeTileHint(Context c) {
        SharedPreferences p = prefs(c);
        long at = p.getLong(KEY_HINT_AT, 0L);
        if (at <= 0L || (System.currentTimeMillis() - at) > 2L * 3600000L) return "";
        String t = p.getString(KEY_HINT, "");
        return t.length() > 46 ? t.substring(0, 45) + "…" : t;
    }

    static String consumeDialogHint(Context c) {
        SharedPreferences p = prefs(c);
        long at = p.getLong(KEY_HINT_AT, 0L);
        String t = p.getString(KEY_HINT, "");
        if (t.isEmpty() || (System.currentTimeMillis() - at) > 4L * 3600000L) return null;
        if (p.getBoolean(KEY_AUTOMATIC_HINT, true) && !AssistantPresence.read(c).allowsAutomaticCare()) return null;
        p.edit().remove(KEY_HINT).remove(KEY_HINT_AT).remove(KEY_AUTOMATIC_HINT).apply();
        return t;
    }

    private static void notifyCare(Context c, String title, String text, int id) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Забота помощницы", NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(ch);
            PendingIntent open = PendingIntent.getActivity(c, id,
                    new Intent(c, AssistantActivity.class).putExtra(AssistantActivity.SHOW_WELCOME, false),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(c, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_contour)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build();
            nm.notify(id, n);
        } catch (SecurityException ignored) { }
    }
}
