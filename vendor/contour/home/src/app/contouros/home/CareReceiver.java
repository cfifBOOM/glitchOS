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
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.telephony.TelephonyManager;
import java.util.Calendar;
import java.util.Map;

/** Background & foreground care engine for Myata: reminders, DND suggestions, sleep, battery-before-alarm, shadow log & missed-call finder trigger. */
public final class CareReceiver extends BroadcastReceiver {
    static final String PREFS = "care_engine";
    static final String KEY_ENABLED = "care_enabled";
    static final String KEY_HINT = "care_hint_text";
    static final String KEY_HINT_AT = "care_hint_at";
    private static final String KEY_AUTOMATIC_HINT = "care_hint_automatic";
    private static final String KEY_LAST_NIGHT_DND = "last_night_dnd";
    private static final String KEY_LAST_BED_WARN = "last_bed_warn";
    private static final String KEY_LAST_BATT_SAVER = "last_batt_saver";
    private static final String KEY_LAST_ALARM_BATT = "last_alarm_batt_warn";
    private static final String KEY_LAST_SCREEN_WARN = "last_screen_warn";
    private static final String KEY_LAST_MORNING_DAY = "last_morning_day";
    private static final String KEY_SESSION_START = "session_start_ms";
    private static final String KEY_SESSION_LAST = "session_last_ms";
    private static final String KEY_LAST_ASIDE = "personal_aside_at";
    private static final String KEY_LAST_DIALOG_HINT = "personal_dialog_hint_at";
    private static final String KEY_SHADOW_LOG = "shadow_initiative_log_v1";
    private static final String KEY_WAS_RINGING = "phone_was_ringing";

    static final String ACTION_REMINDER = "app.contouros.home.ACTION_REMINDER";
    static final String ACTION_CARE_TICK = "app.contouros.home.ACTION_CARE_TICK";
    static final String ACTION_VPN_ADD_APP = "app.contouros.home.ACTION_VPN_ADD_APP";
    static final String ACTION_MINI_MYATA = "app.contouros.home.ACTION_MINI_MYATA";
    private static final String CHANNEL_ID = "glitchos_care";
    private static final int NOTIF_MORNING = 2004;
    private static final int NOTIF_ALARM_BATTERY = 2006;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    static boolean isEnabled(Context c) { return prefs(c).getBoolean(KEY_ENABLED, true) && ChoiceProfile.isAiEnabled(c); }
    private static boolean canActAutomatically(Context c) {
        return isEnabled(c) && AssistantPresence.read(c).allowsAutomaticCare();
    }
    static void setEnabled(Context c, boolean on) { prefs(c).edit().putBoolean(KEY_ENABLED, on).apply(); }

    static boolean personalAsidesAllowed(Context c) {
        try {
            return AssistantPresence.personal(c) && canActAutomatically(c)
                    && !ChoiceProfile.isShadowInitiative(c)
                    && !c.getSharedPreferences(QuietTile.PREFERENCES, Context.MODE_PRIVATE)
                            .getBoolean(QuietTile.QUIET, false);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** Foreground only. The caller displays this line outside the conversation history. */
    static String personalAside(Context c) {
        if (!personalAsidesAllowed(c)) return "";
        try {
            SharedPreferences p = prefs(c);
            long now = System.currentTimeMillis();
            if (!CarePolicy.personalAsideDue(now, p.getLong(KEY_LAST_ASIDE, 0L),
                    p.getLong(KEY_LAST_DIALOG_HINT, 0L))) return "";
            long pending = p.getLong(KEY_HINT_AT, 0L);
            if (pending > 0 && now - pending <= 4L * 3600000L) return "";
            String line = alarmAside(c, now);
            if (line.isEmpty()) {
                boolean session = ChoiceProfile.allowsScreenTimeCare(c);
                line = CarePolicy.activityAside(now, CareListener.recentCount(c, now),
                        session ? p.getLong(KEY_SESSION_START, 0L) : 0L,
                        session ? p.getLong(KEY_SESSION_LAST, 0L) : 0L);
            }
            if (!line.isEmpty()) p.edit().putLong(KEY_LAST_ASIDE, now).apply();
            return line;
        } catch (RuntimeException unavailable) {
            return "";
        }
    }

    private static String alarmAside(Context c, long now) {
        boolean battery = ChoiceProfile.allowsBatteryCare(c);
        boolean sleep = ChoiceProfile.allowsSleepCare(c);
        if (!battery && !sleep) return "";
        AlarmManager am = c.getSystemService(AlarmManager.class);
        AlarmManager.AlarmClockInfo next = am == null ? null : am.getNextAlarmClock();
        if (next == null || next.getTriggerTime() <= now) return "";
        long until = next.getTriggerTime() - now;
        if (until < 30L * 60000L || until > 10L * 3600000L) return "";
        int unplugged = -1;
        if (battery) {
            Intent state = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (state != null && state.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) == 0) {
                unplugged = AssistantPresence.percent(state);
            }
        }
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        cal.setTimeInMillis(next.getTriggerTime());
        int alarmMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        return CarePolicy.alarmAside(nowMin, alarmMin, until, unplugged, sleep);
    }

    @Override public void onReceive(Context c, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            ensureScheduled(c);
            RootManager.seedOnBootIfNeeded(c);
            ChoiceProfile.applySystemPrivacy(c);
            PhoneFinderService.syncStandby(c);
            PerformanceGovernor.ensureMonitorStarted(c);
            WallpaperManagerHelper.ensureDefaultAppliedOnce(c);
        } else if (ACTION_MINI_MYATA.equals(action)) {
            Intent open = new Intent(c, AssistantActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            c.startActivity(open);
        } else if (ACTION_VPN_ADD_APP.equals(action)) {
            String pkg = intent.getStringExtra("pkg");
            if (pkg != null && !pkg.isEmpty()) {
                SmartVpnManager.setAppRouted(c, pkg, true);
                if (!SmartVpnManager.isEnabled(c) && SmartVpnManager.activeProfile(c) != null
                        && android.net.VpnService.prepare(c) == null) {
                    SmartVpnManager.setEnabled(c, true);
                }
                String label = SmartVpnManager.appLabel(c, pkg);
                postHint(c, "Приложение «" + label + "» добавлено в список VPN.");
                try {
                    NotificationManager nm = c.getSystemService(NotificationManager.class);
                    if (nm != null) nm.cancel(2077);
                } catch (RuntimeException ignored) { }
            }
        } else if (TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(action)) {
            handlePhoneState(c, intent.getStringExtra(TelephonyManager.EXTRA_STATE));
        } else if (ACTION_REMINDER.equals(action)) {
            String text = intent.getStringExtra("text");
            if (text == null || text.isEmpty()) text = "Напоминание";
            notifyCare(c, "Мята · Напоминание", text, 2001);
            postHint(c, "Напоминаю: " + text);
        } else if (ACTION_CARE_TICK.equals(action)) {
            checkSleepCare(c, false);
            scheduleNextTick(c);
        }
    }

    private static void handlePhoneState(Context c, String state) {
        if (state == null) return;
        SharedPreferences p = prefs(c);
        if (TelephonyManager.EXTRA_STATE_RINGING.equals(state)) {
            p.edit().putBoolean(KEY_WAS_RINGING, true).apply();
        } else if (TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state)) {
            p.edit().putBoolean(KEY_WAS_RINGING, false).apply();
        } else if (TelephonyManager.EXTRA_STATE_IDLE.equals(state)) {
            boolean missed = p.getBoolean(KEY_WAS_RINGING, false);
            p.edit().putBoolean(KEY_WAS_RINGING, false).apply();
            if (missed) PhoneFinderService.onMissedCall(c);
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

    /** Lightweight foreground evaluation called from HomeActivity.refreshState(). */
    static void evaluateForeground(Context c, int batteryPct, boolean charging) {
        if (charging) {
            try {
                NotificationManager nm = c.getSystemService(NotificationManager.class);
                if (nm != null) nm.cancel(NOTIF_ALARM_BATTERY);
            } catch (RuntimeException ignored) { }
        }
        if (!canActAutomatically(c)) return;
        MeetingPlanner.rememberAlarm(c);
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        PowerManager pm = c.getSystemService(PowerManager.class);
        boolean shadow = ChoiceProfile.isShadowInitiative(c);

        // 0. Battery-before-alarm warning (Decisions §6 / Master Spec §4 line 79)
        if (ChoiceProfile.allowsBatteryCare(c)) {
            AlarmManager am = c.getSystemService(AlarmManager.class);
            AlarmManager.AlarmClockInfo nextAlarm = am == null ? null : am.getNextAlarmClock();
            if (nextAlarm != null) {
                long msUntil = nextAlarm.getTriggerTime() - now;
                if (CarePolicy.shouldWarnBatteryBeforeAlarm(batteryPct, charging, msUntil,
                        p.getLong(KEY_LAST_ALARM_BATT, 0L), now)) {
                    p.edit().putLong(KEY_LAST_ALARM_BATT, now).apply();
                    String alarmTime = android.text.format.DateFormat.getTimeFormat(c)
                            .format(new java.util.Date(nextAlarm.getTriggerTime()));
                    String msg = "До будильника в " + alarmTime + " может не хватить заряда (сейчас " + batteryPct + "%). Подключи зарядку сейчас.";
                    storeHint(c, msg, true);
                    notifyCare(c, "Заряд до будильника", msg, NOTIF_ALARM_BATTERY);
                }
            }
        }

        // 1. Auto battery saver <= 15%
        if (ChoiceProfile.allowsBatteryCare(c)) {
            boolean saving = pm != null && pm.isPowerSaveMode();
            if (CarePolicy.shouldAutoBatterySaver(batteryPct, charging, saving, p.getLong(KEY_LAST_BATT_SAVER, 0L), now)) {
                p.edit().putLong(KEY_LAST_BATT_SAVER, now).apply();
                if (shadow) {
                    recordShadowInitiative(c, "Включить экономию заряда при " + batteryPct + "%");
                } else if (pm != null && AgentTools.setPowerSave(c, pm, true)) {
                    ActionJournal.add(c, "Автоэкономия заряда (" + batteryPct + "%)", "saver", "false");
                    String msg = "Заряд " + batteryPct + "% — я сама включила экономию, чтобы дотянуть до розетки.";
                    storeHint(c, msg, true);
                    notifyCare(c, "Мята · Экономия заряда", msg, 2002);
                }
            }
        }

        // 2. Sleep protection (late screen-on warning & night DND suggestion)
        if (ChoiceProfile.allowsSleepCare(c)) {
            checkSleepCare(c, true);
        }

        // 3. Continuous session & daily screen time care
        if (ChoiceProfile.allowsScreenTimeCare(c)) {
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
                if (shadow) recordShadowInitiative(c, "Напомнить о перерыве для глаз (" + continuousMin + " мин)");
                else { storeHint(c, msg, true); notifyCare(c, "Мята · Перерыв для глаз", msg, 2003); }
            }
        }

        // 4. Morning brief (once per morning 05:00..11:30)
        if (ChoiceProfile.allowsMorningBrief(c)) {
            Calendar cal = Calendar.getInstance();
            int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
            long todayDay = cal.get(Calendar.YEAR) * 1000L + cal.get(Calendar.DAY_OF_YEAR);
            if (CarePolicy.shouldSendMorningSummary(nowMin, p.getLong(KEY_LAST_MORNING_DAY, 0L), todayDay)) {
                p.edit().putLong(KEY_LAST_MORNING_DAY, todayDay).apply();
                if (shadow) {
                    recordShadowInitiative(c, "Показать утреннюю сводку дня");
                } else {
                    String digest = ChoiceProfile.allowsNotificationRead(c) ? CareListener.nightDigest(now - 9L * 3600000L) : "";
                    String shortBrief = "Доброе утро! " + AgentTools.deviceStatus(c)
                            + (digest.startsWith("[") ? "\nЗа ночь пришли уведомления — напиши «сводка», расскажу." : " За ночь тихо.");
                    storeHint(c, shortBrief, true);
                    notifyCare(c, "Утренняя сводка Мяты", shortBrief, NOTIF_MORNING);
                }
            }
        }
    }

    private static void checkSleepCare(Context c, boolean screenActive) {
        if (!canActAutomatically(c) || !ChoiceProfile.allowsSleepCare(c)) return;
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        Calendar cal = Calendar.getInstance();
        int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        int alarmMin = nextAlarmMinute(c);
        int bedMin = CarePolicy.bedtimeMinute(alarmMin);
        boolean shadow = ChoiceProfile.isShadowInitiative(c);

        if (CarePolicy.shouldAutoNightDnd(nowMin, bedMin, p.getLong(KEY_LAST_NIGHT_DND, 0L), now)) {
            p.edit().putLong(KEY_LAST_NIGHT_DND, now).apply();
            String until = CarePolicy.formatMinute(alarmMin >= 0 ? alarmMin : 7 * 60 + 30);
            if (shadow) {
                recordShadowInitiative(c, "Включить ночной «Не беспокоить» до " + until);
            } else {
                try {
                    NotificationManager nm = c.getSystemService(NotificationManager.class);
                    if (nm != null && nm.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_ALL) {
                        // Recurring changes belong to Android schedules. Never create an app rule.
                        storeHint(c, "Если хочешь тишины до " + until
                                + ", скажи «Включи не беспокоить до " + until + "».", true);
                    }
                } catch (SecurityException ignored) { }
            }
        }
        if (screenActive && CarePolicy.shouldWarnBedtime(nowMin, bedMin, p.getLong(KEY_LAST_BED_WARN, 0L), now)) {
            p.edit().putLong(KEY_LAST_BED_WARN, now).apply();
            String msg = alarmMin >= 0
                    ? "Уже поздно, а будильник на " + CarePolicy.formatMinute(alarmMin) + ". Пора отдыхать."
                    : "Уже поздно — пора ложиться спать.";
            if (shadow) recordShadowInitiative(c, "Предупредить о позднем времени сна");
            else { storeHint(c, msg, true); notifyCare(c, "Мята · Пора спать", msg, 2005); }
        }
    }

    static void recordShadowInitiative(Context c, String proposal) {
        SharedPreferences p = prefs(c);
        String time = android.text.format.DateFormat.getTimeFormat(c).format(new java.util.Date());
        String prev = p.getString(KEY_SHADOW_LOG, "");
        String next = time + " · " + proposal + (prev.isEmpty() ? "" : "\n" + prev);
        if (next.length() > 2400) next = next.substring(0, 2400);
        p.edit().putString(KEY_SHADOW_LOG, next).apply();
    }

    static String readShadowLog(Context c) { return prefs(c).getString(KEY_SHADOW_LOG, ""); }
    static void clearShadowLog(Context c) { prefs(c).edit().remove(KEY_SHADOW_LOG).apply(); }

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

    static void invalidateNotificationBrief(Context c) {
        SharedPreferences p = prefs(c);
        String hint = p.getString(KEY_HINT, "");
        if (p.getBoolean(KEY_AUTOMATIC_HINT, true) && (hint.startsWith("Доброе утро!")
                || hint.contains("[Данные уведомлений"))) {
            p.edit().remove(KEY_HINT).remove(KEY_HINT_AT).remove(KEY_AUTOMATIC_HINT).apply();
        }
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(NOTIF_MORNING);
        } catch (RuntimeException ignored) {}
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
        SharedPreferences.Editor edit = p.edit().remove(KEY_HINT).remove(KEY_HINT_AT).remove(KEY_AUTOMATIC_HINT);
        if (personalAsidesAllowed(c)) edit.putLong(KEY_LAST_DIALOG_HINT, System.currentTimeMillis());
        edit.apply();
        return t;
    }

    private static void notifyCare(Context c, String title, String text, int id) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Забота Мяты", NotificationManager.IMPORTANCE_DEFAULT);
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
