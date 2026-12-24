package app.contouros.home;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageEventsQuery;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.AlarmClock;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** No message text is persisted here or used as an intent argument, coordinate or model instruction. */
final class MeetingPlanner {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService TASKS = Executors.newSingleThreadExecutor();
    private static final String CLOCK = "com.android.deskclock";
    private static final long MIN = 60000L, HOUR = 60L * MIN;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM · HH:mm", Locale.ROOT);
    private static final String NO_ALARM = "Будильник не отправлен. Проверь время и источник.";
    private static final String OPEN = "Проверь будильники в «Часах».";
    private static final class Row {
        final CareListener.Item item;
        final MeetingPlan plan;
        Row(CareListener.Item item, MeetingPlan p) { this.item = item; this.plan = p; }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("meeting_clock_v1", Context.MODE_PRIVATE);
    }
    private static String date(long at) {
        return DATE.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()));
    }
    private static long next(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        AlarmManager.AlarmClockInfo info = am == null ? null : am.getNextAlarmClock();
        return info == null ? 0L : info.getTriggerTime();
    }
    private static boolean sleepAllowed(Context c) {
        return ChoiceProfile.allowsSleepCare(c) && ChoiceProfile.allowsScreenTimeCare(c)
                && ChoiceProfile.allowsNotificationRead(c) && CareReceiver.isEnabled(c);
    }

    // An alarm disappears from getNextAlarmClock() when it fires. Keep only the next boundary.
    static void rememberAlarm(Context c) {
        try {
            if (!sleepAllowed(c)) return;
            long time = next(c), now = System.currentTimeMillis();
            SharedPreferences p = prefs(c);
            long previous = p.getLong("boundary", 0L);
            if (previous > 0 && previous <= now && now - previous < 6L * HOUR) return;
            if (time > now && time - now <= 18L * HOUR && time != previous) {
                p.edit().putLong("boundary", time).apply();
            }
        } catch (RuntimeException unavailable) { /* No inference from missing data. */ }
    }

    private static boolean locked(Context c) {
        KeyguardManager keyguard = c.getSystemService(KeyguardManager.class);
        PowerManager power = c.getSystemService(PowerManager.class);
        return keyguard != null && keyguard.isKeyguardLocked() && power != null && !power.isInteractive();
    }

    private static boolean asleep(Context c, long now) {
        if (Build.VERSION.SDK_INT < 35 || !locked(c) || !sleepAllowed(c)) return false;
        UsageStatsManager us = c.getSystemService(UsageStatsManager.class);
        if (us == null) return false;
        UsageEvents events = us.queryEvents(new UsageEventsQuery.Builder(now - 14L * 24L * HOUR, now)
                .setEventTypes(UsageEvents.Event.KEYGUARD_SHOWN, UsageEvents.Event.KEYGUARD_HIDDEN,
                        UsageEvents.Event.DEVICE_SHUTDOWN, UsageEvents.Event.DEVICE_STARTUP).build());
        if (events == null) return false;
        SleepPattern pattern = new SleepPattern(ZoneId.systemDefault());
        UsageEvents.Event e = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            if (!events.getNextEvent(e)) return false;
            if (e.getEventType() == UsageEvents.Event.KEYGUARD_SHOWN) pattern.lock(e.getTimeStamp());
            else if (e.getEventType() == UsageEvents.Event.KEYGUARD_HIDDEN) pattern.unlock(e.getTimeStamp());
            else pattern.interrupt(e.getTimeStamp());
        }
        return pattern.likely(now, locked(c), prefs(c).getLong("boundary", 0));
    }

    private static MeetingPlan parse(CareListener.Item item, long now) {
        MeetingPlan m = MeetingPlan.parse(item.body, item.time, now, ZoneId.systemDefault());
        if (m == null) m = MeetingPlan.parse(item.title + " " + item.body, item.time, now, ZoneId.systemDefault());
        return m;
    }
    private static boolean changed(Context c, CareListener.Item item) {
        return latest(c, item) != item;
    }
    private static CareListener.Item latest(Context c, CareListener.Item item) {
        for (CareListener.Item later : CareListener.allowedItems(c)) {
            if (later == item) return item;
            if (PlanRules.sameThread(item.pkg, item.chatKey, later.pkg, later.chatKey)
                    && later.time >= item.time) return later;
        }
        return null;
    }
    private static boolean eligible(Context c, CareListener.Item item, MeetingSettings s, long now) {
        if (!CareListener.autoAllowed(c, item) || !sleepAllowed(c) || !locked(c)
                || !AssistantPresence.read(c).allowsAutomaticCare() || ChoiceProfile.isShadowInitiative(c)
                || c.getSharedPreferences(QuietTile.PREFERENCES, Context.MODE_PRIVATE)
                        .getBoolean(QuietTile.QUIET, false) || changed(c, item)) return false;
        if (s.changed != MeetingSettings.read(c).changed || (!s.online && s.manual <= 0)) return false;
        long last = prefs(c).getLong("attempt", 0);
        if (now - last < 6L * HOUR) return false;
        return PlanRules.actionable(item.title, item.body, s.place, item.time, s.changed, now, ZoneId.systemDefault());
    }
    static void onPosted(Context context, CareListener.Item item) {
        if (!CareListener.autoAllowed(context, item)) return;
        Context c = context.getApplicationContext();
        // Keep only an eligible appointment awake briefly. Delays measured in uptime alone
        // can miss the decision window in deep sleep. Never hold the display on.
        MeetingSettings config = MeetingSettings.read(c);
        if (!eligible(c, item, config, System.currentTimeMillis())) return;
        if (System.currentTimeMillis() - prefs(c).getLong("checked", 0L) < 5L * MIN) return;
        prefs(c).edit().putLong("checked", System.currentTimeMillis()).apply();
        PowerManager pm = c.getSystemService(PowerManager.class);
        if (pm == null) return;
        PowerManager.WakeLock cpu = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Myata:appointment");
        cpu.setReferenceCounted(false);
        cpu.acquire(26000L);
        MAIN.postDelayed(() -> TASKS.execute(() -> {
            try {
                long now = System.currentTimeMillis();
                MeetingSettings s = MeetingSettings.read(c);
                if (!eligible(c, item, s, now) || !asleep(c, now)) return;
                MeetingPlan plan = parse(item, now);
                if (plan == null || plan.eventMs <= 0 || !plan.issue.isEmpty()) return;
                long lastLookup = prefs(c).getLong("lookup", 0L);
                if (s.online && (now - lastLookup < 15L * MIN || !eligible(c, item, s, now))) return;
                if (s.online) prefs(c).edit().putLong("lookup", now).apply();
                int travel = trip(s, plan.eventMs, now);
                if (travel <= 0 || travel > 480) return;
                long[] times = MeetingPlan.times(plan.eventMs, s.ready, travel, s.reserve);
                if (!asleep(c, System.currentTimeMillis())) return;
                MAIN.post(() -> {
                    try {
                        long at = System.currentTimeMillis();
                        if (!eligible(c, item, s, at)) return;
                        MeetingPlan fresh = parse(item, at);
                        if (fresh == null || fresh.eventMs != plan.eventMs) return;
                        if (!SleepPattern.validWake(at, times[0], plan.eventMs, next(c), ZoneId.systemDefault())) return;
                        send(c, times[0], true);
                    } catch (RuntimeException ignored) { /* No retry without confirmation. */ }
                });
            } catch (RuntimeException unavailable) { /* Keep it a suggestion. */ }
            finally {
                MAIN.post(() -> { if (cpu.isHeld()) cpu.release(); });
            }
        }), 4500L);
    }

    private static int trip(MeetingSettings s, long event, long now) {
        if (!s.online) return s.manual;
        return RouteEstimate.minutes(s.key, s.origin, s.destination, s.mode, event - s.reserve * MIN, now);
    }

    // A dispatch is not confirmation from DeskClock. Never dismiss or replace existing alarms.
    private static boolean send(Context c, long wake, boolean automatic) {
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        if (wake < now + MIN || OfflineCommand.stockMinute(wake, now, zone) != wake) return false;
        SharedPreferences p = prefs(c);
        if (p.getLong("requested", 0L) == wake) return false;
        java.time.LocalTime time = Instant.ofEpochMilli(wake).atZone(zone).toLocalTime();
        Intent request = new Intent(AlarmClock.ACTION_SET_ALARM).setPackage(CLOCK)
                .putExtra(AlarmClock.EXTRA_HOUR, time.getHour()).putExtra(AlarmClock.EXTRA_MINUTES, time.getMinute())
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Мята · Встреча " + date(wake))
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        if (!(c instanceof Activity)) request.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        p.edit().putLong("attempt", now).putLong("requested", wake)
                .putBoolean("automatic", automatic).putBoolean("dispatched", false).apply();
        try {
            c.startActivity(request);
            p.edit().putBoolean("dispatched", true).apply();
            return true;
        } catch (RuntimeException unavailable) {
            p.edit().remove("requested").apply();
            return false;
        }
    }

    private static void protect(AlertDialog d) {
        if (d.getWindow() != null) d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();
    }

    private static void tell(Activity a, String message) {
        if (!a.isFinishing() && !a.isDestroyed()) Toast.makeText(a, message, Toast.LENGTH_LONG).show();
    }

    static void show(Activity a) {
        long now = System.currentTimeMillis();
        List<Row> rows = new ArrayList<>();
        for (CareListener.Item it : CareListener.allowedItems(a)) {
            if (!CareListener.currentForPlan(a, it)) continue;
            MeetingPlan plan = parse(it, now);
            if (plan != null) rows.add(new Row(it, plan));
        }
        rows.sort(Comparator.comparingLong((Row r) -> r.plan.eventMs > 0L ? r.plan.eventMs : Long.MAX_VALUE));
        List<String> lines = new ArrayList<>();
        MeetingSettings s = MeetingSettings.read(a);
        lines.add(s.place.isEmpty() ? "Задать маршрут и время на сборы" :
                s.place + "   ·   Сборы " + s.ready + " мин\n" + (s.online ? "Яндекс Карты" :
                        (s.manual > 0 ? s.manual + " мин в пути" : "Уточнить дорогу")) + "   ·   Запас " + s.reserve + " мин");
        SharedPreferences p = prefs(a);
        long wake = p.getLong("requested", 0L);
        boolean recent = wake > now - 12L * HOUR;
        if (recent) {
            String status = p.getBoolean("automatic", false) ? "Автозапрос" : "Запрос";
            try {
                if (next(a) == wake) status = "Ближайший сигнал совпадает";
            } catch (RuntimeException ignored) {}
            lines.add(status + "   ·   " + date(wake) + "\nПроверить или отменить в Часах");
        }
        int first = lines.size();
        for (Row row : rows) {
            lines.add(row.item.app + "   ·   " + (row.plan.eventMs > 0L ? date(row.plan.eventMs) : "Проверить")
                    + "\n" + (row.plan.issue.isEmpty() ? "Рассчитать подъём и выход" : row.plan.issue));
        }
        if (rows.isEmpty()) lines.add(!ChoiceProfile.allowsNotificationRead(a) ? "Чтение уведомлений выключено"
                : !CareListener.isConnected() ? "Уведомления пока недоступны" : "В недавних уведомлениях встреч нет");
        AlertDialog d = new AlertDialog.Builder(a).setTitle("Мята  /  Расписание и подъём")
                .setItems(lines.toArray(new String[0]), (dialog, n) -> {
                    if (n == 0) MeetingSettings.show(a, () -> show(a));
                    else if (recent && n == 1) SystemAlarms.open(a);
                    else if (n >= first && n - first < rows.size()) detail(a, rows.get(n - first));
                }).setPositiveButton("Закрыть", null)
                .setNeutralButton("Как это работает", (dialog, n) -> explain(a)).create();
        protect(d);
    }

    private static void explain(Activity a) {
        protect(new AlertDialog.Builder(a).setTitle("Когда я поставлю будильник")
                .setMessage("Я вижу до 30 недавних уведомлений. Если текст обрезан, лучше проверь оригинал. "
                        + "При переносе или отмене проверь и старый сигнал в Часах. Я сама его не удаляю.\n\n"
                        + "Для автоподъёма выбери «Авто» у доверенного источника и сохрани знакомый маршрут. "
                        + "Нужны разрешения на уведомления, сон и экранное время. В тишине и теневом режиме я не вмешиваюсь.\n\n"
                        + "Мне нужны хотя бы три похожие долгие блокировки и сейчас минимум полчаса с погасшим экраном под замком. "
                        + "Это только оценка сна. После замеченного будильника я считаю, что ты уже встал.\n\n"
                        + "Отправляю запрос только на ближайший подходящий сигнал в пределах суток. "
                        + "Проверяй его в Часах. Если данные неполные, оставлю предложение здесь.")
                .setPositiveButton("Назад", (dialog,n) -> show(a)).create());
    }

    private static void detail(Activity a, Row row) {
        if (!CareListener.currentForPlan(a, row.item)) { tell(a, "Источник изменился."); return; }
        MeetingSettings s = MeetingSettings.read(a);
        String excerpt = row.item.title + "\n" + row.item.body;
        MeetingPlan m = parse(row.item, System.currentTimeMillis());
        if (m == null || m.eventMs != row.plan.eventMs || m.eventMs == 0L) {
            protect(new AlertDialog.Builder(a).setTitle(row.item.app)
                    .setMessage(excerpt + "\n\n" + (m == null ? "Проверь время встречи." : m.issue))
                    .setPositiveButton("Понятно", null)
                    .setNeutralButton("Часы", (dialog,n) -> SystemAlarms.open(a)).create());
            return;
        }
        boolean matches = PlanRules.matches(row.item.body, s.place);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int dp = Math.round(a.getResources().getDisplayMetrics().density);
        box.setPadding(22 * dp, 10 * dp, 22 * dp, 8 * dp);
        TextView text = new TextView(a);
        text.setText(excerpt + "\n\n" + (changed(a, row.item) ? "Есть сообщение новее. Перепроверь встречу.\n" : "")
                + (matches ? "Место похоже на «" + s.place + "»." : "Укажи дорогу для этой встречи.")
                + "\nСборы " + s.ready + " мин   ·   Запас " + s.reserve + " мин");
        box.addView(text);
        EditText mins = new EditText(a);
        mins.setInputType(InputType.TYPE_CLASS_NUMBER);
        mins.setHint("Дорога в минутах");
        if (matches && s.manual > 0) mins.setText(String.valueOf(s.manual));
        box.addView(mins);
        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle("Встреча   " + date(m.eventMs)).setView(box)
                .setNegativeButton("Назад", (dialog,n) -> show(a))
                .setPositiveButton("Рассчитать", null);
        if (matches && s.online) {
            b.setNeutralButton("По картам", (dialog,n) -> {
                tell(a, "Проверяю знакомый маршрут…");
                TASKS.execute(() -> {
                    if (!CareListener.currentForPlan(a, row.item) || s.changed != MeetingSettings.read(a).changed) return;
                    int result = trip(s, m.eventMs, System.currentTimeMillis());
                    MAIN.post(() -> confirm(a, row, s, result));
                });
            });
        }
        AlertDialog d = b.create();
        protect(d);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int value;
            try { value = Integer.parseInt(mins.getText().toString()); }
            catch (NumberFormatException ignored) { value = -1; }
            if (value < 0 || value > 480) { mins.setError("От 0 до 480 минут"); return; }
            d.dismiss();
            confirm(a, row, s, value);
        });
    }

    private static void confirm(Activity a, Row row, MeetingSettings s, int travel) {
        if (a.isFinishing() || a.isDestroyed()) return;
        if (!CareListener.currentForPlan(a, row.item) || s.changed != MeetingSettings.read(a).changed) {
            tell(a, "Проверь источник и маршрут заново."); return;
        }
        if (travel < 0 || travel > 480) { tell(a, "Нет оценки дороги. Введи время вручную."); detail(a,row); return; }
        if (changed(a, row.item)) { tell(a, "Пришло сообщение новее. Сверь время в переписке."); return; }
        CareListener.Item newest = row.item;
        long event = row.plan.eventMs;
        long[] times = MeetingPlan.times(event, s.ready, travel, s.reserve);
        long now = System.currentTimeMillis();
        boolean fits = times[0] >= now + MIN && OfflineCommand.stockMinute(times[0], now, ZoneId.systemDefault()) == times[0];
        String body = "Подъём    " + date(times[0]) + "\nВыход        " + date(times[1])
                + "\nВстреча     " + date(event) + "\n\n" + s.ready + " мин на сборы, "
                + travel + " мин в пути и " + s.reserve + " мин в запасе.";
        if (!fits) body += "\n\n" + (times[0] < now + MIN ? "Для подъёма уже поздно." :
                "В Часах пока нельзя выбрать эту дату. Вернись ближе к встрече.");
        AlertDialog.Builder d = new AlertDialog.Builder(a).setTitle("Проверим план?").setMessage(body)
                .setNegativeButton("Изменить", (dialog,n) -> detail(a, row));
        if (fits) d.setPositiveButton("В Часы", (dialog,n) -> {
            long at = System.currentTimeMillis();
            MeetingPlan fresh = parse(row.item, at);
            if (!CareListener.currentForPlan(a, row.item) || newest != latest(a, row.item) || fresh == null || fresh.eventMs != event
                    || s.changed != MeetingSettings.read(a).changed || !send(a, times[0], false)) {
                tell(a, NO_ALARM);
            } else tell(a, "Запрос на " + date(times[0]) + " передан. " + OPEN);
        });
        protect(d.create());
    }
}
