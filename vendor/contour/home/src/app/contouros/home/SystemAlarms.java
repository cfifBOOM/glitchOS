package app.contouros.home;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.AlarmClock;
import android.text.format.DateFormat;
import android.widget.Toast;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Date;

/** User requests go to Android's clock handler. It owns the alarms and their sound. */
final class SystemAlarms {
    private static final String LABEL = "Помощница glitchOS";
    private static final String UNAVAILABLE = "Не удалось передать запрос. Проверь, что на телефоне включено приложение «Часы».";
    private static boolean legacyChecked;

    private static boolean start(Context context, Intent request) {
        if (!(context instanceof Activity)) request.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(request);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    private static boolean setTime(Context context, LocalTime time) {
        return start(context, new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, time.getHour())
                .putExtra(AlarmClock.EXTRA_MINUTES, time.getMinute())
                .putExtra(AlarmClock.EXTRA_MESSAGE, LABEL)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true));
    }

    static String set(Context context, OfflineCommand command) {
        LocalTime time;
        if (command.kind == OfflineCommand.Kind.AT) {
            time = LocalTime.of(command.hour, command.minute);
        } else {
            long now = System.currentTimeMillis();
            ZoneId zone = ZoneId.systemDefault();
            long at = OfflineCommand.stockMinute(command.triggerAt(now, zone), now, zone);
            if (at < 0) return "Для этого интервала важно указать дату или часовой пояс. Выбери время в приложении «Часы».";
            time = Instant.ofEpochMilli(at).atZone(zone).toLocalTime();
        }
        return setTime(context, time) ? "Передала в «Часы» будильник на " + time + "." : UNAVAILABLE;
    }

    static boolean open(Context context) {
        return start(context, new Intent(AlarmClock.ACTION_SHOW_ALARMS));
    }

    static String show(Context context) {
        return open(context) ? "Открыла будильники в «Часах»." : UNAVAILABLE;
    }

    static String dismiss(Context context) {
        Intent request = new Intent(AlarmClock.ACTION_DISMISS_ALARM)
                .putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL)
                .putExtra(AlarmClock.EXTRA_MESSAGE, LABEL);
        return start(context, request) ? "Попросила «Часы» отключить будильник с меткой «" + LABEL + "»." : UNAVAILABLE;
    }

    static String next(Context context) {
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        AlarmManager.AlarmClockInfo alarm = manager == null ? null : manager.getNextAlarmClock();
        if (alarm == null) return "На телефоне нет запланированного будильника.";
        Date time = new Date(alarm.getTriggerTime());
        return "Ближайший будильник на телефоне — " + DateFormat.getDateFormat(context).format(time)
                + " в " + DateFormat.getTimeFormat(context).format(time) + ".";
    }

    // Versions through 0.6.0 stored one private alarm. Do the one-time handoff from a visible activity.
    static void migrateLegacy(Activity activity) {
        if (legacyChecked) return;
        Context storage = activity.createDeviceProtectedStorageContext();
        SharedPreferences old = storage.getSharedPreferences("assistant_alarm_v1", Context.MODE_PRIVATE);
        String state = old.getString("state", "");
        long at = old.getLong("at", 0);
        long now = System.currentTimeMillis();
        if ("waiting".equals(state) && at > now) {
            ZoneId zone = ZoneId.systemDefault();
            long minute = OfflineCommand.stockMinute(at, now, zone);
            if (minute < 0 || !setTime(activity, Instant.ofEpochMilli(minute).atZone(zone).toLocalTime())) {
                String time = DateFormat.getTimeFormat(activity).format(new Date(at));
                Toast.makeText(activity, "Старый будильник на " + time + " не перенесён. Проверь его в «Часах».",
                        Toast.LENGTH_LONG).show();
                return;
            }
        } else if ("waiting".equals(state) || "ringing".equals(state)) {
            Toast.makeText(activity, "Время будильника из предыдущей версии уже наступило.", Toast.LENGTH_LONG).show();
        }

        String id = old.getString("id", "");
        if (!id.isEmpty()) {
            Intent fire = new Intent("app.contouros.home.ALARM_FIRE")
                    .setClassName(activity.getPackageName(), "app.contouros.home.AlarmReceiver")
                    .setData(Uri.parse("glitchos-alarm:" + id));
            PendingIntent pending = PendingIntent.getBroadcast(activity, 0, fire,
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
            if (pending != null) {
                activity.getSystemService(AlarmManager.class).cancel(pending);
                pending.cancel();
            }
        }
        NotificationManager notifications = activity.getSystemService(NotificationManager.class);
        if (notifications.getNotificationChannel("assistant_alarms_v1") != null)
            notifications.deleteNotificationChannel("assistant_alarms_v1");
        old.edit().clear().apply();
        legacyChecked = true;
    }
}
