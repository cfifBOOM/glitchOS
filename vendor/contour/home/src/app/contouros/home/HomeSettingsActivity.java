package app.contouros.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.VpnService;
import android.os.Bundle;
import android.service.quicksettings.TileService;
import android.text.InputType;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;

/** Direct settings pages hosted by ContourHome. Opening a page never applies a profile. */
public final class HomeSettingsActivity extends Activity {
    private static final int BG = 0xff0d1119;
    private static final int SURFACE = 0xff1a222d;
    private static final int TEXT = 0xfff1f6f5;
    private static final int MUTED = 0xffb9c9c8;
    private static final int MINT = 0xff89f4ce;
    private static final int REQ_PREPARE_VPN = 5201;

    private SharedPreferences prefs;
    private HomeStore store;
    private ScrollView scroll;
    private LinearLayout list;
    private String activeFilter;
    private final FinderToneGenerator previewTone = new FinderToneGenerator();
    private final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarContrastEnforced(false);
        prefs = getSharedPreferences(QuietTile.PREFERENCES, MODE_PRIVATE);
        store = new HomeStore(prefs);
        activeFilter = resolveFilter(getIntent());
        render();
        WindowInsetsController ctrl = getWindow().getInsetsController();
        if (ctrl != null) ctrl.setSystemBarsAppearance(0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
    }

    @Override protected void onResume() { super.onResume(); render(); }
    @Override protected void onPause() { previewTone.stop(this); super.onPause(); }

    static Intent page(android.content.Context context, String section) {
        return new Intent(context, HomeSettingsActivity.class).putExtra("section", section);
    }

    private static String resolveFilter(Intent intent) {
        if (intent == null) return "desktop";
        ComponentName component = intent.getComponent();
        String cls = component == null ? "" : component.getClassName();
        switch (cls.substring(cls.lastIndexOf('.') + 1)) {
            case "SettingsDisplayAlias": return "display";
            case "SettingsDesktopAlias": return "desktop";
            case "SettingsNotificationsAlias": return "notifications";
            case "SettingsNetworkAlias": return "network";
            case "SettingsHostsAlias": return "hosts";
            case "SettingsBatteryAlias": return "battery";
            case "SettingsAiAlias": return "ai";
            case "SettingsAppsAlias": return "apps";
            case "SettingsPrivacyAlias": return "privacy";
            case "SettingsSecurityAlias": return "security";
            case "SettingsMorePrivacyAlias": return "privacy";
            case "SettingsMoreSecurityAlias": return "security";
            default:
                String key = intent.getStringExtra("section");
                return key != null && pageTitle(key) != 0 ? key : "desktop";
        }
    }

    private static int pageTitle(String key) {
        switch (key) {
            case "display": return R.string.section_display;
            case "desktop": return R.string.section_desktop;
            case "notifications": return R.string.section_notifications;
            case "network": return R.string.section_network;
            case "hosts": return R.string.section_hosts;
            case "battery": return R.string.section_battery;
            case "ai": return R.string.section_ai;
            case "apps": return R.string.section_apps;
            case "privacy": return R.string.section_privacy;
            case "security": return R.string.section_security;
            default: return 0;
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PREPARE_VPN && resultCode == RESULT_OK) {
            SmartVpnManager.setEnabled(this, true);
            toast("Умный VPN включён");
            render();
        }
    }

    private void render() {
        final int oldScroll = scroll == null ? 0 : scroll.getScrollY();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(10), dp(16), dp(10));
        TextView back = label("←", 22, MINT);
        back.setContentDescription("Назад");
        back.setGravity(Gravity.CENTER);
        back.setMinWidth(dp(48));
        back.setMinHeight(dp(48));
        back.setFocusable(true);
        back.setPadding(dp(10), dp(6), dp(14), dp(6));
        back.setOnClickListener(v -> finish());
        header.addView(back);
        setTitle(pageTitle(activeFilter));
        TextView hdrTitle = label(getTitle().toString(), 20, TEXT);
        hdrTitle.setAccessibilityHeading(true);
        MintTypography.applyDotHeader(this, hdrTitle);
        header.addView(hdrTitle, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header);

        scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(12), dp(6), dp(12), dp(28));
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        switch (activeFilter) {
            case "display": renderDisplay(); break;
            case "desktop": renderDesktop(); break;
            case "notifications": renderNotifications(); break;
            case "network": renderNetwork(); break;
            case "hosts": renderHosts(); break;
            case "battery": renderBattery(); break;
            case "ai": renderAi(); break;
            case "apps": renderApps(); break;
            case "privacy": renderPrivacy(); break;
            case "security": renderSecurity(); break;
        }
        setContentView(root);
        root.requestApplyInsets();
        scroll.post(() -> { if (!isDestroyed()) scroll.scrollTo(0, oldScroll); });
    }

    private void renderDesktop() {
        addSection("Расположение и жесты");
        addRow("Режим рабочего стола и жестов",
                ChoiceProfile.optionDetails(ChoiceProfile.CAT_DESKTOP)[ChoiceProfile.get(this, ChoiceProfile.CAT_DESKTOP)],
                () -> showChoicePicker(ChoiceProfile.CAT_DESKTOP));

        addRow("Виджеты рабочего стола",
                "Мята, Мощность CPU, Умный VPN, Плеер, Монитор системы, Заметка",
                this::showSpecificWidgetsDialog);

        addRow("Плотность сетки плиток",
                store.columns() == 6 ? "6 клеток в ряд · компактнее" : "4 клетки в ряд · крупнее",
                () -> new AlertDialog.Builder(this).setTitle("Плотность плиток")
                        .setSingleChoiceItems(new String[]{"4 клетки · крупнее", "6 клеток · компактнее"},
                                store.columns() == 6 ? 1 : 0, (d, which) -> {
                                    store.setColumns(which == 0 ? 4 : 6);
                                    d.dismiss();
                                    render();
                                }).setNegativeButton("Закрыть", null).show());

        List<TileSpec> currentTiles = store.read();
        Set<String> presentKeys = new HashSet<>();
        for (TileSpec t : currentTiles) presentKeys.add(t.key());
        List<TileSpec> missingSys = new ArrayList<>();
        for (TileSpec t : HomeStore.defaults()) if (!presentKeys.contains(t.key())) missingSys.add(t);
        if (!missingSys.isEmpty()) {
            addRow("Добавить системную плитку", "Вернуть скрытую системную плитку на главный экран", () -> {
                String[] labels = new String[missingSys.size()];
                for (int i = 0; i < missingSys.size(); i++) labels[i] = missingSys.get(i).label;
                new AlertDialog.Builder(this).setTitle("Добавить системную плитку")
                        .setItems(labels, (d, which) -> {
                            List<TileSpec> updated = new ArrayList<>(store.read());
                            updated.add(missingSys.get(which));
                            store.write(updated);
                            toast("Плитка добавлена на рабочий стол");
                            render();
                        }).setNegativeButton("Отмена", null).show();
            });
        }
        if (store.canUndo()) {
            addRow("Отменить последнюю правку плиток", "Вернуть предыдущее расположение", () -> {
                store.undo();
                toast("Предыдущая раскладка возвращена");
                render();
            });
        }
        addRow("Вернуть начальные плитки", "Сбросит только сетку, данные сохранятся", () ->
                new AlertDialog.Builder(this).setTitle("Вернуть начальные плитки?")
                        .setMessage("Приложения, переписка с Мятой, настройки мозга и журнал сохранятся.")
                        .setNegativeButton("Отмена", null)
                        .setPositiveButton("Вернуть", (d, w) -> { store.write(HomeStore.defaults()); toast("Сетка восстановлена"); render(); }).show());
    }

    private void chooseHeadingFont() {
        CharSequence[] examples = new CharSequence[3];
        for (int i = 0; i < examples.length; i++) {
            String title = MintTypography.headingName(i);
            android.text.SpannableString line = new android.text.SpannableString(
                    title + "\nMintGlitchØS · Мята · 08:15");
            line.setSpan(new android.text.style.TypefaceSpan(MintTypography.face(this, i)),
                    title.length() + 1, line.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            examples[i] = line;
        }
        int[] pending = {MintTypography.heading(this)};
        android.widget.ArrayAdapter<CharSequence> choices =
                new android.widget.ArrayAdapter<CharSequence>(this,
                        android.R.layout.select_dialog_singlechoice, examples) {
            @Override public android.view.View getView(int i, android.view.View recycled,
                    android.view.ViewGroup parent) {
                TextView view = (TextView) super.getView(i, recycled, parent);
                view.setSingleLine(false);
                view.setMaxLines(5);
                view.setMinHeight(dp(80));
                view.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, -2));
                return view;
            }
        };
        new AlertDialog.Builder(this)
                .setTitle("Шрифт системы")
                .setSingleChoiceItems(choices, pending[0], (d, i) -> pending[0] = i)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Применить", (d, which) -> {
                    MintTypography.setHeading(this, pending[0]);
                    render();
                }).show();
    }

    private void renderDisplay() {
        addSection("Внешний вид");
        addRow("Обои",
                WallpaperManagerHelper.currentName(this),
                this::showWallpaperDialog);
        addRow("Стиль иконок приложений",
                IconStylizer.styleLabel(IconStylizer.style(this)),
                this::showIconStyleDialog);
        addRow("Шрифт системы",
                MintTypography.headingName(MintTypography.heading(this)), this::chooseHeadingFont);
        boolean quietNow = prefs.getBoolean(QuietTile.QUIET, false);
        addRow("Визуальные гличи и анимация",
                quietNow ? "На паузе · нажми, чтобы включить"
                        : ChoiceProfile.optionDetails(ChoiceProfile.CAT_GLITCH)[ChoiceProfile.get(this, ChoiceProfile.CAT_GLITCH)],
                () -> {
                    if (quietNow) {
                        prefs.edit().putBoolean(QuietTile.QUIET, false).apply();
                        AssistantPresence.setGlitchesEnabled(this, true);
                        SystemGlitchService.sync(this);
                        TileService.requestListeningState(this, new ComponentName(this, QuietTile.class));
                        toast("Анимация и гличи включены");
                        render();
                    } else {
                        showChoicePicker(ChoiceProfile.CAT_GLITCH);
                    }
                });
    }

    private void renderNotifications() {
        addSection("Панель управления");
        addRow("Шторка уведомлений и свайпы",
                ChoiceProfile.optionDetails(ChoiceProfile.CAT_SHADE)[ChoiceProfile.get(this, ChoiceProfile.CAT_SHADE)]
                        + " · свайп слева направо на уведомлениях → Центр управления",
                () -> showChoicePicker(ChoiceProfile.CAT_SHADE));

        addRow("Вид Центра управления",
                (ChoiceProfile.isControlCenterVertical(this) ? "Бесконечная прокрутка вниз" : "Страницы влево-вправо")
                        + " · " + ChoiceProfile.controlCenterColumns(this) + " колонки"
                        + (ChoiceProfile.isControlCenterFeatured(this) ? " · крупные верхние" : " · ровная сетка")
                        + (ChoiceProfile.isControlCenterBrightnessPct(this) ? " · % яркости" : ""),
                this::showControlCenterDialog);

        addRow("Плитка «Показать экран Мяте»",
                "Добавить в панель управления · разовый показ текста на телефоне",
                () -> ShowScreenTile.requestPlacement(this));
    }

    private void renderNetwork() {
        addSection("Подключение");
        addRow("Умный VPN и обход по приложениям",
                SmartVpnManager.statusSummary(this),
                this::showSmartVpnDialog);

        boolean vpnTether = AgentTools.isVpnTetheringEnabled(this);
        addRow("Раздача VPN через точку доступа",
                vpnTether ? "Включена · клиенты точки доступа идут через VPN"
                        : "Выключена · клиенты идут напрямую",
                () -> {
                    toast(AgentTools.setVpnTethering(this, !vpnTether));
                    render();
                });
    }

    private void renderHosts() {
        addSection("Блокировка рекламы");
        boolean hostsOn = HostsBlocker.isEnabled(this);
        int doms = HostsBlocker.domainCount(this);
        addRow("Фильтр доменов",
                hostsOn ? "Включён · " + doms + " доменов (без VPN-слота)"
                        : doms > 0 ? "Выключен · в кэше " + doms + " доменов"
                        : "Не загружен · StevenBlack / OISD / AdAway / свой URL",
                this::showHostsDialog);
    }

    private void renderBattery() {
        addSection("Процессор");
        addRow("Режим производительности",
                PerformancePolicy.modeLabelRu(PerformanceGovernor.globalMode(this))
                        + " · CPU: " + PerformanceGovernor.readHardwareClockSummary(),
                this::showPowerModeDialog);

        int ovCount = PerformanceGovernor.allAppOverrides(this).size();
        addRow("Мощность по приложениям",
                ovCount == 0 ? "Автоопределение игр и лёгких приложений · нажми для ручного списка"
                        : "Задано вручную для " + ovCount + " прил. · игры всегда на максимуме",
                this::showPerAppPowerDialog);
    }

    private void showCacheProtection() {
        List<AppItem> apps = loadInstalledApps();
        Set<String> saved = DialogModel.protectedPackages(this);
        Set<String> keep = saved == null ? new HashSet<>() : new HashSet<>(saved);
        String[] names = new String[apps.size()];
        boolean[] checked = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            AppItem app = apps.get(i);
            names[i] = app.label + " · " + app.pkg;
            checked[i] = keep.contains(app.pkg);
        }
        new AlertDialog.Builder(this).setTitle("Не выгружать")
                .setMultiChoiceItems(names, checked, (d, i, enabled) -> {
                    if (enabled) keep.add(apps.get(i).pkg);
                    else keep.remove(apps.get(i).pkg);
                })
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, w) -> {
                    DialogModel.setProtectedPackages(this, keep);
                    render();
                }).show();
    }

    private void renderAi() {
        addSection("Помощница");
        addRow("Открыть Мяту",
                "Чат и быстрые команды",
                () -> startActivity(new Intent(this, AssistantActivity.class).putExtra(AssistantActivity.SHOW_WELCOME, false)));

        addRow("Режим Мяты", ChoiceProfile.optionDetails(ChoiceProfile.CAT_AI)[ChoiceProfile.get(this, ChoiceProfile.CAT_AI)],
                () -> showChoicePicker(ChoiceProfile.CAT_AI));
        boolean cloudOn = CloudBrain.configured(this);
        boolean isLan = CloudBrain.isLocalEndpoint(CloudBrain.url(this));
        String scopeLabel = scopeName(CloudBrain.contextScope(this));
        addRow("Подключение к модели",
                !ChoiceProfile.isAiEnabled(this) ? "ИИ отключён в режиме Мяты"
                        : cloudOn
                                ? (isLan ? "ПК по LAN: " : "Облако (" + scopeLabel + "): ")
                                        + CloudBrain.model(this) + " · откат на локальную Qwen"
                                : "Локальная обработка на телефоне",
                this::showBrainDialog);

        Set<String> keep = DialogModel.protectedPackages(this);
        addRow("Не выгружать", keep == null
                ? "До первого сохранения Мята не запрашивает очистку кэша приложений"
                : "В списке " + keep.size() + " · Закреплённые приложения и Termux защищены всегда",
                this::showCacheProtection);

        addRow("Возраст владельца и защита контента ИИ",
                AgeProfile.summary(this) + " · " + AgeProfile.lastReason(this),
                this::showAgeDialog);

        addSection("Поиск телефона");
        boolean finderOn = PhoneFinderService.isEnabled(this);
        addRow("Голосовой поиск «Мята, ты где?» / «OnePlus, ты где?»",
                (finderOn ? "Включён · слушает, когда экран выключен и телефон не в кармане"
                        : "Выключен") + " · без пропущенного звонка · офлайн Vosk RU",
                this::showVoiceFinderDialog);
        addRow("Мелодия обнаружения телефона",
                FinderToneGenerator.PRESET_NAMES[FinderToneGenerator.selectedPreset(this)] + " · нажми для выбора и предпрослушивания",
                this::showFinderToneDialog);
        addSection("Инструменты");
        addRow("Консоль",
                "Локальная оболочка без Termux (поддержка su)",
                () -> startActivity(new Intent(this, ConsoleActivity.class)));
        addRow("Игры с Мятой",
                "Взлом шифра, Гомоку 9×9 и викторина",
                () -> startActivity(new Intent(this, MyataGamesActivity.class)));
    }

    private void renderPrivacy() {
        addSection("Доступ к данным");
        String[] sysPrivLabels = ChoiceProfile.optionDetails(ChoiceProfile.CAT_SYS_PRIVACY);
        addRow("Приватность системы",
                sysPrivLabels[ChoiceProfile.get(this, ChoiceProfile.CAT_SYS_PRIVACY)],
                () -> showChoicePicker(ChoiceProfile.CAT_SYS_PRIVACY));

        String[] myataCareLabels = ChoiceProfile.optionDetails(ChoiceProfile.CAT_MYATA_CARE);
        addRow("Наблюдение и забота Мяты",
                myataCareLabels[ChoiceProfile.get(this, ChoiceProfile.CAT_MYATA_CARE)]
                        + " · уведомления: " + (CareListener.isConnected() ? "доступ есть" : "ожидание"),
                () -> showChoicePicker(ChoiceProfile.CAT_MYATA_CARE));

        addRow("Личная память", "Что Мята помнит из чата, откуда узнала и что забыть",
                () -> new NoteSettings(this).show());

        addSection("Уведомления и расписание");
        addRow("Приложения", ChoiceProfile.allowsNotificationRead(this)
                        ? "Не читать, предлагать или ставить будильник автоматически"
                        : "Чтение выключено. Правила сами его не включат",
                () -> showSources(false));
        addRow("Чаты", "Активные разговоры и сохранённые исключения. Без метки чата действуют ограничения",
                () -> showSources(true));
        addRow("Расписание и подъём", "Встречи, дорога и время на сборы",
                () -> MeetingPlanner.show(this));

        addSection("Журналы");
        addRow("Действия Мяты", "Просмотр и отмена обратимых действий", this::showJournalDialog);
        addRow("Предложения Мяты", "История предложений в теневом режиме", this::showShadowLogDialog);
    }

    private static String sourceMode(int mode) {
        switch (mode) {
            case CareSources.BLOCK: return "Не читать";
            case CareSources.SUGGEST: return "Предлагать";
            case CareSources.AUTO: return "Авто";
            default: return "Как в приложении";
        }
    }

    private String sourceApp(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException missing) { return pkg; }
    }

    private void showSources(boolean chats) {
        Map<String, ?> rules = CareListener.sourceRules(this);
        Map<String, String> labels = new LinkedHashMap<>();
        if (!chats) {
            for (AppItem app : loadInstalledApps()) labels.put(app.pkg, app.label);
        }
        labels.putAll(CareListener.activeSources(this, chats));
        // A saved exception can still be removed without its notification or a connected listener.
        for (String key : rules.keySet()) {
            int slash = key.indexOf('/');
            if (key.startsWith("@") || (slash >= 0) != chats || labels.containsKey(key)) continue;
            labels.put(key, chats ? "Чат · " + key.substring(slash + 1, Math.min(slash + 9, key.length()))
                    : sourceApp(key));
        }
        if (labels.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(chats ? "Чаты" : "Приложения")
                    .setMessage(chats ? "Чатов с меткой Android пока нет. Нужны разрешённое чтение и активное уведомление. Если приложение не передаёт метку, выбери правило для всего приложения."
                            : "Доступных приложений пока нет.")
                    .setPositiveButton("Закрыть", null).show();
            return;
        }
        List<String> keys = new ArrayList<>(labels.keySet());
        Collator order = Collator.getInstance();
        Collections.sort(keys, (a, b) -> {
            int priority = Boolean.compare(rules.containsKey(b), rules.containsKey(a));
            return priority == 0 ? order.compare(labels.get(a), labels.get(b)) : priority;
        });
        String[] rows = new String[keys.size()];
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            String pkg = chats ? key.substring(0, key.indexOf('/')) : key;
            int mode = CareSources.mode(rules, key);
            String status = sourceMode(mode);
            if (chats) {
                int appMode = CareSources.mode(rules, pkg);
                if (appMode == CareSources.BLOCK) status = "Приложение исключено";
                else if (mode == CareSources.INHERIT) status = sourceMode(appMode) + " · общее правило";
            }
            rows[i] = labels.get(key) + "\n" + (chats ? sourceApp(pkg) : pkg) + "  ·  " + status;
        }
        new AlertDialog.Builder(this).setTitle(chats ? "Чаты" : "Приложения")
                .setItems(rows, (d, i) -> editSource(keys.get(i), labels.get(keys.get(i)), chats))
                .setNegativeButton("Закрыть", null)
                .setNeutralButton("Как это работает", (d, i) -> new AlertDialog.Builder(this)
                        .setTitle("Что видит Мята")
                        .setMessage("По умолчанию Мята только предлагает. Исключённое приложение закрывает все свои чаты. Если исключён отдельный чат, я пропускаю и сводки этого приложения, и уведомления без надёжной метки.\n\nВ списке есть активные чаты, которые Android различает, и сохранённые правила. Я храню метку правила без названия чата. При изменении правил очищается буфер уведомлений.")
                        .setPositiveButton("Назад", (a, b) -> showSources(chats)).show()).show();
    }

    private void editSource(String key, String name, boolean chat) {
        Map<String, ?> rules = CareListener.sourceRules(this);
        int mode = CareSources.mode(rules, key);
        int app = CareSources.mode(rules, chat ? key.substring(0, key.indexOf('/')) : key);
        String[] options = chat
                ? new String[]{"Не читать", "Предлагать", "Авто", "Как в приложении · " + sourceMode(app)}
                : new String[]{"Не читать", "Предлагать", "Авто"};
        new AlertDialog.Builder(this).setTitle(name)
                .setSingleChoiceItems(options, mode == CareSources.INHERIT ? 3 : mode, (d, i) -> {
                    d.dismiss();
                    int choice = i == 3 ? CareSources.INHERIT : i;
                    if (mode == choice) { showSources(chat); return; }
                    if (chat && app == CareSources.BLOCK && choice == CareSources.AUTO) {
                        toast("Сначала разреши чтение приложения");
                        showSources(true);
                        return;
                    }
                    Runnable save = () -> {
                        CareListener.setRule(this, key, choice);
                        showSources(chat);
                    };
                    if (choice == CareSources.AUTO || (choice == CareSources.INHERIT && app == CareSources.AUTO)) {
                        new AlertDialog.Builder(this).setTitle("Авто для «" + name + "»?")
                                .setMessage((chat ? "Только для выбранного чата." : "Для всего приложения, кроме чатов с отдельным правилом.")
                                        + " Только по новым уведомлениям. Мята сможет ставить будильник для однозначных встреч, если это разрешено в расписании. Выбирай только доверенные источники.")
                                .setPositiveButton("Разрешить", (a, b) -> save.run())
                                .setNegativeButton("Назад", (a, b) -> showSources(chat)).show();
                    } else { save.run(); }
                })
                .setNegativeButton("Назад", (d, i) -> showSources(chat)).show();
    }

    private void renderSecurity() {
        addSection("Доступ к системе");
        int rootMode = ChoiceProfile.get(this, ChoiceProfile.CAT_ROOT);
        addRow("Root и модули (KernelSU-Next / Без Root / Magisk 31.1)",
                ChoiceProfile.optionDetails(ChoiceProfile.CAT_ROOT)[rootMode]
                        + (RootManager.readRootStatus().isEmpty() ? "" : " · " + RootManager.readRootStatus()),
                this::showRootSwitchDialog);

        addSection("Восстановление");
        boolean secure = getSystemService(android.app.KeyguardManager.class).isDeviceSecure();
        addRow("Защита экрана и Recovery",
                secure ? "Recovery использует ключ, PIN или пароль основного профиля. После обновления введи его в Android."
                        : "Настрой блокировку экрана основного профиля, чтобы защитить Recovery.",
                () -> startActivity(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)));
    }

    private void renderApps() {
        addSection("Приложения и сервисы");
        for (int category : new int[]{ChoiceProfile.CAT_BROWSER, ChoiceProfile.CAT_YOUTUBE,
                ChoiceProfile.CAT_TELEGRAM, ChoiceProfile.CAT_GAPPS}) {
            addRow(ChoiceProfile.categoryTitle(category),
                    ChoiceProfile.optionDetails(category)[ChoiceProfile.get(this, category)],
                    () -> startActivity(ChoiceWizardActivity.categoryPage(this, category)));
        }
    }

    private void showChoicePicker(final int cat) {
        startActivity(ChoiceWizardActivity.categoryPage(this, cat));
    }

    private void showBrainDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(6));

        final String initialUrl = CloudBrain.url(this).trim();
        final String initialKey = CloudBrain.key(this);
        final EditText keyIn = field("API-ключ (только HTTPS)", initialKey);
        keyIn.setSaveEnabled(false);
        keyIn.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        keyIn.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        keyIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText urlIn = field("Base URL (OpenAI-совместимый)", CloudBrain.url(this));
        final EditText modelIn = field("Модель", CloudBrain.model(this));
        final int[] scope = { CloudBrain.contextScope(this) };
        final TextView scopeBtn = label("Контекст внешнего облака: " + scopeName(scope[0]), 13, MINT);
        scopeBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        scopeBtn.setBackground(cardBg());
        scopeBtn.setOnClickListener(v -> {
            scope[0] = (scope[0] + 1) % 3;
            scopeBtn.setText("Контекст внешнего облака: " + scopeName(scope[0]));
        });

        box.addView(label("API-ключ", 12, MUTED)); box.addView(keyIn);
        box.addView(label("Base URL", 12, MUTED)); box.addView(urlIn);
        box.addView(label("Модель", 12, MUTED)); box.addView(modelIn);
        box.addView(label("Приватность внешнего облака (уведомления и инструменты всегда закрыты)", 11, MUTED));
        box.addView(scopeBtn);

        new AlertDialog.Builder(this).setTitle("Мозг Мяты (ПК LAN / Облако)")
                .setView(box)
                .setNeutralButton("Пресеты", (d, w) -> {
                    String[] presets = {
                        "LM Studio на ПК (Qwen 4 · порт 1234)",
                        "Google Gemini (AI Studio)",
                        "DeepSeek API (deepseek-chat)",
                        "ChatGPT / OpenAI (gpt-4o-mini)",
                        "Ollama на ПК (порт 11434)",
                        "Отключить внешнее (только локальная Мята)"
                    };
                    new AlertDialog.Builder(this).setTitle("Выбери провайдера").setItems(presets, (d2, which) -> {
                        if (which == 5) {
                            CloudBrain.prefs(this).edit().putBoolean(CloudBrain.KEY_ENABLED, false).apply();
                            toast("Внешний мозг выключен (только локальная Мята)");
                            render();
                            return;
                        }
                        String[] bases = {"http://192.168.1.2:1234/v1/", CloudBrain.DEFAULT_URL,
                                "https://api.deepseek.com/v1/", "https://api.openai.com/v1/", "http://192.168.1.2:11434/v1/"};
                        String[] models = {"qwen4", CloudBrain.DEFAULT_MODEL, "deepseek-chat", "gpt-4o-mini", "qwen3:8b"};
                        int presetScope = CloudBrain.isLocalEndpoint(bases[which])
                                ? CloudBrain.SCOPE_FULL_CHAT : CloudBrain.SCOPE_QUERY_ONLY;
                        if (!CloudBrain.save(this, bases[which], models[which], presetScope, null)) {
                            toast("Не удалось безопасно сохранить настройки провайдера.");
                            return;
                        }
                        showBrainDialog();
                    }).show();
                })
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String k = keyIn.getText().toString().trim();
                    String u = urlIn.getText().toString().trim();
                    String m = modelIn.getText().toString().trim();
                    String finalUrl = u.isEmpty() ? CloudBrain.DEFAULT_URL : u;
                    boolean localLan = CloudBrain.isLocalEndpoint(finalUrl);
                    boolean enable = localLan || !k.isEmpty();
                    if (!CloudBrain.transportAllowed(finalUrl)) {
                        toast("Проверь адрес сервера. Для внешнего сервера нужен HTTPS.");
                        return;
                    }
                    if (!CloudBrain.permittedByAndroid(finalUrl)) {
                        toast("Для этого адреса нужен HTTPS. HTTP доступен на этом устройстве и для ПК 192.168.1.2.");
                        return;
                    }
                    if (!initialUrl.equals(finalUrl) && !initialKey.isEmpty() && initialKey.equals(k)) {
                        toast("Адрес изменился. Удали прежний ключ или введи ключ нового сервера.");
                        return;
                    }
                    int selectedScope = !localLan && !initialUrl.equals(finalUrl) ? CloudBrain.SCOPE_QUERY_ONLY : scope[0];
                    if (!CloudBrain.save(this, finalUrl, m.isEmpty() ? CloudBrain.DEFAULT_MODEL : m, selectedScope, k)) {
                        toast("Не удалось безопасно сохранить ключ. Для ключа нужен HTTPS.");
                        return;
                    }
                    toast(enable ? (localLan ? "Адрес локального сервера сохранён" : "Облачный мозг сохранён")
                            : "Облако отключено (нужен API-ключ)");
                    render();
                }).show();
    }

    private void showVoiceFinderDialog() {
        boolean enabled = PhoneFinderService.isEnabled(this);
        boolean standby = PhoneFinderService.isStandbyMutedEnabled(this);
        String[] items = {
            enabled ? "Выключить голосовой поиск" : "Включить голосовой поиск «Мята, ты где?»",
            "Режим: " + (standby ? "Пропущенный звонок + беззвучный покой (переключить)" : "Только после пропущенного звонка (переключить)"),
            "Настроить фразы отклика",
            "Проверить сигнал сейчас (звук + вибро + экран)"
        };
        new AlertDialog.Builder(this).setTitle("Поиск телефона голосом (Vosk RU)")
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        PhoneFinderService.setEnabled(this, !enabled);
                        toast(!enabled ? "Голосовой поиск включён" : "Голосовой поиск выключен");
                        render();
                    } else if (which == 1) {
                        PhoneFinderService.setStandbyMutedEnabled(this, !standby);
                        toast(!standby ? "Активен в беззвучном покое и после пропущенного" : "Активен только после пропущенного звонка");
                        render();
                    } else if (which == 2) {
                        EditText in = field("через запятую, напр.: мята ты где, oneplus ты где", PhoneFinderService.customPhrases(this));
                        LinearLayout pad = new LinearLayout(this);
                        pad.setPadding(dp(18), dp(8), dp(18), dp(4));
                        pad.addView(in, new LinearLayout.LayoutParams(-1, -2));
                        new AlertDialog.Builder(this).setTitle("Свои фразы отклика")
                                .setMessage("Встроенные («Мята, ты где?», «OnePlus, ты где?») работают всегда. Можно добавить свои через запятую.")
                                .setView(pad)
                                .setNegativeButton("Отмена", null)
                                .setPositiveButton("Сохранить", (d2, w2) -> {
                                    PhoneFinderService.setCustomPhrases(this, in.getText().toString());
                                    toast("Фразы сохранены");
                                }).show();
                    } else {
                        PhoneFinderService.triggerTestBeacon(this);
                    }
                }).setNegativeButton("Закрыть", null).show();
    }

    private void showShadowLogDialog() {
        String log = CareReceiver.readShadowLog(this);
        new AlertDialog.Builder(this).setTitle("Журнал теневой инициативы Мяты")
                .setMessage(log.isEmpty() ? "Записей пока нет.\nВ теневом режиме Мята фиксирует здесь, что она бы предложила сделать, но не вмешивается в настройки." : log)
                .setNeutralButton("Очистить", (d, w) -> { CareReceiver.clearShadowLog(this); toast("Журнал очищен"); render(); })
                .setPositiveButton("Закрыть", null).show();
    }

    private void showJournalDialog() {
        List<ActionJournal.Entry> entries = ActionJournal.read(this);
        if (entries.isEmpty()) { toast("Журнал действий пуст"); return; }
        String[] labels = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            ActionJournal.Entry e = entries.get(i);
            String t = DateFormat.getTimeFormat(this).format(new Date(e.time));
            String suffix = e.undone ? " · отменено" : e.canUndo() ? " · [отменить]" : "";
            labels[i] = t + " — " + e.text + suffix;
        }
        new AlertDialog.Builder(this).setTitle("Журнал действий Мяты (нажми для отмены)")
                .setItems(labels, (d, which) -> {
                    toast(ActionJournal.undo(this, which));
                    render();
                })
                .setNeutralButton("Очистить", (d, w) -> { ActionJournal.clear(this); toast("Журнал очищен"); render(); })
                .setNegativeButton("Закрыть", null).show();
    }

    private void showHostsDialog() {
        boolean enabled = HostsBlocker.isEnabled(this);
        List<String> items = new ArrayList<>();
        List<Runnable> runs = new ArrayList<>();
        if (HostsBlocker.cacheFile(this).isFile()) {
            items.add(enabled ? "Выключить hosts-блокировку" : "Включить hosts-блокировку (" + HostsBlocker.domainCount(this) + " доменов)");
            runs.add(() -> {
                boolean ok = HostsBlocker.setEnabled(this, !enabled);
                toast(ok ? (!enabled ? "Hosts-блокер включён" : "Hosts-блокер выключен") : "Не удалось применить hosts");
                render();
            });
        }
        items.add("Пресеты списков (StevenBlack / OISD / AdAway) и свой URL");
        runs.add(this::showHostsUrlDialog);
        items.add("Свой белый и чёрный списки доменов");
        runs.add(this::showCustomHostListsDialog);
        if (AppChoiceInstaller.isInstalled(this, "org.adaway")) {
            items.add("Открыть AdAway");
            runs.add(() -> {
                Intent i = getPackageManager().getLaunchIntentForPackage("org.adaway");
                if (i != null) startActivity(i);
            });
        }
        new AlertDialog.Builder(this).setTitle("Системный hosts-блокер")
                .setItems(items.toArray(new String[0]), (d, which) -> runs.get(which).run())
                .setNegativeButton("Закрыть", null).show();
    }

    private void showHostsUrlDialog() {
        final EditText in = field("https://raw.githubusercontent.com/...", HostsBlocker.url(this));
        LinearLayout pad = new LinearLayout(this);
        pad.setPadding(dp(18), dp(8), dp(18), dp(4));
        pad.addView(in, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle("URL hosts-листа")
                .setMessage("Поддерживаются Energized, StevenBlack, OISD, AdAway и списки доменов.")
                .setView(pad)
                .setNeutralButton("Пресеты", (d, w) -> {
                    String[] p = { "StevenBlack Unified", "OISD Small", "AdAway Hosts" };
                    String[] u = { HostsBlocker.DEFAULT_URL, HostsBlocker.URL_OISD_SMALL, HostsBlocker.URL_ADAWAY };
                    new AlertDialog.Builder(this).setTitle("Выбери список").setItems(p, (d2, which) -> {
                        HostsBlocker.setUrl(this, u[which]);
                        toast("Скачиваю " + p[which] + "…");
                        HostsBlocker.updateAsync(this, u[which], (ok, msg) -> {
                            toast(msg);
                            if (!isDestroyed()) render();
                        });
                    }).show();
                })
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Скачать и применить", (d, w) -> {
                    toast("Скачиваю hosts-лист…");
                    HostsBlocker.updateAsync(this, in.getText().toString(), (ok, msg) -> {
                        toast(msg);
                        if (!isDestroyed()) render();
                    });
                }).show();
    }

    private void showCustomHostListsDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(4));
        final EditText blockIn = field("Заблокировать (через запятую или строку)", HostsBlocker.customBlockRaw(this));
        blockIn.setSingleLine(false);
        blockIn.setMaxLines(4);
        final EditText allowIn = field("Белый список (не блокировать)", HostsBlocker.customAllowRaw(this));
        allowIn.setSingleLine(false);
        allowIn.setMaxLines(4);
        box.addView(label("Чёрный список доменов", 12, MUTED)); box.addView(blockIn);
        box.addView(label("Белый список доменов (приоритет выше)", 12, MUTED)); box.addView(allowIn);
        new AlertDialog.Builder(this).setTitle("Свои правила блокировки")
                .setView(box)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Применить", (d, w) -> {
                    HostsBlocker.setCustomLists(this, blockIn.getText().toString(), allowIn.getText().toString());
                    toast("Правила применены (" + HostsBlocker.domainCount(this) + " доменов)");
                    render();
                }).show();
    }

    private void showAgeDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(4));

        final EditText ageIn = field("Возраст (7–99)", String.valueOf(AgeProfile.age(this)));
        ageIn.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(label("Возраст владельца (" + AgePolicy.tierLabel(AgeProfile.age(this)) + ")", 12, MUTED));
        box.addView(ageIn);
        box.addView(label("Последнее обновление: " + AgeProfile.lastReason(this), 11, MUTED));

        final CheckBox cbAuto = checkBox("Автоанализ: редактировать возраст по общению с Мятой", AgeProfile.isAutoAdjust(this));
        final CheckBox cbNoSwear = checkBox("Запретить Мяте материться в любом возрасте", AgeProfile.blockProfanityAlways(this));
        final CheckBox cbLock = checkBox("Закрепить возраст вручную (отключить автоанализ)", AgeProfile.isLocked(this));
        box.addView(cbAuto);
        box.addView(cbNoSwear);
        box.addView(cbLock);

        new AlertDialog.Builder(this).setTitle("Возраст и защита контента ИИ")
                .setMessage("При возрасте до 18 лет Мята строго не использует мат (даже если перенимает стиль пользователя) и не предлагает 18+ контент.")
                .setView(box)
                .setNeutralButton("Пресеты", (d, w) -> {
                    String[] presets = { "До 13 лет · Детский (11)", "13–17 лет · Подросток (16)", "18+ лет · Взрослый (21)" };
                    int[] ages = { 11, 16, 21 };
                    new AlertDialog.Builder(this).setTitle("Возрастная группа").setItems(presets, (d2, which) -> {
                        AgeProfile.setAgeManual(this, ages[which], "Выбран пресет «" + presets[which] + "»");
                        toast("Возраст обновлён: " + ages[which]);
                        render();
                    }).show();
                })
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, w) -> {
                    int parsed = AgeProfile.age(this);
                    try { parsed = Integer.parseInt(ageIn.getText().toString().trim()); } catch (NumberFormatException ignored) { }
                    AgeProfile.setAgeManual(this, parsed, "Задано в настройках");
                    AgeProfile.setLocked(this, cbLock.isChecked());
                    AgeProfile.setAutoAdjust(this, !cbLock.isChecked() && cbAuto.isChecked());
                    AgeProfile.setBlockProfanityAdult(this, cbNoSwear.isChecked());
                    toast("Возраст и фильтр сохранены (" + AgeProfile.age(this) + " лет)");
                    render();
                }).show();
    }

    private void showPowerModeDialog() {
        String[] opts = {
            "Авто Мяты (Максимум в играх / Эко в лёгких)",
            "Максимум (2.80 ГГц Big + 1.76 ГГц Little)",
            "Стандарт (динамический schedutil)",
            "Эко-мощность (потолок 1.54 ГГц без урезания функций ОС)"
        };
        String[] vals = {
            PerformancePolicy.MODE_AUTO,
            PerformancePolicy.PROFILE_MAX,
            PerformancePolicy.PROFILE_BALANCED,
            PerformancePolicy.PROFILE_ECO
        };
        String cur = PerformanceGovernor.globalMode(this);
        int idx = 0;
        for (int i = 0; i < vals.length; i++) if (vals[i].equals(cur)) idx = i;
        new AlertDialog.Builder(this).setTitle("Мощность устройства (CPU)")
                .setSingleChoiceItems(opts, idx, (d, which) -> {
                    PerformanceGovernor.setGlobalMode(this, vals[which]);
                    toast("Мощность: " + PerformancePolicy.modeLabelRu(vals[which]));
                    d.dismiss();
                    render();
                })
                .setNeutralButton("По приложениям…", (d, w) -> showPerAppPowerDialog())
                .setNegativeButton("Закрыть", null).show();
    }

    private void showPerAppPowerDialog() {
        final List<AppItem> items = loadInstalledApps();
        if (items.isEmpty()) { toast("Нет приложений для настройки"); return; }
        String[] labels = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            AppItem it = items.get(i);
            String ov = PerformanceGovernor.appOverride(this, it.pkg);
            String tag = ov.isEmpty() ? "Авто" : PerformancePolicy.profileShortRu(ov);
            labels[i] = it.label + "  [" + tag + "]";
        }
        new AlertDialog.Builder(this).setTitle("Мощность по приложениям")
                .setItems(labels, (d, which) -> {
                    final AppItem chosen = items.get(which);
                    String[] opts = { "Авто Мяты", "Максимум (Игры · 2.80 ГГц)", "Стандарт", "Эко-мощность (1.54 ГГц)" };
                    String[] vals = { "", PerformancePolicy.PROFILE_MAX, PerformancePolicy.PROFILE_BALANCED, PerformancePolicy.PROFILE_ECO };
                    String cur = PerformanceGovernor.appOverride(this, chosen.pkg);
                    int idx = 0;
                    for (int k = 1; k < vals.length; k++) if (vals[k].equals(cur)) idx = k;
                    new AlertDialog.Builder(this).setTitle(chosen.label)
                            .setSingleChoiceItems(opts, idx, (d2, w2) -> {
                                PerformanceGovernor.setAppOverride(this, chosen.pkg, vals[w2]);
                                toast(chosen.label + ": " + opts[w2]);
                                d2.dismiss();
                                render();
                            }).setNegativeButton("Отмена", null).show();
                }).setNegativeButton("Закрыть", null).show();
    }

    private void showSmartVpnDialog() {
        final VpnPolicy.Profile active = SmartVpnManager.activeProfile(this);
        final boolean enabled = SmartVpnManager.isEnabled(this);
        final boolean perApp = SmartVpnManager.isPerAppOnly(this);
        final boolean autoAdd = SmartVpnManager.isAutoAddFailedApps(this);
        final int routed = SmartVpnManager.allowedApps(this).size();
        final int failed = SmartVpnManager.failedSuggestedApps(this).size();

        List<String> items = new ArrayList<>();
        List<Runnable> runs = new ArrayList<>();

        if (active != null) {
            items.add(enabled ? "Выключить Умный VPN (" + active.name + ")" : "Включить Умный VPN (" + active.name + ")");
            runs.add(() -> {
                if (enabled) {
                    SmartVpnManager.setEnabled(this, false);
                    toast("Умный VPN выключен");
                    render();
                } else {
                    Intent prep = VpnService.prepare(this);
                    if (prep != null) startActivityForResult(prep, REQ_PREPARE_VPN);
                    else { SmartVpnManager.setEnabled(this, true); toast("Умный VPN включён"); render(); }
                }
            });
        }

        items.add("+ Добавить VPN-сервер (SOCKS5 / HTTP / локальный порт / URI)");
        runs.add(this::showAddVpnProfileDialog);

        if (!SmartVpnManager.profiles(this).isEmpty()) {
            items.add("Выбрать или удалить VPN-профиль (" + SmartVpnManager.profiles(this).size() + ")");
            runs.add(this::showManageVpnProfilesDialog);
        }

        items.add("Приложения через VPN: " + routed + (failed > 0 ? " (не открылись напрямую: " + failed + "!)" : ""));
        runs.add(this::showVpnAppsDialog);

        items.add("Режим: " + (perApp ? "Только выбранные приложения (переключить)" : "Все приложения через VPN (переключить)"));
        runs.add(() -> {
            SmartVpnManager.setPerAppOnly(this, !perApp);
            toast(!perApp ? "Через VPN идут только выбранные приложения" : "Через VPN идут все приложения");
            render();
        });

        items.add("Автодобавление не открывшихся приложений: " + (autoAdd ? "Вкл (выключить)" : "Выкл (включить)"));
        runs.add(() -> {
            SmartVpnManager.setAutoAddFailedApps(this, !autoAdd);
            toast(!autoAdd ? "Не открывшиеся напрямую приложения будут добавляться в VPN автоматически" : "Автодобавление выключено (только подсказки)");
            render();
        });

        new AlertDialog.Builder(this).setTitle("Умный VPN и обход по приложениям")
                .setItems(items.toArray(new String[0]), (d, which) -> runs.get(which).run())
                .setNegativeButton("Закрыть", null).show();
    }

    private void showAddVpnProfileDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(4));

        final EditText uriIn = field("socks5://user:pass@host:1080#МойVPN или 127.0.0.1:10808", "");
        final EditText nameIn = field("Название (необязательно)", "");
        final EditText hostIn = field("Хост / IP (если без URI)", "");
        final EditText portIn = field("Порт (напр. 1080 или 10808)", "1080");
        portIn.setInputType(InputType.TYPE_CLASS_NUMBER);
        final EditText userIn = field("Логин (необязательно)", "");
        final EditText passIn = field("Пароль (необязательно)", "");
        passIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final CheckBox cbHttp = checkBox("Протокол HTTP CONNECT (выкл = SOCKS5)", false);

        box.addView(label("Быстрая вставка URI (или заполни поля ниже)", 12, MINT));
        box.addView(uriIn);
        box.addView(label("Название", 11, MUTED)); box.addView(nameIn);
        box.addView(label("Сервер и порт", 11, MUTED)); box.addView(hostIn); box.addView(portIn);
        box.addView(label("Авторизация (если нужна)", 11, MUTED)); box.addView(userIn); box.addView(passIn);
        box.addView(cbHttp);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        new AlertDialog.Builder(this).setTitle("Добавить VPN-профиль")
                .setView(sv)
                .setNeutralButton("Локальный core", (d, w) -> {
                    SmartVpnManager.addProfile(this, new VpnPolicy.Profile("Локальный прокси (127.0.0.1:10808)",
                            VpnPolicy.PROTO_SOCKS5, "127.0.0.1", 10808, "", ""));
                    toast("Добавлен локальный SOCKS5-профиль 127.0.0.1:10808");
                    render();
                })
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String rawUri = uriIn.getText().toString().trim();
                    VpnPolicy.Profile p = null;
                    if (!rawUri.isEmpty()) {
                        p = VpnPolicy.parseUri(rawUri);
                    } else {
                        String host = hostIn.getText().toString().trim();
                        int port = 1080;
                        try { port = Integer.parseInt(portIn.getText().toString().trim()); } catch (NumberFormatException ignored) { }
                        p = new VpnPolicy.Profile(nameIn.getText().toString().trim(),
                                cbHttp.isChecked() ? VpnPolicy.PROTO_HTTP : VpnPolicy.PROTO_SOCKS5,
                                host, port, userIn.getText().toString().trim(), passIn.getText().toString().trim());
                    }
                    if (p == null || !p.isValid()) {
                        toast("Проверь адрес и порт VPN-сервера");
                        return;
                    }
                    SmartVpnManager.addProfile(this, p);
                    toast("VPN-профиль «" + p.name + "» сохранён");
                    render();
                }).show();
    }

    private void showManageVpnProfilesDialog() {
        final List<VpnPolicy.Profile> list = SmartVpnManager.profiles(this);
        if (list.isEmpty()) return;
        int cur = SmartVpnManager.activeIndex(this);
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            VpnPolicy.Profile p = list.get(i);
            labels[i] = (i == cur ? "● " : "○ ") + p.name + " (" + p.summary() + ")";
        }
        new AlertDialog.Builder(this).setTitle("VPN-профили")
                .setItems(labels, (d, which) -> {
                    new AlertDialog.Builder(this).setTitle(list.get(which).name)
                            .setItems(new String[]{"Сделать активным", "Удалить профиль"}, (d2, act) -> {
                                if (act == 0) {
                                    SmartVpnManager.saveProfiles(this, list, which);
                                    SmartVpnManager.reloadIfRunning(this);
                                    toast("Активный VPN: " + list.get(which).name);
                                } else {
                                    SmartVpnManager.removeProfile(this, which);
                                    toast("Профиль удалён");
                                }
                                render();
                            }).show();
                }).setNegativeButton("Закрыть", null).show();
    }

    private void showVpnAppsDialog() {
        final List<AppItem> allApps = loadInstalledApps();
        final Set<String> failed = SmartVpnManager.failedSuggestedApps(this);
        final Set<String> allowed = SmartVpnManager.allowedApps(this);
        final String lastPkg = SmartVpnManager.lastNonHomePackage(this);

        // Pin failed-to-open and recently opened apps to the top so user can add them in 1 tap!
        Collections.sort(allApps, (a, b) -> {
            int sa = failed.contains(a.pkg) ? 0 : (a.pkg.equals(lastPkg) ? 1 : (allowed.contains(a.pkg) ? 2 : 3));
            int sb = failed.contains(b.pkg) ? 0 : (b.pkg.equals(lastPkg) ? 1 : (allowed.contains(b.pkg) ? 2 : 3));
            if (sa != sb) return Integer.compare(sa, sb);
            return Collator.getInstance().compare(a.label, b.label);
        });

        final String[] names = new String[allApps.size()];
        final boolean[] checked = new boolean[allApps.size()];
        for (int i = 0; i < allApps.size(); i++) {
            AppItem it = allApps.get(i);
            String prefix = failed.contains(it.pkg) ? "[Не открылось] " : (it.pkg.equals(lastPkg) ? "[Недавнее] " : "");
            names[i] = prefix + it.label;
            checked[i] = allowed.contains(it.pkg);
        }

        new AlertDialog.Builder(this).setTitle("Приложения через VPN")
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Применить", (d, w) -> {
                    for (int i = 0; i < allApps.size(); i++) {
                        SmartVpnManager.setAppRouted(this, allApps.get(i).pkg, checked[i]);
                    }
                    toast("Список приложений VPN обновлён (" + SmartVpnManager.allowedApps(this).size() + ")");
                    render();
                }).show();
    }

    private void showControlCenterDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(4));

        final CheckBox cbVert = checkBox("Бесконечная прокрутка панели вниз (без страниц)", ChoiceProfile.isControlCenterVertical(this));
        final CheckBox cbFeat = checkBox("2 крупные верхние карточки (Wi-Fi / Интернет / Bluetooth)", ChoiceProfile.isControlCenterFeatured(this));
        final CheckBox cbPct = checkBox("Показывать крупный процент яркости слева от ползунка", ChoiceProfile.isControlCenterBrightnessPct(this));
        final int[] cols = { ChoiceProfile.controlCenterColumns(this) };
        final TextView colsBtn = label("Колонок в панели управления: " + cols[0], 14, MINT);
        colsBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        colsBtn.setBackground(cardBg());
        colsBtn.setOnClickListener(v -> {
            cols[0] = cols[0] == 3 ? 4 : (cols[0] == 4 ? 2 : 3);
            colsBtn.setText("Колонок в панели управления: " + cols[0]);
        });

        box.addView(cbVert);
        box.addView(colsBtn);
        box.addView(cbFeat);
        box.addView(cbPct);

        new AlertDialog.Builder(this).setTitle("Панель управления (Центр управления)")
                .setMessage("Изменения применяются к шторке сразу без перезагрузки.")
                .setView(box)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Применить", (d, w) -> {
                    ChoiceProfile.setControlCenterVertical(this, cbVert.isChecked());
                    ChoiceProfile.setControlCenterColumns(this, cols[0]);
                    ChoiceProfile.setControlCenterFeatured(this, cbFeat.isChecked());
                    ChoiceProfile.setControlCenterBrightnessPct(this, cbPct.isChecked());
                    toast("Панель управления обновлена");
                    render();
                }).show();
    }

    private void showSpecificWidgetsDialog() {
        final List<WidgetCatalog.Entry> catalog = WidgetCatalog.all();
        List<TileSpec> cur = store.read();
        Set<String> present = new HashSet<>();
        for (TileSpec t : cur) if (TileSpec.WIDGET.equals(t.kind)) present.add(t.component);

        final String[] names = new String[catalog.size()];
        final boolean[] checked = new boolean[catalog.size()];
        for (int i = 0; i < catalog.size(); i++) {
            WidgetCatalog.Entry e = catalog.get(i);
            names[i] = e.title;
            checked[i] = present.contains(e.slug);
        }
        new AlertDialog.Builder(this).setTitle("Специфичные виджеты на рабочем столе")
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, w) -> {
                    for (int i = 0; i < catalog.size(); i++) {
                        String slug = catalog.get(i).slug;
                        if (checked[i]) store.addWidget(slug);
                        else store.removeWidget(slug);
                    }
                    toast("Виджеты рабочего стола обновлены");
                    render();
                }).show();
    }

    private static final class AppItem {
        final String pkg;
        final String label;
        AppItem(String pkg, String label) { this.pkg = pkg; this.label = label; }
    }

    private List<AppItem> loadInstalledApps() {
        List<AppItem> out = new ArrayList<>();
        PackageManager pm = getPackageManager();
        List<ResolveInfo> list = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        Set<String> seen = new HashSet<>();
        String ownPkg = getPackageName();
        for (ResolveInfo r : list) {
            if (r.activityInfo == null) continue;
            String pkg = r.activityInfo.packageName;
            String lbl = r.loadLabel(pm).toString();
            if (AppListFilter.shouldHideFromLauncher(ownPkg, pkg, r.activityInfo.name, lbl)) continue;
            if (seen.add(pkg)) out.add(new AppItem(pkg, lbl));
        }
        Collator col = Collator.getInstance();
        Collections.sort(out, (a, b) -> col.compare(a.label, b.label));
        return out;
    }

    private CheckBox checkBox(String text, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setChecked(checked);
        cb.setTextColor(TEXT);
        cb.setButtonTintList(ColorStateList.valueOf(MINT));
        cb.setPadding(dp(4), dp(8), dp(4), dp(8));
        return cb;
    }

    private static String scopeName(int scope) {
        if (scope == CloudBrain.SCOPE_SHORT_HISTORY) return "Короткая история";
        if (scope == CloudBrain.SCOPE_FULL_CHAT) return "Полный чат";
        return "Только запрос";
    }

    private void addSection(String title) {
        TextView v = label(title, 14, MINT);
        v.setAccessibilityHeading(true);
        v.setPadding(dp(4), dp(12), dp(4), dp(8));
        list.addView(v);
    }

    private void addRow(String titleText, String subtitleText, Runnable onClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(13), dp(16), dp(13));
        card.setBackground(cardBg());
        card.setClickable(true);
        card.setFocusable(true);
        card.setScreenReaderFocusable(true);
        card.setMinimumHeight(dp(48));
        card.setOnClickListener(v -> onClick.run());
        card.addView(label(titleText, 15, TEXT));
        TextView sub = label(subtitleText, 12, MUTED);
        sub.setPadding(0, dp(4), 0, 0);
        card.addView(sub);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2);
        lp.bottomMargin = dp(6);
        list.addView(card, lp);
    }

    private EditText field(String hint, String value) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint(hint);
        e.setText(value);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        return e;
    }

    private RippleDrawable cardBg() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), 0x213fc6a2);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(16));
        return new RippleDrawable(ColorStateList.valueOf(0x2489f4ce), bg, mask);
    }

    private TextView label(String text, float sp, int color) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    private void toast(String msg) { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show(); }

    private void showWallpaperDialog() {
        int cur = WallpaperManagerHelper.currentIndex(this);
        new AlertDialog.Builder(this).setTitle("Обои MintGlitchØS")
                .setSingleChoiceItems(WallpaperManagerHelper.NAMES, cur, (d, which) -> {
                    d.dismiss();
                    toast("Применяю обои…");
                    WallpaperManagerHelper.applyAsync(this, which, () -> mainHandler.post(() -> {
                        toast("Обои обновлены");
                        if (!isDestroyed()) render();
                    }));
                }).setNegativeButton("Закрыть", null).show();
    }

    private void showIconStyleDialog() {
        String[] styles = { IconStylizer.styleLabel(0), IconStylizer.styleLabel(1), IconStylizer.styleLabel(2),
                IconStylizer.styleLabel(IconStylizer.STYLE_CONTOUR) };
        new AlertDialog.Builder(this).setTitle("Стиль иконок")
                .setSingleChoiceItems(styles, IconStylizer.style(this), (d, which) -> {
                    IconStylizer.setStyle(this, which);
                    d.dismiss();
                    toast("Стиль иконок: " + styles[which]);
                    render();
                }).setNegativeButton("Закрыть", null).show();
    }

    private void showFinderToneDialog() {
        final int[] picked = { FinderToneGenerator.selectedPreset(this) };
        new AlertDialog.Builder(this).setTitle("Мелодия поиска телефона")
                .setSingleChoiceItems(FinderToneGenerator.PRESET_NAMES, picked[0], (d, which) -> {
                    picked[0] = which;
                    FinderToneGenerator.setSelectedPreset(this, which);
                })
                .setNeutralButton("▶ Прослушать", (d, w) -> {
                    previewTone.start(this, picked[0]);
                    mainHandler.postDelayed(() -> previewTone.stop(this), 3000L);
                })
                .setPositiveButton("Готово", (d, w) -> { previewTone.stop(this); render(); })
                .setOnDismissListener(d -> previewTone.stop(this))
                .show();
    }

    private void showRootSwitchDialog() {
        int[] order = ChoiceProfile.displayOrder();
        String[] details = ChoiceProfile.optionDetails(ChoiceProfile.CAT_ROOT);
        String[] opts = new String[order.length];
        for (int i = 0; i < order.length; i++) opts[i] = details[order[i]];
        int cur = ChoiceProfile.get(this, ChoiceProfile.CAT_ROOT);
        int selected = -1;
        for (int i = 0; i < order.length; i++) if (order[i] == cur) selected = i;
        new AlertDialog.Builder(this).setTitle("Root и модули")
                .setSingleChoiceItems(opts, selected, (d, position) -> {
                    int which = order[position];
                    d.dismiss();
                    toast("Применяю режим Root…");
                    RootManager.applyRootModeAsync(this, which, status -> {
                        if (isFinishing() || isDestroyed()) return;
                        toast(RootManager.statusLabelRu(status));
                        render();
                    });
                })
                .setNegativeButton("Закрыть", null).show();
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
