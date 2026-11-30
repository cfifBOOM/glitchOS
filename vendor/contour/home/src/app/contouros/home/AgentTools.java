package app.contouros.home;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.provider.AlarmClock;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Executes whitelisted assistant actions immediately and records undo info in ActionJournal. */
final class AgentTools {
    static final class Result {
        final String text;
        final boolean untrusted; // contains third-party text (notifications) -> no further tool calls
        Result(String text, boolean untrusted) { this.text = text; this.untrusted = untrusted; }
    }

    private static boolean torchOn;

    static Result run(Context c, ToolCatalog.Call call) {
        try {
            return new Result(exec(c, call.name, call.args), "notifications_summary".equals(call.name));
        } catch (SecurityException e) {
            return new Result("Нет системного права для «" + call.name + "»: " + e.getMessage(), false);
        } catch (RuntimeException e) {
            return new Result("Не получилось выполнить «" + call.name + "».", false);
        }
    }

    private static boolean on(Map<String, Object> a) { return "on".equalsIgnoreCase(ToolCatalog.strArg(a, "state")); }

    private static String exec(Context c, String name, Map<String, Object> a) {
        switch (name) {
            case "set_timer": {
                int min = Math.max(1, Math.min(1440, ToolCatalog.intArg(a, "minutes", 0)));
                Intent i = new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, min * 60)
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                String label = ToolCatalog.strArg(a, "label");
                if (label != null) i.putExtra(AlarmClock.EXTRA_MESSAGE, label);
                c.startActivity(i);
                ActionJournal.add(c, "Таймер на " + min + " мин", null, null);
                return "Таймер на " + min + " мин запущен.";
            }
            case "set_alarm": {
                int m = ToolCatalog.clock(ToolCatalog.strArg(a, "time"));
                if (m < 0) return "Не поняла время будильника.";
                Intent i = new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, m / 60)
                        .putExtra(AlarmClock.EXTRA_MINUTES, m % 60).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, "Помощница glitchOS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
                String t = String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60);
                ActionJournal.add(c, "Будильник на " + t, null, null);
                return "Будильник на " + t + " поставлен.";
            }
            case "set_reminder": {
                int min = Math.max(1, Math.min(1440, ToolCatalog.intArg(a, "minutes", 0)));
                String text = ToolCatalog.strArg(a, "text");
                CareReceiver.scheduleReminder(c, System.currentTimeMillis() + min * 60000L, text == null ? "Напоминание" : text);
                ActionJournal.add(c, "Напоминание через " + min + " мин: " + text, null, null);
                return "Напомню через " + min + " мин.";
            }
            case "do_not_disturb": {
                NotificationManager nm = c.getSystemService(NotificationManager.class);
                int prev = nm.getCurrentInterruptionFilter();
                boolean enable = on(a);
                nm.setInterruptionFilter(enable ? NotificationManager.INTERRUPTION_FILTER_PRIORITY : NotificationManager.INTERRUPTION_FILTER_ALL);
                String until = "";
                int m = ToolCatalog.clock(ToolCatalog.strArg(a, "until"));
                if (enable && m >= 0) {
                    CareReceiver.scheduleDndOff(c, nextOccurrence(m));
                    until = String.format(Locale.ROOT, " до %02d:%02d", m / 60, m % 60);
                }
                ActionJournal.add(c, (enable ? "«Не беспокоить» включён" : "«Не беспокоить» выключен") + until, "dnd", String.valueOf(prev));
                return enable ? "«Не беспокоить» включён" + until + "." : "«Не беспокоить» выключен.";
            }
            case "wifi": {
                WifiManager w = c.getSystemService(WifiManager.class);
                boolean prev = w.isWifiEnabled();
                boolean ok = w.setWifiEnabled(on(a));
                if (ok) ActionJournal.add(c, on(a) ? "Wi-Fi включён" : "Wi-Fi выключен", "wifi", String.valueOf(prev));
                return ok ? (on(a) ? "Wi-Fi включён." : "Wi-Fi выключен.") : "Система не дала переключить Wi-Fi.";
            }
            case "bluetooth": {
                BluetoothAdapter bt = c.getSystemService(BluetoothManager.class).getAdapter();
                if (bt == null) return "Bluetooth недоступен.";
                boolean prev = bt.isEnabled();
                boolean ok = on(a) ? bt.enable() : bt.disable();
                if (ok) ActionJournal.add(c, on(a) ? "Bluetooth включён" : "Bluetooth выключен", "bt", String.valueOf(prev));
                return ok ? (on(a) ? "Bluetooth включается." : "Bluetooth выключается.") : "Система не дала переключить Bluetooth.";
            }
            case "brightness": {
                int prevMode = Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
                int prevLevel = Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
                Object auto = a.get("auto");
                if (Boolean.TRUE.equals(auto)) {
                    Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 1);
                    ActionJournal.add(c, "Автояркость включена", "brightness", prevMode + ":" + prevLevel);
                    return "Включила автояркость.";
                }
                int pct = Math.max(0, Math.min(100, ToolCatalog.intArg(a, "level", 50)));
                Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
                Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, Math.max(1, pct * 255 / 100));
                ActionJournal.add(c, "Яркость " + pct + "%", "brightness", prevMode + ":" + prevLevel);
                return "Яркость " + pct + "%.";
            }
            case "flashlight": {
                CameraManager cm = c.getSystemService(CameraManager.class);
                try {
                    for (String id : cm.getCameraIdList()) {
                        Boolean flash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                        if (Boolean.TRUE.equals(flash)) {
                            cm.setTorchMode(id, on(a));
                            torchOn = on(a);
                            ActionJournal.add(c, torchOn ? "Фонарик включён" : "Фонарик выключен", "torch", String.valueOf(!torchOn));
                            return torchOn ? "Фонарик включён." : "Фонарик выключен.";
                        }
                    }
                } catch (Exception e) { return "Фонарик сейчас занят камерой."; }
                return "Фонарика нет.";
            }
            case "ringer": {
                AudioManager am = c.getSystemService(AudioManager.class);
                int prev = am.getRingerMode();
                String mode = ToolCatalog.strArg(a, "mode");
                int target = "silent".equals(mode) ? AudioManager.RINGER_MODE_SILENT
                        : "vibrate".equals(mode) ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL;
                am.setRingerMode(target);
                ActionJournal.add(c, "Режим звонка: " + mode, "ringer", String.valueOf(prev));
                return "Режим звонка: " + ("silent".equals(mode) ? "без звука" : "vibrate".equals(mode) ? "вибрация" : "обычный") + ".";
            }
            case "battery_saver": {
                PowerManager pm = c.getSystemService(PowerManager.class);
                boolean prev = pm.isPowerSaveMode();
                boolean ok = setPowerSave(c, pm, on(a));
                if (ok) ActionJournal.add(c, on(a) ? "Экономия заряда включена" : "Экономия заряда выключена", "saver", String.valueOf(prev));
                return ok ? (on(a) ? "Включила экономию заряда." : "Выключила экономию заряда.") : "Система не дала переключить экономию.";
            }
            case "adblock": return setAdblock(c, on(a), ToolCatalog.strArg(a, "provider"));
            case "vpn_tethering": return setVpnTethering(c, on(a));
            case "open_app": return openApp(c, ToolCatalog.strArg(a, "name"));
            case "open_settings": return openSettings(c, ToolCatalog.strArg(a, "page"));
            case "screen_time": return screenTime(c);
            case "notifications_summary": return CareListener.digest(c);
            case "device_status": return deviceStatus(c);
            default: return "Неизвестное действие.";
        }
    }

    static long nextOccurrence(int minuteOfDay) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        cal.set(Calendar.MINUTE, minuteOfDay % 60);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_MONTH, 1);
        return cal.getTimeInMillis();
    }

    private static String openApp(Context c, String name) {
        if (name == null || name.isEmpty()) return "Какое приложение открыть?";
        PackageManager pm = c.getPackageManager();
        List<ResolveInfo> list = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        String needle = name.toLowerCase(Locale.getDefault()).trim();
        ResolveInfo best = null;
        int bestScore = 0;
        for (ResolveInfo r : list) {
            String label = r.loadLabel(pm).toString().toLowerCase(Locale.getDefault());
            int score = label.equals(needle) ? 3 : label.startsWith(needle) ? 2 : label.contains(needle) || needle.contains(label) ? 1 : 0;
            if (score > bestScore) { bestScore = score; best = r; }
        }
        if (best == null) return "Не нашла приложение «" + name + "».";
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(best.activityInfo.packageName, best.activityInfo.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        c.startActivity(i);
        String label = best.loadLabel(pm).toString();
        ActionJournal.add(c, "Открыто: " + label, null, null);
        return "Открываю «" + label + "».";
    }

    private static String openSettings(Context c, String page) {
        String action;
        switch (page == null ? "main" : page) {
            case "wifi": action = Settings.ACTION_WIFI_SETTINGS; break;
            case "bluetooth": action = Settings.ACTION_BLUETOOTH_SETTINGS; break;
            case "battery": action = Intent.ACTION_POWER_USAGE_SUMMARY; break;
            case "display": action = Settings.ACTION_DISPLAY_SETTINGS; break;
            case "sound": action = Settings.ACTION_SOUND_SETTINGS; break;
            case "apps": action = Settings.ACTION_APPLICATION_SETTINGS; break;
            case "notifications": action = Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS; break;
            case "storage": action = Settings.ACTION_INTERNAL_STORAGE_SETTINGS; break;
            default: action = Settings.ACTION_SETTINGS;
        }
        try {
            c.startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return "Открываю настройки.";
        } catch (ActivityNotFoundException e) { return "Этот раздел настроек недоступен."; }
    }

    static String screenTime(Context c) {
        UsageStatsManager usm = c.getSystemService(UsageStatsManager.class);
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0);
        Map<String, UsageStats> stats = usm.queryAndAggregateUsageStats(cal.getTimeInMillis(), System.currentTimeMillis());
        List<UsageStats> list = new ArrayList<>();
        long total = 0;
        for (UsageStats s : stats.values()) {
            if (s.getTotalTimeInForeground() < 60000L || s.getPackageName().equals(c.getPackageName())) continue;
            list.add(s);
            total += s.getTotalTimeInForeground();
        }
        if (list.isEmpty()) return "Сегодня экранного времени почти нет.";
        Collections.sort(list, (x, y) -> Long.compare(y.getTotalTimeInForeground(), x.getTotalTimeInForeground()));
        StringBuilder b = new StringBuilder("Сегодня экран: ").append(minutes(total)).append(". Больше всего: ");
        PackageManager pm = c.getPackageManager();
        for (int k = 0; k < Math.min(3, list.size()); k++) {
            UsageStats s = list.get(k);
            String label;
            try { label = pm.getApplicationLabel(pm.getApplicationInfo(s.getPackageName(), 0)).toString(); }
            catch (PackageManager.NameNotFoundException e) { label = s.getPackageName(); }
            if (k > 0) b.append(", ");
            b.append(label).append(" — ").append(minutes(s.getTotalTimeInForeground()));
        }
        return b.append('.').toString();
    }

    static String minutes(long ms) {
        long m = ms / 60000L;
        return m >= 60 ? (m / 60) + " ч " + (m % 60) + " мин" : m + " мин";
    }

    static String deviceStatus(Context c) {
        BatteryManager bm = c.getSystemService(BatteryManager.class);
        int pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        AlarmManager am = c.getSystemService(AlarmManager.class);
        AlarmManager.AlarmClockInfo next = am.getNextAlarmClock();
        String alarm = next == null ? "будильников нет"
                : "ближайший будильник " + android.text.format.DateFormat.getTimeFormat(c).format(new java.util.Date(next.getTriggerTime()));
        return "Заряд " + pct + "%" + (bm.isCharging() ? ", заряжается" : "") + "; " + alarm + ".";
    }

    static boolean setPowerSave(Context c, PowerManager pm, boolean enable) {
        try {
            Object r = PowerManager.class.getMethod("setPowerSaveModeEnabled", boolean.class).invoke(pm, enable);
            if (r instanceof Boolean && (Boolean) r) return true;
        } catch (Exception ignored) { }
        try {
            return Settings.Global.putInt(c.getContentResolver(), "low_power", enable ? 1 : 0);
        } catch (SecurityException e) {
            return false;
        }
    }

    static final String DNS_ADGUARD = "dns.adguard-dns.com";
    static final String DNS_MULLVAD = "adblock.dns.mullvad.net";

    static String setAdblock(Context c, boolean enable, String provider) {
        if ((provider == null || provider.isEmpty()) && HostsBlocker.cacheFile(c).isFile()) {
            boolean prev = HostsBlocker.isEnabled(c);
            boolean ok = HostsBlocker.setEnabled(c, enable);
            if (ok) {
                ActionJournal.add(c, enable ? "Hosts-блокировка рекламы включена" : "Hosts-блокировка рекламы выключена",
                        "hosts", String.valueOf(prev));
                return enable ? "Системная hosts-блокировка рекламы включена (" + HostsBlocker.domainCount(c) + " доменов)."
                        : "Системная hosts-блокировка рекламы выключена.";
            }
        }
        String prevMode = Settings.Global.getString(c.getContentResolver(), "private_dns_mode");
        String prevHost = Settings.Global.getString(c.getContentResolver(), "private_dns_specifier");
        String prev = (prevMode == null ? "" : prevMode) + "|" + (prevHost == null ? "" : prevHost);
        if (enable) {
            String host = "mullvad".equalsIgnoreCase(provider) ? DNS_MULLVAD : DNS_ADGUARD;
            Settings.Global.putString(c.getContentResolver(), "private_dns_specifier", host);
            Settings.Global.putString(c.getContentResolver(), "private_dns_mode", "hostname");
            String label = host.equals(DNS_MULLVAD) ? "Mullvad AdBlock" : "AdGuard DNS";
            ActionJournal.add(c, "Блокировка рекламы (DNS): " + label, "adblock", prev);
            return "Системная блокировка рекламы включена (" + label + "). Свой Energized-список hosts можно загрузить в Настройках.";
        }
        Settings.Global.putString(c.getContentResolver(), "private_dns_mode", "opportunistic");
        ActionJournal.add(c, "Блокировка рекламы (DNS) выключена", "adblock", prev);
        return "Системная блокировка рекламы выключена.";
    }

    static String currentAdblock(Context c) {
        String mode = Settings.Global.getString(c.getContentResolver(), "private_dns_mode");
        String host = Settings.Global.getString(c.getContentResolver(), "private_dns_specifier");
        if (!"hostname".equals(mode) || host == null) return "off";
        if (DNS_MULLVAD.equalsIgnoreCase(host)) return "mullvad";
        if (DNS_ADGUARD.equalsIgnoreCase(host)) return "adguard";
        return host;
    }

    static String setVpnTethering(Context c, boolean enable) {
        int prev = Settings.Secure.getInt(c.getContentResolver(), "tethering_allow_vpn_upstreams", 0);
        Settings.Secure.putInt(c.getContentResolver(), "tethering_allow_vpn_upstreams", enable ? 1 : 0);
        ActionJournal.add(c, enable ? "Раздача VPN включена" : "Раздача VPN выключена", "vpn_tether", String.valueOf(prev));
        return enable ? "Раздача VPN через точку доступа включена." : "Раздача VPN через точку доступа выключена.";
    }

    static boolean isVpnTetheringEnabled(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), "tethering_allow_vpn_upstreams", 0) == 1;
    }

    /** Reverts a journal entry. Returns user-facing text. */
    static String undo(Context c, String kind, String prev) {
        try {
            switch (kind) {
                case "dnd": c.getSystemService(NotificationManager.class).setInterruptionFilter(Integer.parseInt(prev)); break;
                case "wifi": c.getSystemService(WifiManager.class).setWifiEnabled(Boolean.parseBoolean(prev)); break;
                case "bt": {
                    BluetoothAdapter bt = c.getSystemService(BluetoothManager.class).getAdapter();
                    if (bt != null) { if (Boolean.parseBoolean(prev)) bt.enable(); else bt.disable(); }
                    break;
                }
                case "brightness": {
                    String[] p = prev.split(":");
                    Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Integer.parseInt(p[0]));
                    Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, Integer.parseInt(p[1]));
                    break;
                }
                case "ringer": c.getSystemService(AudioManager.class).setRingerMode(Integer.parseInt(prev)); break;
                case "saver": setPowerSave(c, c.getSystemService(PowerManager.class), Boolean.parseBoolean(prev)); break;
                case "hosts":
                    HostsBlocker.setEnabled(c, Boolean.parseBoolean(prev));
                    break;
                case "adblock": {
                    String[] p = prev.split("\\|", -1);
                    Settings.Global.putString(c.getContentResolver(), "private_dns_mode", p[0].isEmpty() ? "opportunistic" : p[0]);
                    if (p.length > 1) Settings.Global.putString(c.getContentResolver(), "private_dns_specifier", p[1]);
                    break;
                }
                case "vpn_tether":
                    Settings.Secure.putInt(c.getContentResolver(), "tethering_allow_vpn_upstreams", Integer.parseInt(prev));
                    break;
                case "torch": {
                    ToolCatalog.Call call = new ToolCatalog.Call("flashlight", new java.util.LinkedHashMap<>(), "undo");
                    call.args.put("state", Boolean.parseBoolean(prev) ? "on" : "off");
                    exec(c, "flashlight", call.args);
                    break;
                }
                default: return "Это действие не отменяется.";
            }
            return "Отменено.";
        } catch (RuntimeException e) { return "Не получилось отменить."; }
    }
}
