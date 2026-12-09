package app.contouros.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.service.quicksettings.TileService;
import android.text.InputType;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Native glitchOS settings (injected into Android Settings -> System): desktop, AI brain, care, hosts adblock, VPN tether. */
public final class HomeSettingsActivity extends Activity {
    private static final int BG = Color.rgb(9, 13, 18);
    private static final int SURFACE = Color.rgb(22, 29, 37);
    private static final int TEXT = Color.rgb(239, 244, 248);
    private static final int MUTED = Color.rgb(162, 176, 189);
    private static final int MINT = Color.rgb(187, 242, 207);

    private SharedPreferences prefs;
    private HomeStore store;
    private LinearLayout list;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarContrastEnforced(false);
        prefs = getSharedPreferences(QuietTile.PREFERENCES, MODE_PRIVATE);
        store = new HomeStore(prefs);
        render();
        WindowInsetsController ctrl = getWindow().getInsetsController();
        if (ctrl != null) ctrl.setSystemBarsAppearance(0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
    }

    @Override protected void onResume() { super.onResume(); render(); }

    private void render() {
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
        back.setPadding(dp(10), dp(6), dp(14), dp(6));
        back.setOnClickListener(v -> finish());
        header.addView(back);
        header.addView(label("glitchOS", 20, TEXT));
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(6), dp(16), dp(28));
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        addSection("Помощница и забота");
        boolean cloudOn = CloudBrain.configured(this);
        addRow("Мозг помощницы (Облако / Офлайн)",
                cloudOn ? "Облако: " + CloudBrain.model(this) + " · офлайн-откат на Qwen"
                        : "Только офлайн (Qwen) · нажми, чтобы задать API-ключ",
                this::showBrainDialog);

        List<ActionJournal.Entry> entries = ActionJournal.read(this);
        addRow("Журнал действий помощницы",
                entries.isEmpty() ? "Пока пусто · здесь можно отменять действия"
                        : "Записей: " + entries.size() + " · последнее: " + entries.get(0).text,
                this::showJournalDialog);

        boolean careOn = CareReceiver.isEnabled(this);
        addRow("Забота (сон, заряд 15%, экран, утро)",
                (careOn ? "Активна" : "Выключена") + " · уведомления: "
                        + (CareListener.isConnected() ? "доступ есть" : "ожидание"),
                () -> {
                    CareReceiver.setEnabled(this, !careOn);
                    if (!careOn) CareReceiver.ensureScheduled(this);
                    toast(careOn ? "Забота выключена" : "Забота включена");
                    render();
                });

        addSection("Root и модули");
        boolean ksuReady = RootManager.isManagerInstalled(this);
        addRow("KernelSU-Next (Root и модули)",
                ksuReady ? "Встроен в ядро · открыть управление root-правами и модулями"
                        : RootManager.hasBundledApk()
                                ? "Встроен в ядро · нажми, чтобы установить менеджер KernelSU-Next"
                                : "Менеджер KernelSU-Next не установлен",
                new Runnable() {
                    @Override public void run() {
                        RootManager.openOrInstall(HomeSettingsActivity.this);
                    }
                });

        addSection("Сеть и блокировка рекламы (нативно)");
        boolean hostsOn = HostsBlocker.isEnabled(this);
        int doms = HostsBlocker.domainCount(this);
        addRow("Системный hosts-блокер (уровень Energized)",
                hostsOn ? "Включён · " + doms + " доменов (0 мс в DnsResolver)"
                        : doms > 0 ? "Выключен · в кэше " + doms + " доменов"
                        : "Не загружен · задай URL (GitHub / Energized / StevenBlack)",
                this::showHostsDialog);

        String dnsState = AgentTools.currentAdblock(this);
        addRow("Private DNS (доп-опция)",
                "off".equals(dnsState) ? "Авто (по умолчанию)" : "Активен: " + dnsState,
                this::showPrivateDnsDialog);

        boolean vpnTether = AgentTools.isVpnTetheringEnabled(this);
        addRow("Раздача VPN через точку доступа",
                vpnTether ? "Включена · клиенты точки доступа идут через VPN"
                        : "Выключена · клиенты идут напрямую",
                () -> {
                    toast(AgentTools.setVpnTethering(this, !vpnTether));
                    render();
                });

        addSection("Рабочий стол и эффекты");
        addRow("Плотность сетки плиток",
                store.columns() == 6 ? "6 клеток в ряд · компактнее" : "4 клетки в ряд · крупнее",
                () -> new AlertDialog.Builder(this).setTitle("Плотность плиток")
                        .setSingleChoiceItems(new String[]{"4 клетки · крупнее", "6 клеток · компактнее"},
                                store.columns() == 6 ? 1 : 0, (d, which) -> {
                                    store.setColumns(which == 0 ? 4 : 6);
                                    d.dismiss();
                                    render();
                                }).setNegativeButton("Закрыть", null).show());

        boolean quietNow = prefs.getBoolean(QuietTile.QUIET, false);
        addRow("Анимация и системные гличи",
                quietNow ? "На паузе · нажми, чтобы включить" : "Активны (неровные интервалы до ~5 минут)",
                () -> {
                    prefs.edit().putBoolean(QuietTile.QUIET, !quietNow).apply();
                    if (quietNow) AssistantPresence.setGlitchesEnabled(this, true);
                    SystemGlitchService.sync(this);
                    TileService.requestListeningState(this, new ComponentName(this, QuietTile.class));
                    toast(quietNow ? "Анимация и гличи включены" : "Анимация и гличи на паузе");
                    render();
                });

        addRow("Открыть помощницу",
                "Диалог, действия и живые сцены",
                () -> startActivity(new Intent(this, AssistantActivity.class).putExtra(AssistantActivity.SHOW_WELCOME, false)));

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
                        .setMessage("Приложения, переписка, настройки мозга и журнал сохранятся.")
                        .setNegativeButton("Отмена", null)
                        .setPositiveButton("Вернуть", (d, w) -> { store.write(HomeStore.defaults()); toast("Сетка восстановлена"); render(); }).show());

        addRow("О системе glitchOS",
                "Версия " + appVersion() + " · руки помощницы, забота, hosts-блокер, раздача VPN",
                () -> new AlertDialog.Builder(this).setTitle("glitchOS · " + appVersion())
                        .setMessage("Помощница выполняет действия сразу и пишет их в журнал с отменой.\n"
                                + "Системный hosts-блокер работает прямо в DnsResolver без рута и Magisk.\n"
                                + "Свайп справа налево на рабочем столе открывает все приложения.")
                        .setPositiveButton("Понятно", null).show());

        setContentView(root);
        root.requestApplyInsets();
    }

    private void showBrainDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(6));

        EditText keyIn = field("API-ключ (хранится только на телефоне)", CloudBrain.key(this));
        keyIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText urlIn = field("Base URL (OpenAI-совместимый)", CloudBrain.url(this));
        EditText modelIn = field("Модель", CloudBrain.model(this));
        box.addView(label("API-ключ", 12, MUTED)); box.addView(keyIn);
        box.addView(label("Base URL", 12, MUTED)); box.addView(urlIn);
        box.addView(label("Модель", 12, MUTED)); box.addView(modelIn);

        new AlertDialog.Builder(this).setTitle("Мозг помощницы (облако)")
                .setView(box)
                .setNeutralButton("Пресеты", (d, w) -> {
                    String[] presets = {"Gemini Flash (Google AI Studio)", "OpenAI (gpt-4o-mini)", "Ollama на ПК (локальная сеть)"};
                    new AlertDialog.Builder(this).setTitle("Выбери провайдера").setItems(presets, (d2, which) -> {
                        SharedPreferences.Editor ed = CloudBrain.prefs(this).edit().putBoolean(CloudBrain.KEY_ENABLED, true);
                        if (which == 0) ed.putString(CloudBrain.KEY_URL, CloudBrain.DEFAULT_URL).putString(CloudBrain.KEY_MODEL, CloudBrain.DEFAULT_MODEL);
                        else if (which == 1) ed.putString(CloudBrain.KEY_URL, "https://api.openai.com/v1/").putString(CloudBrain.KEY_MODEL, "gpt-4o-mini");
                        else ed.putString(CloudBrain.KEY_URL, "http://192.168.1.2:11434/v1/").putString(CloudBrain.KEY_MODEL, "qwen2.5:7b");
                        ed.apply();
                        showBrainDialog();
                    }).show();
                })
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String k = keyIn.getText().toString().trim();
                    String u = urlIn.getText().toString().trim();
                    String m = modelIn.getText().toString().trim();
                    CloudBrain.prefs(this).edit()
                            .putString(CloudBrain.KEY_KEY, k)
                            .putString(CloudBrain.KEY_URL, u.isEmpty() ? CloudBrain.DEFAULT_URL : u)
                            .putString(CloudBrain.KEY_MODEL, m.isEmpty() ? CloudBrain.DEFAULT_MODEL : m)
                            .putBoolean(CloudBrain.KEY_ENABLED, !k.isEmpty())
                            .apply();
                    toast(k.isEmpty() ? "Облако отключено (только офлайн)" : "Облачный мозг сохранён");
                    render();
                }).show();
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
        new AlertDialog.Builder(this).setTitle("Журнал действий (нажми для отмены)")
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
        items.add("Задать URL и обновить список (GitHub / Energized)");
        runs.add(() -> {
            EditText in = field("https://raw.githubusercontent.com/...", HostsBlocker.url(this));
            LinearLayout pad = new LinearLayout(this);
            pad.setPadding(dp(18), dp(8), dp(18), dp(4));
            pad.addView(in, new LinearLayout.LayoutParams(-1, -2));
            new AlertDialog.Builder(this).setTitle("URL hosts-листа")
                    .setMessage("Поддерживаются форматы Energized, StevenBlack, OISD и списки доменов.")
                    .setView(pad)
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Скачать и применить", (d, w) -> {
                        toast("Скачиваю hosts-лист…");
                        HostsBlocker.updateAsync(this, in.getText().toString(), (ok, msg) -> {
                            toast(msg);
                            if (!isDestroyed()) render();
                        });
                    }).show();
        });
        new AlertDialog.Builder(this).setTitle("Системный hosts-блокер")
                .setItems(items.toArray(new String[0]), (d, which) -> runs.get(which).run())
                .setNegativeButton("Закрыть", null).show();
    }

    private void showPrivateDnsDialog() {
        String[] opts = {"Авто (выкл)", "AdGuard DNS (dns.adguard-dns.com)", "Mullvad AdBlock (adblock.dns.mullvad.net)"};
        String cur = AgentTools.currentAdblock(this);
        int idx = "adguard".equals(cur) ? 1 : "mullvad".equals(cur) ? 2 : 0;
        new AlertDialog.Builder(this).setTitle("Private DNS")
                .setSingleChoiceItems(opts, idx, (d, which) -> {
                    String msg = which == 0 ? AgentTools.setAdblock(this, false, "adguard")
                            : AgentTools.setAdblock(this, true, which == 2 ? "mullvad" : "adguard");
                    toast(msg);
                    d.dismiss();
                    render();
                }).setNegativeButton("Закрыть", null).show();
    }

    private void addSection(String title) {
        TextView v = label(title, 12, MINT);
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
        card.setOnClickListener(v -> onClick.run());
        card.addView(label(titleText, 15, TEXT));
        TextView sub = label(subtitleText, 12, MUTED);
        sub.setPadding(0, dp(4), 0, 0);
        card.addView(sub);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2);
        lp.bottomMargin = dp(8);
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
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), Color.argb(46, 203, 195, 243));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(14));
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(32, 187, 242, 207)), bg, mask);
    }

    private TextView label(String text, float sp, int color) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    private void toast(String msg) { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show(); }

    private String appVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { return "0.10.0"; }
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
