package app.contouros.home;

import android.app.AlarmManager;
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
import android.view.KeyEvent;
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
        return run(c, call, null);
    }

    static Result run(Context c, ToolCatalog.Call call, String userText) {
        if (userText != null && ("set_alarm".equals(call.name) || "set_timer".equals(call.name) || "set_reminder".equals(call.name))) {
            String block = ActionQuoteGuard.checkToolProposal(call.name, userText, null);
            if (block != null) return new Result(block, false);
        }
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
                        .putExtra(AlarmClock.EXTRA_MESSAGE, "Мята · MintGlitchØS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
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
            case "do_not_disturb":
                // Model calls (including legacy LAN clients) have no authority to switch DND.
                return DndControl.status(c);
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
            case "ringer":
                // Ringer transitions can also clear Android DND and snooze scheduled rules.
                return "Измени режим звонка в разделе «Звук и вибрация» в настройках Android.";
            case "volume": return setMediaVolume(c, a);
            case "media": return controlMedia(c, ToolCatalog.strArg(a, "action"));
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
            case "open_setup_wizard": return openSetupWizard(c, ToolCatalog.strArg(a, "category"));
            case "configure_system": return configureSystem(c, ToolCatalog.strArg(a, "category"), ToolCatalog.strArg(a, "option"));
            case "widget_manage": return manageWidget(c, ToolCatalog.strArg(a, "action"), ToolCatalog.strArg(a, "widget"), ToolCatalog.strArg(a, "text"));
            case "power_mode": return setPowerMode(c, ToolCatalog.strArg(a, "mode"), ToolCatalog.strArg(a, "app"));
            case "vpn_route": return controlVpn(c, ToolCatalog.strArg(a, "action"), ToolCatalog.strArg(a, "app"));
            case "open_console": {
                c.startActivity(new Intent(c, ConsoleActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Открываю консоль.";
            }
            case "open_games": {
                c.startActivity(new Intent(c, MyataGamesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Давай сыграем.";
            }
            default: return "Неизвестное действие.";
        }
    }

    private static String openApp(Context c, String name) {
        if (name == null || name.isEmpty()) return "Какое приложение открыть?";
        String needle = name.toLowerCase(Locale.getDefault()).replace('ё', 'е').trim();
        if ("мята".equals(needle) || "myata".equals(needle)) {
            c.startActivity(new Intent(c, AssistantActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return "Я уже здесь.";
        }
        ResolveInfo best = resolveAppByName(c, needle);
        if (best == null) return "Не нашла приложение «" + name + "».";
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(best.activityInfo.packageName, best.activityInfo.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        c.startActivity(i);
        String label = best.loadLabel(c.getPackageManager()).toString();
        ActionJournal.add(c, "Открыто: " + label, null, null);
        return "Открываю «" + label + "».";
    }

    static ResolveInfo resolveAppByName(Context c, String rawName) {
        if (rawName == null || rawName.trim().isEmpty()) return null;
        PackageManager pm = c.getPackageManager();
        List<ResolveInfo> list = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        String needle = rawName.toLowerCase(Locale.getDefault()).replace('ё', 'е').trim();
        String ownPkg = c.getPackageName();
        ResolveInfo best = null;
        int bestScore = 0;
        for (ResolveInfo r : list) {
            if (r.activityInfo == null) continue;
            String rawLabel = r.loadLabel(pm).toString();
            if (AppListFilter.shouldHideFromLauncher(ownPkg, r.activityInfo.packageName, r.activityInfo.name, rawLabel)) continue;
            String label = rawLabel.toLowerCase(Locale.getDefault()).replace('ё', 'е');
            String pkg = r.activityInfo.packageName.toLowerCase(Locale.ROOT);
            int score = label.equals(needle) ? 4
                    : label.startsWith(needle) ? 3
                    : (label.contains(needle) || needle.contains(label)) ? 2
                    : pkg.contains(needle) ? 1 : 0;
            if (score > bestScore) { bestScore = score; best = r; }
        }
        return best;
    }

    private static String openSetupWizard(Context c, String category) {
        Intent i = new Intent(c, ChoiceWizardActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int cat = parseCategoryId(category);
        if (cat >= 0) i.putExtra(ChoiceWizardActivity.EXTRA_FOCUS_CATEGORY, cat);
        c.startActivity(i);
        return "Открываю экран первичной настройки MintGlitchØS.";
    }

    static int parseCategoryId(String raw) {
        if (raw == null || raw.trim().isEmpty()) return -1;
        String s = raw.trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (s.contains("desktop") || s.contains("стол") || s.contains("плитк") || s.contains("сетк")) return ChoiceProfile.CAT_DESKTOP;
        if (s.equals("ai") || s.contains("мят") || s.contains("ии")) return ChoiceProfile.CAT_AI;
        if (s.contains("glitch") || s.contains("глюк") || s.contains("глич")) return ChoiceProfile.CAT_GLITCH;
        if (s.contains("shade") || s.contains("шторк") || s.contains("панел")) return ChoiceProfile.CAT_SHADE;
        if (s.contains("privacy") || s.contains("слежк") || s.contains("приват")) return ChoiceProfile.CAT_SYS_PRIVACY;
        if (s.contains("care") || s.contains("забот") || s.contains("наблюд")) return ChoiceProfile.CAT_MYATA_CARE;
        if (s.contains("root") || s.contains("рут") || s.contains("magisk") || s.contains("kernelsu")) return ChoiceProfile.CAT_ROOT;
        if (s.contains("adblock") || s.contains("реклам") || s.contains("hosts")) return ChoiceProfile.CAT_ADBLOCK;
        if (s.contains("browser") || s.contains("браузер")) return ChoiceProfile.CAT_BROWSER;
        if (s.contains("youtube") || s.contains("ютуб")) return ChoiceProfile.CAT_YOUTUBE;
        if (s.contains("telegram") || s.contains("телеграм") || s.contains("ayugram")) return ChoiceProfile.CAT_TELEGRAM;
        if (s.contains("gapps") || s.contains("google") || s.contains("гугл")) return ChoiceProfile.CAT_GAPPS;
        return -1;
    }

    private static String configureSystem(Context c, String category, String option) {
        if (category != null && (category.contains("control_center") || category.contains("панел"))) {
            if (option != null && (option.contains("paged") || option.contains("страниц"))) {
                ChoiceProfile.setControlCenterVertical(c, false);
                return "Переключила панель управления в режим страниц влево-вправо.";
            }
            ChoiceProfile.setControlCenterVertical(c, true);
            return "Включила бесконечную прокрутку панели управления вниз.";
        }
        int cat = parseCategoryId(category);
        if (cat < 0) return openSetupWizard(c, null);
        int opt = -1;
        if (option != null) {
            String o = option.toLowerCase(Locale.ROOT).replace('ё', 'е');
            if (o.trim().equals("рекомендуемое") || o.contains("quality") || o.contains("качеств") || o.contains("плитк")) opt = ChoiceProfile.QUALITY;
            else if (o.contains("familiar") || o.contains("привыч") || o.contains("сетк") || o.contains("классик")) opt = ChoiceProfile.FAMILIAR;
            else if (o.contains("custom") || o.contains("настра") || o.contains("сво")) opt = ChoiceProfile.CUSTOM;
        }
        if (opt < 0) {
            String[] labels = ChoiceProfile.displayLabels(cat);
            return "Для «" + ChoiceProfile.categoryTitle(cat) + "» есть 3 варианта:\n1) " + labels[0] + "\n2) " + labels[1] + "\n3) " + labels[2];
        }
        ChoiceProfile.set(c, cat, opt);
        String chosen = ChoiceProfile.optionLabels(cat)[opt];
        ActionJournal.add(c, ChoiceProfile.categoryTitle(cat) + " → " + chosen, null, null);
        return "Готово! Для «" + ChoiceProfile.categoryTitle(cat) + "» выбрано: " + chosen + ".";
    }

    private static String manageWidget(Context c, String action, String widgetQuery, String noteText) {
        HomeStore store = new HomeStore(c.getSharedPreferences(QuietTile.PREFERENCES, Context.MODE_PRIVATE));
        String act = action == null ? "list" : action.trim().toLowerCase(Locale.ROOT);
        if ("list".equals(act)) {
            StringBuilder sb = new StringBuilder("Доступные специфичные виджеты MintGlitchØS:\n");
            for (WidgetCatalog.Entry e : WidgetCatalog.all()) {
                sb.append("• ").append(e.title).append(" — ").append(e.subtitle).append('\n');
            }
            return sb.append("Напиши, какой добавить на рабочий стол.").toString().trim();
        }
        if ("note".equals(act)) {
            if (noteText == null || noteText.trim().isEmpty()) return "Что записать в виджет заметки?";
            store.setFocusNote(noteText);
            store.addWidget(WidgetCatalog.FOCUS_NOTES);
            ActionJournal.add(c, "Заметка на виджет: " + noteText, null, null);
            return "Записала заметку на виджет рабочего стола: «" + noteText.trim() + "».";
        }
        String slug = WidgetCatalog.resolveSlug(widgetQuery);
        if (slug == null) {
            return "Не узнала виджет «" + widgetQuery + "». Доступны: Мята, Мощность, Умный VPN, Плеер, Монитор системы, Заметка.";
        }
        WidgetCatalog.Entry entry = WidgetCatalog.find(slug);
        if ("remove".equals(act)) {
            boolean ok = store.removeWidget(slug);
            return ok ? "Убрала виджет «" + entry.title + "» с рабочего стола."
                    : "Виджета «" + entry.title + "» сейчас нет на рабочем столе.";
        }
        boolean added = store.addWidget(slug);
        if (added) ActionJournal.add(c, "Добавлен виджет: " + entry.title, "widget_add", slug);
        return added ? "Добавила виджет «" + entry.title + "» на рабочий стол."
                : "Виджет «" + entry.title + "» уже есть на рабочем столе.";
    }

    private static String setPowerMode(Context c, String mode, String appName) {
        String norm = PerformancePolicy.normalizeMode(mode);
        if (appName != null && !appName.trim().isEmpty()) {
            ResolveInfo app = resolveAppByName(c, appName);
            if (app == null) return "Не нашла приложение «" + appName + "» для настройки мощности.";
            String pkg = app.activityInfo.packageName;
            String label = app.loadLabel(c.getPackageManager()).toString();
            String ov = PerformancePolicy.MODE_AUTO.equals(norm) ? "" : norm;
            PerformanceGovernor.setAppOverride(c, pkg, ov);
            ActionJournal.add(c, "Мощность для «" + label + "»: " + PerformancePolicy.modeLabelRu(norm), null, null);
            return "Для «" + label + "» задала мощность: " + PerformancePolicy.modeLabelRu(norm)
                    + " (системные функции и уведомления не затрагиваются).";
        }
        String prev = PerformanceGovernor.globalMode(c);
        PerformanceGovernor.setGlobalMode(c, norm);
        ActionJournal.add(c, "Мощность: " + PerformancePolicy.modeLabelRu(norm), "perf_mode", prev);
        return "Мощность устройства: " + PerformancePolicy.modeLabelRu(norm)
                + ". Аппаратное масштабирование CPU без влияния на системные функции.";
    }

    private static String controlVpn(Context c, String action, String appName) {
        String act = action == null ? "status" : action.trim().toLowerCase(Locale.ROOT);
        if ("status".equals(act)) {
            return "Умный VPN: " + SmartVpnManager.statusSummary(c) + ".";
        }
        if ("add_app".equals(act) || "remove_app".equals(act)) {
            boolean add = "add_app".equals(act);
            String pkg;
            String label;
            if (appName == null || appName.trim().isEmpty() || appName.contains("последн") || appName.contains("текущ")) {
                pkg = SmartVpnManager.lastNonHomePackage(c);
                if (pkg.isEmpty()) return "Уточни название приложения, которое нужно пустить через VPN.";
                label = SmartVpnManager.appLabel(c, pkg);
            } else {
                ResolveInfo app = resolveAppByName(c, appName);
                if (app == null) return "Не нашла приложение «" + appName + "».";
                pkg = app.activityInfo.packageName;
                label = app.loadLabel(c.getPackageManager()).toString();
            }
            SmartVpnManager.setAppRouted(c, pkg, add);
            ActionJournal.add(c, (add ? "В VPN добавлено: " : "Из VPN убрано: ") + label,
                    "vpn_app", (add ? "remove:" : "add:") + pkg);
            if (add && SmartVpnManager.activeProfile(c) != null && !SmartVpnManager.isEnabled(c)
                    && android.net.VpnService.prepare(c) == null) {
                SmartVpnManager.setEnabled(c, true);
            }
            return add ? "Добавила «" + label + "» в список приложений через VPN."
                    + (SmartVpnManager.activeProfile(c) == null ? " Добавь сервер VPN в Настройках → Сеть и интернет → Умный VPN." : "")
                    : "Убрала «" + label + "» из списка VPN.";
        }
        if ("off".equals(act)) {
            SmartVpnManager.setEnabled(c, false);
            return "Умный VPN выключен.";
        }
        if (SmartVpnManager.activeProfile(c) == null) {
            c.startActivity(HomeSettingsActivity.page(c, "network").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return "VPN-сервер ещё не добавлен — открыла раздел «Умный VPN», чтобы указать профиль.";
        }
        if (android.net.VpnService.prepare(c) != null) {
            c.startActivity(HomeSettingsActivity.page(c, "network").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return "Нужно одноразовое системное разрешение Android на VPN — открыла раздел «Умный VPN».";
        }
        SmartVpnManager.setEnabled(c, true);
        return "Включила Умный VPN (" + SmartVpnManager.statusSummary(c) + ").";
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

    private static String setMediaVolume(Context c, Map<String, Object> a) {
        AudioManager am = c.getSystemService(AudioManager.class);
        if (am == null) return "Аудиослужба недоступна.";
        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        int prev = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        String step = ToolCatalog.strArg(a, "step");
        int target;
        if ("mute".equalsIgnoreCase(step)) {
            target = 0;
        } else if ("up".equalsIgnoreCase(step)) {
            target = Math.min(max, prev + Math.max(1, max / 5));
        } else if ("down".equalsIgnoreCase(step)) {
            target = Math.max(0, prev - Math.max(1, max / 5));
        } else {
            int pct = Math.max(0, Math.min(100, ToolCatalog.intArg(a, "level", 50)));
            target = Math.round(max * (pct / 100f));
        }
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
        int actual = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        int actualPct = Math.round(actual * 100f / max);
        ActionJournal.add(c, "Громкость медиа: " + actualPct + "%", "volume", String.valueOf(prev));
        return actual == 0 ? "Выключила громкость медиа (0%)." : "Громкость медиа: " + actualPct + "%.";
    }

    private static String controlMedia(Context c, String action) {
        AudioManager am = c.getSystemService(AudioManager.class);
        if (am == null) return "Аудиослужба недоступна.";
        int code;
        String desc;
        if ("next".equalsIgnoreCase(action)) {
            code = KeyEvent.KEYCODE_MEDIA_NEXT; desc = "Переключила на следующий трек.";
        } else if ("prev".equalsIgnoreCase(action)) {
            code = KeyEvent.KEYCODE_MEDIA_PREVIOUS; desc = "Вернула предыдущий трек.";
        } else if ("pause".equalsIgnoreCase(action)) {
            if (!am.isMusicActive()) return "Сейчас музыка не воспроизводится.";
            code = KeyEvent.KEYCODE_MEDIA_PAUSE; desc = "Поставила музыку на паузу.";
        } else {
            code = KeyEvent.KEYCODE_MEDIA_PLAY; desc = "Возобновила воспроизведение.";
        }
        long now = android.os.SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0));
        ActionJournal.add(c, desc, null, null);
        return desc;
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
                case "dnd": return "Для этого старого действия доступна только проверка. " + DndControl.status(c);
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
                case "ringer": return "Проверь режим звонка в настройках звука Android.";
                case "volume": {
                    AudioManager am = c.getSystemService(AudioManager.class);
                    if (am != null) am.setStreamVolume(AudioManager.STREAM_MUSIC, Integer.parseInt(prev), 0);
                    break;
                }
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
                case "perf_mode":
                    PerformanceGovernor.setGlobalMode(c, prev);
                    break;
                case "widget_add":
                    new HomeStore(c.getSharedPreferences(QuietTile.PREFERENCES, Context.MODE_PRIVATE)).removeWidget(prev);
                    break;
                case "vpn_app": {
                    if (prev.startsWith("remove:")) SmartVpnManager.setAppRouted(c, prev.substring(7), false);
                    else if (prev.startsWith("add:")) SmartVpnManager.setAppRouted(c, prev.substring(4), true);
                    break;
                }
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
