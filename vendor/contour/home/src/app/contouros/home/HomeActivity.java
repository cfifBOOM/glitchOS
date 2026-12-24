package app.contouros.home;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.usage.StorageStatsManager;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.VpnService;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class HomeActivity extends Activity {
    private static final int BG = Color.rgb(9, 13, 18);
    private static final int SURFACE = Color.rgb(22, 29, 37);
    private static final int WIDGET_BG = Color.rgb(18, 25, 34);
    private static final int TEXT = Color.rgb(239, 244, 248);
    private static final int MUTED = Color.rgb(162, 176, 189);
    private static final int BOARD_LINE = 0xffd2dde0;
    private static final int MINT = Color.rgb(187, 242, 207);
    private static final int LILAC = Color.rgb(203, 195, 243);
    private static final int APPWIDGET_HOST_ID = 0x474C;
    private static final int REQ_BIND_APPWIDGET = 4101;
    private static final int REQ_PREPARE_VPN = 4102;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<AppEntry> apps = new ArrayList<>();
    private final List<Binding> bindings = new ArrayList<>();
    private SharedPreferences prefs;
    private HomeStore store;
    private List<TileSpec> tiles;
    private AppWidgetManager appWidgetManager;
    private AppWidgetHost appWidgetHost;
    private int pendingWidgetId = -1;
    private String pendingWidgetLabel = "";

    private LinearLayout root;
    private GlitchOverlayView glitchOverlay;
    private SwipePanel pager;
    private ScrollView scroll;
    private AppAdapter appsAdapter;
    private EditText appSearch;
    private TextView clock;
    private TextView date;
    private int renderedColumns = -1;
    private String renderedLayoutSig = "";
    private int renderedSwipeMode = -1;
    private boolean renderedDesktopGrid;
    private boolean renderedShowMyata;
    private int renderedIcons = -1;
    private Typeface displayFace;
    private boolean resumed;
    private boolean receiversRegistered;
    private boolean packagesRegistered;
    private boolean networkRegistered;
    private boolean loadingApps;
    private boolean loadingStorage;
    private long nextStorageRead;
    private StorageReading storage;
    private int batteryPercent = -1;
    private int batteryTempDeciC = -1;
    private boolean charging;
    private ConnectivityManager connectivity;
    private AlarmManager alarmManager;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            refreshState();
            main.postDelayed(this, 15000L);
        }
    };

    private final SharedPreferences.OnSharedPreferenceChangeListener preferencesChanged = (p, key) -> {
        if (QuietTile.QUIET.equals(key)) {
            refreshState();
            TileService.requestListeningState(this, new ComponentName(this, QuietTile.class));
        } else if (AssistantPresence.KEY.equals(key) || AssistantPresence.KEY_GLITCHES.equals(key)
                || AssistantPresence.KEY_LAST_INTERACTION.equals(key) || "widget_focus_note".equals(key)) {
            refreshState();
        }
    };

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) readBattery(intent);
            refreshState();
        }
    };

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { loadApps(); }
    };

    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) { stateChanged(); }
        @Override public void onLost(Network network) { stateChanged(); }
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) { stateChanged(); }
        private void stateChanged() { main.post(() -> { if (resumed) refreshState(); }); }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarContrastEnforced(false);
        prefs = getSharedPreferences(QuietTile.PREFERENCES, MODE_PRIVATE);
        store = new HomeStore(prefs);
        tiles = store.read();
        connectivity = getSystemService(ConnectivityManager.class);
        alarmManager = getSystemService(AlarmManager.class);
        appWidgetManager = AppWidgetManager.getInstance(this);
        appWidgetHost = new AppWidgetHost(this, APPWIDGET_HOST_ID);
        CareReceiver.ensureScheduled(this);
        PerformanceGovernor.ensureMonitorStarted(this);
        WallpaperManagerHelper.ensureDefaultAppliedOnce(this);
        renderHome();
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) controller.setSystemBarsAppearance(0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
    }

    @Override protected void onStart() {
        super.onStart();
        if (appWidgetHost != null) {
            try { appWidgetHost.startListening(); } catch (RuntimeException ignored) { }
        }
        prefs.registerOnSharedPreferenceChangeListener(preferencesChanged);
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        filter.addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
        filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        Intent battery;
        if (Build.VERSION.SDK_INT >= 33) battery = registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else battery = registerReceiver(stateReceiver, filter);
        receiversRegistered = true;
        IntentFilter packages = new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(packageReceiver, packages, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(packageReceiver, packages);
        packagesRegistered = true;
        if (battery != null) readBattery(battery);
        try {
            if (connectivity != null) { connectivity.registerDefaultNetworkCallback(networkCallback); networkRegistered = true; }
        } catch (SecurityException | IllegalArgumentException ignored) { networkRegistered = false; }
        loadApps();
    }

    @Override protected void onResume() {
        super.onResume();
        SystemAlarms.migrateLegacy(this);
        MintTypography.syncHeading(this);
        MintTypography.applyDotHeader(this, clock);
        resumed = true;
        List<TileSpec> latest = store.read();
        int cols = store.columns();
        int swipeMode = ChoiceProfile.desktopSwipeMode(this);
        boolean desktopGrid = ChoiceProfile.isDesktopIconGrid(this);
        boolean showMyata = ChoiceProfile.showMyataTile(this);
        if (cols != renderedColumns || !layoutSig(latest).equals(renderedLayoutSig)
                || swipeMode != renderedSwipeMode || desktopGrid != renderedDesktopGrid
                || showMyata != renderedShowMyata
                || renderedIcons != IconStylizer.style(this)) {
            tiles = latest;
            renderHome();
        }
        main.removeCallbacks(tick);
        tick.run();
    }

    private void openAssistant(boolean welcome) {
        startActivity(new Intent(this, AssistantActivity.class)
                .putExtra(AssistantActivity.SHOW_WELCOME, welcome));
    }

    @Override protected void onPause() {
        resumed = false;
        main.removeCallbacks(tick);
        stopAnimation();
        super.onPause();
    }

    @Override protected void onStop() {
        if (appWidgetHost != null) {
            try { appWidgetHost.stopListening(); } catch (RuntimeException ignored) { }
        }
        prefs.unregisterOnSharedPreferenceChangeListener(preferencesChanged);
        if (receiversRegistered) { unregisterReceiver(stateReceiver); receiversRegistered = false; }
        if (packagesRegistered) { unregisterReceiver(packageReceiver); packagesRegistered = false; }
        if (networkRegistered && connectivity != null) {
            connectivity.unregisterNetworkCallback(networkCallback);
            networkRegistered = false;
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (pager != null && pager.currentPage() == 1) {
            hideKeyboard();
            pager.showPage(0, true);
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (Intent.ACTION_MAIN.equals(intent.getAction())) {
            hideKeyboard();
            if (pager != null && pager.currentPage() != 0) pager.showPage(0, true);
            if (scroll != null) scroll.smoothScrollTo(0, 0);
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == DndControl.REQUEST) {
            toast(DndControl.result(this, resultCode, data));
            return;
        }
        if (requestCode == REQ_BIND_APPWIDGET) {
            if (resultCode == RESULT_OK && pendingWidgetId >= 0) {
                AppWidgetProviderInfo info = appWidgetManager.getAppWidgetInfo(pendingWidgetId);
                if (info != null) {
                    String comp = pendingWidgetId + ":" + info.provider.flattenToShortString();
                    addTile(new TileSpec(TileSpec.APPWIDGET, comp, pendingWidgetLabel, TileSpec.WIDE));
                }
            } else if (pendingWidgetId >= 0 && appWidgetHost != null) {
                appWidgetHost.deleteAppWidgetId(pendingWidgetId);
            }
            pendingWidgetId = -1;
            pendingWidgetLabel = "";
        } else if (requestCode == REQ_PREPARE_VPN) {
            if (resultCode == RESULT_OK) {
                SmartVpnManager.setEnabled(this, true);
                toast("Умный VPN включён");
                refreshState();
            }
        }
    }

    private void renderHome() {
        int oldScroll = scroll == null ? 0 : scroll.getScrollY();
        int oldPage = pager == null ? 0 : pager.currentPage();
        String oldQuery = appSearch == null ? "" : appSearch.getText().toString();
        renderedColumns = store.columns();
        renderedLayoutSig = layoutSig(tiles);
        renderedSwipeMode = ChoiceProfile.desktopSwipeMode(this);
        renderedDesktopGrid = ChoiceProfile.isDesktopIconGrid(this);
        renderedShowMyata = ChoiceProfile.showMyataTile(this);
        renderedIcons = IconStylizer.style(this);
        displayFace = MintTypography.face(this, MintTypography.SYSTEM);
        stopAnimation();
        bindings.clear();

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0x66090C12);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsets.Type.ime());
            v.setPadding(safe.left, safe.top, safe.right, Math.max(safe.bottom, ime.bottom));
            return insets;
        });
        FrameLayout host = new FrameLayout(this);
        host.addView(root, new FrameLayout.LayoutParams(-1, -1));
        glitchOverlay = new GlitchOverlayView(this);
        host.addView(glitchOverlay, new FrameLayout.LayoutParams(-1, -1));
        setContentView(host);
        root.requestApplyInsets();

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(12), dp(14), dp(28));
        content.setOnLongClickListener(v -> { showDesktopMenu(); return true; });
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // The clock and date share one line. Each side can shrink independently
        // for longer locale names, 12-hour time and larger accessibility text.
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(2), dp(3), dp(4), dp(12));
        header.setMinimumHeight(dp(88));
        clock = text("", 54, 0xff92ffce);
        MintTypography.applyDotHeader(this, clock);
        clock.setIncludeFontPadding(false);
        clock.setMaxLines(1);
        clock.setEllipsize(TextUtils.TruncateAt.END);
        clock.setAutoSizeTextTypeUniformWithConfiguration(18, 54, 2, TypedValue.COMPLEX_UNIT_SP);
        clock.setShadowLayer(dp(7), 0, 0, 0x426bffc3);
        clock.setOnClickListener(v -> openAlarms());
        clock.setOnLongClickListener(v -> { showDesktopMenu(); return true; });
        header.addView(clock, new LinearLayout.LayoutParams(0,-2, 0.59f));
        date = text("", 15, 0xffc7e9dd);
        date.setMaxLines(2);
        date.setGravity(Gravity.END);
        date.setEllipsize(TextUtils.TruncateAt.END);
        date.setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, TypedValue.COMPLEX_UNIT_SP);
        if (!renderedDesktopGrid) date.setTypeface(displayFace);
        date.setOnLongClickListener(v -> { showDesktopMenu(); return true; });
        header.addView(date, new LinearLayout.LayoutParams(0,-2, 0.41f));
        content.addView(header, new LinearLayout.LayoutParams(-1,-2));

        // Separate pinned native/Android widgets from classic tiles
        List<TileSpec> widgetSpecs = new ArrayList<>();
        List<TileSpec> appSpecs = new ArrayList<>();
        List<TileSpec> boardSpecs = new ArrayList<>();
        boolean hasExplicitMyataWidget = false;
        for (TileSpec t : tiles) {
            if (TileSpec.WIDGET.equals(t.kind) || TileSpec.APPWIDGET.equals(t.kind)) {
                widgetSpecs.add(t);
                if (TileSpec.WIDGET.equals(t.kind) && WidgetCatalog.MYATA_CHAT.equals(t.component)) {
                    hasExplicitMyataWidget = true;
                }
            } else {
                if (TileSpec.APP.equals(t.kind)) appSpecs.add(t);
                boardSpecs.add(t);
            }
        }

        if (renderedDesktopGrid) {
            // TRUE ICON-GRID DESKTOP EVERYWHERE: zero Windows Mobile tiles on Page 0!
            // 1. Compact Myata presence widget (if enabled) + any pinned MintGlitchØS/Android widgets
            if (renderedShowMyata && !hasExplicitMyataWidget) {
                content.addView(createNativeWidgetCard(WidgetCatalog.toTile(WidgetCatalog.MYATA_CHAT), false));
            }
            for (TileSpec ws : widgetSpecs) {
                View wv = createWidgetContainer(ws);
                if (wv != null) content.addView(wv);
            }

            // 2. Clean multi-column Android App Icon Grid directly on Page 0
            int gridCols = renderedColumns == 6 ? 5 : 4;
            if (!appSpecs.isEmpty()) {
                content.addView(buildDesktopIconGrid(appSpecs, gridCols));
            } else if (!apps.isEmpty()) {
                // Show installed apps in grid even if board had only system tiles previously
                List<TileSpec> fallback = new ArrayList<>();
                for (int i = 0; i < Math.min(apps.size(), 24); i++) {
                    AppEntry a = apps.get(i);
                    fallback.add(new TileSpec(TileSpec.APP, a.component, a.label, TileSpec.SMALL));
                }
                content.addView(buildDesktopIconGrid(fallback, gridCols));
            } else {
                TextView empty = text("Свайпни вверх для приложений или удерживай пустое место, чтобы добавить виджеты.", 15, MUTED);
                empty.setPadding(dp(4), dp(20), dp(4), dp(20));
                content.addView(empty);
            }
        } else {
            // SIGNATURE TILE BOARD MODE + pinned MintGlitchØS / Android widgets
            for (TileSpec ws : widgetSpecs) {
                View wv = createWidgetContainer(ws);
                if (wv != null) content.addView(wv);
            }

            TileBoard board = new TileBoard(this, renderedColumns);
            int shownTiles = 0;
            for (TileSpec tile : boardSpecs) {
                if (TileSpec.PRESENCE.equals(tile.kind) && !renderedShowMyata) continue;
                board.addTile(createTile(tile), tile);
                shownTiles++;
            }
            content.addView(board, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            if (shownTiles == 0 && widgetSpecs.isEmpty()) {
                String hint = renderedSwipeMode == ChoiceProfile.SWIPE_UP
                        ? "Свайпни снизу вверх для всех приложений или удерживай часы для меню рабочего стола."
                        : renderedSwipeMode == ChoiceProfile.SWIPE_NONE
                                ? "Свайп отключён. Удерживай часы для виджетов и настроек MintGlitchØS."
                                : "Свайпни справа налево для всех приложений или удерживай часы для виджетов.";
                TextView empty = text(hint, 15, MUTED);
                empty.setPadding(0, dp(24), 0, dp(24));
                content.addView(empty);
            }
        }

        if (renderedSwipeMode == ChoiceProfile.SWIPE_UP) {
            TextView drawerCue = text("⌃  Все приложения", 13, MUTED);
            drawerCue.setGravity(Gravity.CENTER);
            drawerCue.setPadding(dp(14), dp(16), dp(14), dp(10));
            drawerCue.setBackground(ripple(Color.TRANSPARENT, dp(16)));
            drawerCue.setOnClickListener(v -> { if (pager != null) pager.showPage(1, true); });
            LinearLayout.LayoutParams cueLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cueLp.topMargin = dp(12);
            content.addView(drawerCue, cueLp);
        }

        pager = new SwipePanel(this);
        pager.setGestureMode(renderedSwipeMode);
        pager.addView(scroll);
        pager.addView(buildAppsPage(oldQuery, renderedDesktopGrid));
        pager.setListener(p -> { if (p == 0) hideKeyboard(); });
        root.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1));
        refreshState();
        scroll.post(() -> {
            if (isDestroyed()) return;
            scroll.scrollTo(0, oldScroll);
            if (oldPage == 1 && pager != null) pager.showPage(1, false);
        });
    }

    private View buildDesktopIconGrid(List<TileSpec> appSpecs, int cols) {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = dp(6);
        grid.setLayoutParams(glp);

        LinearLayout row = null;
        int col = 0;
        for (int i = 0; i < appSpecs.size(); i++) {
            final TileSpec spec = appSpecs.get(i);
            AppEntry app = findApp(spec.component);
            if (app == null && !loadingApps) continue;

            if (col == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.bottomMargin = dp(12);
                grid.addView(row, rlp);
            }

            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(dp(4), dp(8), dp(4), dp(8));
            cell.setBackground(ripple(Color.TRANSPARENT, dp(14)));
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setOnClickListener(v -> launchApp(spec.component));
            cell.setOnLongClickListener(v -> { showDesktopAppIconMenu(spec); return true; });

            ImageView icon = new ImageView(this);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            int iconDp = cols >= 5 ? 46 : 52;
            try {
                if (app != null) setAppArt(icon, app, iconDp);
                else icon.setImageResource(R.drawable.ic_contour);
            } catch (RuntimeException e) {
                icon.setImageResource(R.drawable.ic_contour);
            }
            cell.addView(icon, new LinearLayout.LayoutParams(dp(iconDp), dp(iconDp)));

            TextView lbl = text(app != null ? app.label : spec.label, 12, TEXT);
            lbl.setGravity(Gravity.CENTER);
            lbl.setMaxLines(1);
            lbl.setEllipsize(TextUtils.TruncateAt.END);
            lbl.setPadding(dp(2), dp(6), dp(2), 0);
            cell.addView(lbl, new LinearLayout.LayoutParams(-1, -2));

            row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
            col++;
            if (col == cols) col = 0;
        }
        if (row != null && col > 0) {
            while (col < cols) {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
                col++;
            }
        }
        return grid;
    }

    private View createWidgetContainer(TileSpec spec) {
        if (TileSpec.WIDGET.equals(spec.kind)) {
            return createNativeWidgetCard(spec, true);
        }
        if (TileSpec.APPWIDGET.equals(spec.kind)) {
            return createAndroidAppWidgetCard(spec);
        }
        return null;
    }

    private View createNativeWidgetCard(final TileSpec spec, final boolean removable) {
        Binding b = new Binding(spec);
        bindings.add(b);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(ripple(WIDGET_BG, dp(16)));
        card.setPadding(dp(14), dp(12), dp(12), dp(12));
        card.setClickable(true);
        card.setFocusable(true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = dp(10);
        card.setLayoutParams(clp);
        card.setOnLongClickListener(v -> {
            if (removable) editWidgetTile(spec);
            else showDesktopMenu();
            return true;
        });
        b.card = card;

        if (WidgetCatalog.MYATA_CHAT.equals(spec.component)) {
            FrameLayout avatarBox = new FrameLayout(this);
            GradientDrawable mask = new GradientDrawable();
            mask.setCornerRadius(dp(12));
            mask.setColor(0xff1a1929);
            avatarBox.setBackground(mask);
            avatarBox.setClipToOutline(true);
            b.presence = new PresenceView(this);
            avatarBox.addView(b.presence, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(52), dp(52));
            alp.rightMargin = dp(12);
            card.addView(avatarBox, alp);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView head = text("Мята", 15, MINT);
            head.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(head);
            b.value = text("Я здесь. Нажми, чтобы написать или настроить систему…", 13, TEXT);
            b.value.setMaxLines(2);
            b.value.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(b.value);
            b.detail = text("", 11, MUTED);
            card.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
            card.setOnClickListener(v -> openAssistant(false));
        } else if (WidgetCatalog.POWER_MODE.equals(spec.component)) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView head = text("Мощность устройства", 12, MINT);
            col.addView(head);
            b.value = text("Авто Мяты", 16, TEXT);
            b.value.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(b.value);
            b.detail = text("CPU —", 12, MUTED);
            col.addView(b.detail);
            card.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView cycle = miniPill("Сменить");
            cycle.setOnClickListener(v -> {
                String cur = PerformanceGovernor.globalMode(this);
                String next = PerformancePolicy.MODE_AUTO.equals(cur) ? PerformancePolicy.PROFILE_MAX
                        : PerformancePolicy.PROFILE_MAX.equals(cur) ? PerformancePolicy.PROFILE_ECO
                        : PerformancePolicy.PROFILE_ECO.equals(cur) ? PerformancePolicy.PROFILE_BALANCED
                        : PerformancePolicy.MODE_AUTO;
                PerformanceGovernor.setGlobalMode(this, next);
                toast("Мощность: " + PerformancePolicy.modeLabelRu(next));
                refreshState();
            });
            card.addView(cycle);
            card.setOnClickListener(v -> openHomeSettings("battery"));
        } else if (WidgetCatalog.SMART_VPN.equals(spec.component)) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(text("Умный VPN и обход", 12, MINT));
            b.value = text("Выключен", 16, TEXT);
            b.value.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(b.value);
            b.detail = text("По приложениям", 12, MUTED);
            b.detail.setMaxLines(1);
            b.detail.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(b.detail);
            card.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.VERTICAL);
            btns.setGravity(Gravity.END);
            TextView toggleBtn = miniPill("Вкл/Выкл");
            toggleBtn.setOnClickListener(v -> toggleVpnFromDesktop());
            btns.addView(toggleBtn);
            TextView addLast = miniPill("+ Не грузится");
            addLast.setOnClickListener(v -> {
                String lastPkg = SmartVpnManager.lastNonHomePackage(this);
                if (lastPkg.isEmpty()) {
                    toast("Сначала открой приложение, которое не загрузилось");
                    return;
                }
                SmartVpnManager.setAppRouted(this, lastPkg, true);
                toast("«" + SmartVpnManager.appLabel(this, lastPkg) + "» добавлено в VPN");
                refreshState();
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
            blp.topMargin = dp(6);
            btns.addView(addLast, blp);
            card.addView(btns);
            card.setOnClickListener(v -> openHomeSettings("network"));
        } else if (WidgetCatalog.MEDIA_PLAYER.equals(spec.component)) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(text("Плеер", 12, MINT));
            b.value = text("Ничего не играет", 15, TEXT);
            b.value.setMaxLines(1);
            b.value.setEllipsize(TextUtils.TruncateAt.END);
            b.value.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(b.value);
            b.detail = text("Управление музыкой", 12, MUTED);
            b.detail.setMaxLines(1);
            b.detail.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(b.detail);
            card.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

            LinearLayout ctrls = new LinearLayout(this);
            ctrls.setOrientation(LinearLayout.HORIZONTAL);
            ctrls.addView(mediaCtrlBtn("⏮", "prev"));
            ctrls.addView(mediaCtrlBtn("⏯", "play"));
            ctrls.addView(mediaCtrlBtn("⏭", "next"));
            card.addView(ctrls);
        } else if (WidgetCatalog.SYS_MONITOR.equals(spec.component)) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(text("Монитор системы", 12, MINT));
            b.value = text("CPU · ОЗУ · Заряд", 15, TEXT);
            b.value.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(b.value);
            b.detail = text("", 12, MUTED);
            col.addView(b.detail);
            card.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
            card.setOnClickListener(v -> openHomeSettings("battery"));
        } else {
            // FOCUS_NOTES
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(text("Заметка и фокус", 12, MINT));
            b.value = text(store.focusNote(), 14, TEXT);
            b.value.setMaxLines(2);
            b.value.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(b.value);
            b.detail = text("Нажми, чтобы изменить заметку", 11, MUTED);
            col.addView(b.detail);
            card.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView focusBtn = miniPill("Фокус 30м");
            focusBtn.setOnClickListener(v -> {
                if (!DndControl.start(this, DndCommand.focus())) {
                    toast("Не удалось открыть режимы Android. " + DndControl.status(this));
                }
            });
            card.addView(focusBtn);
            card.setOnClickListener(v -> showEditNoteDialog());
        }
        return card;
    }

    private View createAndroidAppWidgetCard(final TileSpec spec) {
        if (appWidgetHost == null || appWidgetManager == null) return null;
        int colon = spec.component.indexOf(':');
        if (colon <= 0) return null;
        int id;
        try { id = Integer.parseInt(spec.component.substring(0, colon)); }
        catch (NumberFormatException e) { return null; }
        AppWidgetProviderInfo info = appWidgetManager.getAppWidgetInfo(id);
        if (info == null) return null;

        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(ripple(WIDGET_BG, dp(16)));
        frame.setPadding(dp(8), dp(8), dp(8), dp(8));
        frame.setClipToOutline(true);
        frame.setOnLongClickListener(v -> { editWidgetTile(spec); return true; });
        try {
            AppWidgetHostView view = appWidgetHost.createView(this, id, info);
            view.setAppWidget(id, info);
            int minH = Math.max(dp(96), Math.min(dp(260), info.minHeight));
            frame.addView(view, new FrameLayout.LayoutParams(-1, minH));
        } catch (RuntimeException e) {
            frame.addView(text("Виджет: " + spec.label, 14, MUTED));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        frame.setLayoutParams(lp);
        return frame;
    }

    private TextView miniPill(String label) {
        TextView t = text(label, 12, MINT);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), dp(7), dp(10), dp(7));
        t.setBackground(ripple(Color.rgb(24, 42, 38), dp(12)));
        return t;
    }

    private TextView mediaCtrlBtn(String glyph, final String action) {
        TextView b = text(glyph, 16, TEXT);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(10), dp(8), dp(10), dp(8));
        b.setBackground(ripple(Color.rgb(28, 36, 46), dp(12)));
        b.setOnClickListener(v -> {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("action", action);
            AgentTools.run(this, new ToolCatalog.Call("media", a, "widget"));
            main.postDelayed(this::refreshState, 300L);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(4);
        b.setLayoutParams(lp);
        return b;
    }

    private void toggleVpnFromDesktop() {
        if (SmartVpnManager.activeProfile(this) == null) {
            toast("Добавь профиль в разделе «Умный VPN»");
            openHomeSettings("network");
            return;
        }
        if (SmartVpnManager.isEnabled(this)) {
            SmartVpnManager.setEnabled(this, false);
            toast("Умный VPN выключен");
            refreshState();
            return;
        }
        Intent prep = VpnService.prepare(this);
        if (prep != null) {
            startActivityForResult(prep, REQ_PREPARE_VPN);
        } else {
            SmartVpnManager.setEnabled(this, true);
            toast("Умный VPN включён");
            refreshState();
        }
    }

    private void showEditNoteDialog() {
        final EditText input = new EditText(this);
        input.setText(store.focusNote());
        input.setTextColor(TEXT);
        input.setHint("Заметка на рабочий стол…");
        input.setHintTextColor(MUTED);
        LinearLayout pad = new LinearLayout(this);
        pad.setPadding(dp(18), dp(8), dp(18), dp(4));
        pad.addView(input, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle("Быстрая заметка")
                .setView(pad)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, w) -> {
                    store.setFocusNote(input.getText().toString());
                    refreshState();
                }).show();
    }

    private void showDesktopMenu() {
        boolean gridNow = ChoiceProfile.isDesktopIconGrid(this);
        String[] items = {
            "+ Добавить виджет (MintGlitchØS / Android)",
            gridNow ? "Переключить рабочий стол на Плитки" : "Переключить рабочий стол на Сетку иконок везде",
            "Открыть Мяту (полный экран)",
            "Настройки рабочего стола"
        };
        new AlertDialog.Builder(this).setTitle("Рабочий стол MintGlitchØS")
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        showAddWidgetDialog();
                    } else if (which == 1) {
                        ChoiceProfile.set(this, ChoiceProfile.CAT_DESKTOP,
                                gridNow ? ChoiceProfile.QUALITY : ChoiceProfile.FAMILIAR);
                        renderHome();
                    } else if (which == 2) {
                        openAssistant(false);
                    } else {
                        openHomeSettings("desktop");
                    }
                }).setNegativeButton("Закрыть", null).show();
    }

    private void showAddWidgetDialog() {
        final List<WidgetCatalog.Entry> catalog = WidgetCatalog.all();
        String[] items = new String[catalog.size() + 1];
        for (int i = 0; i < catalog.size(); i++) {
            WidgetCatalog.Entry e = catalog.get(i);
            items[i] = e.title + " — " + e.subtitle;
        }
        items[catalog.size()] = "Виджеты установленных приложений Android…";
        new AlertDialog.Builder(this).setTitle("Добавить виджет на рабочий стол")
                .setItems(items, (d, which) -> {
                    if (which < catalog.size()) {
                        TileSpec spec = WidgetCatalog.toTile(catalog.get(which).slug);
                        if (spec != null) addTile(spec);
                    } else {
                        showAndroidAppWidgetPicker();
                    }
                }).setNegativeButton("Отмена", null).show();
    }

    private void showAndroidAppWidgetPicker() {
        if (appWidgetManager == null || appWidgetHost == null) {
            toast("Системные виджеты недоступны");
            return;
        }
        final List<AppWidgetProviderInfo> providers = appWidgetManager.getInstalledProviders();
        if (providers == null || providers.isEmpty()) {
            toast("Нет установленных виджетов приложений");
            return;
        }
        PackageManager pm = getPackageManager();
        String[] names = new String[providers.size()];
        for (int i = 0; i < providers.size(); i++) {
            AppWidgetProviderInfo p = providers.get(i);
            String appName = p.provider.getPackageName();
            try { appName = pm.getApplicationLabel(pm.getApplicationInfo(appName, 0)).toString(); }
            catch (PackageManager.NameNotFoundException ignored) { }
            names[i] = appName + " · " + p.loadLabel(pm);
        }
        new AlertDialog.Builder(this).setTitle("Виджеты приложений Android")
                .setItems(names, (d, which) -> {
                    AppWidgetProviderInfo chosen = providers.get(which);
                    int id = appWidgetHost.allocateAppWidgetId();
                    String lbl = names[which];
                    boolean bound = appWidgetManager.bindAppWidgetIdIfAllowed(id, chosen.provider);
                    if (bound) {
                        addTile(new TileSpec(TileSpec.APPWIDGET, id + ":" + chosen.provider.flattenToShortString(), lbl, TileSpec.WIDE));
                    } else {
                        pendingWidgetId = id;
                        pendingWidgetLabel = lbl;
                        Intent bind = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, chosen.provider);
                        startActivityForResult(bind, REQ_BIND_APPWIDGET);
                    }
                }).setNegativeButton("Отмена", null).show();
    }

    private void editWidgetTile(final TileSpec spec) {
        new AlertDialog.Builder(this).setTitle(spec.label.isEmpty() ? "Виджет" : spec.label)
                .setItems(new String[]{"Убрать виджет с рабочего стола", "+ Добавить другой виджет"}, (d, which) -> {
                    if (which == 0) {
                        if (TileSpec.APPWIDGET.equals(spec.kind) && appWidgetHost != null) {
                            int c = spec.component.indexOf(':');
                            if (c > 0) {
                                try { appWidgetHost.deleteAppWidgetId(Integer.parseInt(spec.component.substring(0, c))); }
                                catch (NumberFormatException ignored) { }
                            }
                        }
                        for (int i = tiles.size() - 1; i >= 0; i--) {
                            if (tiles.get(i).key().equals(spec.key())) tiles.remove(i);
                        }
                        commitLayout();
                        toast("Виджет убран");
                    } else {
                        showAddWidgetDialog();
                    }
                }).setNegativeButton("Закрыть", null).show();
    }

    private void showDesktopAppIconMenu(final TileSpec spec) {
        final ComponentName comp = ComponentName.unflattenFromString(spec.component);
        final String pkg = comp == null ? "" : comp.getPackageName();
        int idx = -1;
        for (int i = 0; i < tiles.size(); i++) if (tiles.get(i).key().equals(spec.key())) { idx = i; break; }
        final int selected = idx;

        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (selected >= 0) {
            labels.add("Убрать с главного экрана");
            actions.add(() -> { tiles.remove(selected); commitLayout(); });
        }
        if (!pkg.isEmpty()) {
            boolean inVpn = SmartVpnManager.allowedApps(this).contains(pkg);
            labels.add(inVpn ? "Убрать из списка VPN" : "Пустить через VPN (если не открывается)");
            actions.add(() -> {
                SmartVpnManager.setAppRouted(this, pkg, !inVpn);
                toast(!inVpn ? "Добавлено в список VPN" : "Убрано из списка VPN");
            });
            labels.add("Мощность в приложении (Авто / Макс / Эко)…");
            actions.add(() -> showAppPowerOverrideDialog(pkg, spec.label));
            if (canUninstall(pkg)) {
                labels.add("Удалить приложение");
                actions.add(() -> requestUninstall(pkg));
            }
            labels.add("О приложении");
            actions.add(() -> safeStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg))));
        }
        new AlertDialog.Builder(this).setTitle(spec.label)
                .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
                .setNegativeButton("Закрыть", null).show();
    }

    private void showAppPowerOverrideDialog(final String pkg, String title) {
        String cur = PerformanceGovernor.appOverride(this, pkg);
        String[] opts = { "Авто Мяты", "Максимум (Игры · 2.80 ГГц)", "Стандарт", "Эко-мощность (1.54 ГГц)" };
        String[] vals = { "", PerformancePolicy.PROFILE_MAX, PerformancePolicy.PROFILE_BALANCED, PerformancePolicy.PROFILE_ECO };
        int idx = 0;
        for (int i = 1; i < vals.length; i++) if (vals[i].equals(cur)) idx = i;
        new AlertDialog.Builder(this).setTitle("Мощность · " + title)
                .setSingleChoiceItems(opts, idx, (d, which) -> {
                    PerformanceGovernor.setAppOverride(this, pkg, vals[which]);
                    toast("Мощность для «" + title + "»: " + opts[which]);
                    d.dismiss();
                }).setNegativeButton("Отмена", null).show();
    }

    private void setAppArt(ImageView icon, AppEntry app, int iconDp) {
        if (app == null) {
            icon.setImageResource(R.drawable.ic_contour);
            return;
        }
        int res = renderedIcons == IconStylizer.STYLE_CONTOUR
                ? IconStylizer.contourResource(app.component) : 0;
        if (res != 0) {
            icon.setImageResource(res);
        } else {
            // Keep unfamiliar clients recognisable, including third-party replacements.
            icon.setImageDrawable(IconStylizer.stylize(this,
                    app.info.loadIcon(getPackageManager()), dp(iconDp)));
        }
    }

    private View createTile(TileSpec spec) {
        Binding binding = new Binding(spec); bindings.add(binding);
        boolean small = spec.rows() == 1;
        boolean strip = spec.span == TileSpec.STRIP;
        FrameLayout card = new FrameLayout(this);
        int surface = TileSpec.BATTERY.equals(spec.kind) ? 0xff122321
                : TileSpec.APP.equals(spec.kind) && spec.rows() > 1 ? 0xff102121 : 0xff101a1b;
        boolean contour = renderedIcons == IconStylizer.STYLE_CONTOUR;
        int slot = contour && TileSpec.APP.equals(spec.kind) ? TileSpec.contourSlot(spec.component) : -1;
        boolean accent = slot == 0 || slot == 1;
        if (contour) surface = accent ? 0xff102421 : 0xff151b20;
        card.setBackground(ripple(surface, dp(4), !contour));
        card.setClipToOutline(true);
        card.setFocusable(true); card.setClickable(true);
        card.setOnLongClickListener(v -> { editTile(spec); return true; });
        card.setContentDescription(title(spec)); binding.card = card;
        if (TileSpec.PRESENCE.equals(spec.kind)) {
            binding.presence = new PresenceView(this);
            card.addView(binding.presence, new FrameLayout.LayoutParams(-1,-1));
            LinearLayout words = new LinearLayout(this);
            words.setOrientation(LinearLayout.VERTICAL);
            words.setPadding(dp(small ? 4 : 11), dp(small ? 5 : 21), dp(small ? 4 : 10), dp(small ? 4 : 10));
            words.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.TRANSPARENT, 0xba060e10, 0xf8060e10}));
            TextView name = text("Мята", small ? 11 : 15, 0xff92ffce);
            name.setTypeface(displayFace);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setShadowLayer(dp(3), 0, dp(1), Color.BLACK);
            words.addView(name, new LinearLayout.LayoutParams(-1,-2));
            binding.value = text("", 13, Color.WHITE);
            binding.detail = text("",12,MUTED);
            binding.value.setMaxLines(renderedColumns == 6 ? 2 : 3);
            binding.value.setEllipsize(TextUtils.TruncateAt.END);
            binding.value.setShadowLayer(dp(3), 0, dp(1), Color.BLACK);
            words.addView(binding.value, new LinearLayout.LayoutParams(-1,-2));
            card.addView(words, new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
            card.setContentDescription("Мята. Открыть диалог");
            card.setOnClickListener(v -> openAssistant(false));
        } else if (TileSpec.APP.equals(spec.kind)) {
            AppEntry app = findApp(spec.component);
            ImageView icon = new ImageView(this);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            try {
                setAppArt(icon, app, small ? 42 : 66);
                // Only recolour our own line drawings. Keep third-party artwork intact.
                if (app != null && slot >= 0 && !accent && IconStylizer.contourResource(app.component) != 0) {
                    icon.setImageTintList(ColorStateList.valueOf(BOARD_LINE));
                }
            } catch (RuntimeException e) { icon.setImageResource(R.drawable.ic_contour); }
            LinearLayout content = new LinearLayout(this);
            content.setOrientation(strip ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            content.setGravity(Gravity.CENTER);
            int pad = strip ? 10 : small ? 3 : 8;
            content.setPadding(dp(pad),dp(3),dp(pad),dp(small ? 5 : 10));
            FrameLayout iconArea = new FrameLayout(this);
            iconArea.addView(icon, new FrameLayout.LayoutParams(dp(32),dp(32),Gravity.CENTER));
            iconArea.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                int edge = Math.min(right-left, bottom-top);
                int maxSize = strip ? 42 : small ? 36 : spec.span == TileSpec.LARGE ? 138 : 70;
                int size = Math.max(1, Math.min(edge - dp(2), dp(maxSize)));
                ViewGroup.LayoutParams params = icon.getLayoutParams();
                if (params.width != size || params.height != size) {
                    params.width = size; params.height = size;
                    icon.setLayoutParams(params);
                }
            });
            content.addView(iconArea, strip
                    ? new LinearLayout.LayoutParams(dp(renderedColumns == 6 ? 32 : 46),-1)
                    : new LinearLayout.LayoutParams(-1,0,1));
            String label = app == null ? spec.label : app.label;
            if (TextUtils.isEmpty(label)) label = spec.component;
            card.setContentDescription(label);
            binding.value = text(label, small ? 13 : 16, TEXT);
            binding.value.setTypeface(displayFace);
            binding.value.setMaxLines(small && !strip ? 1 : 2);
            binding.value.setGravity(strip ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER);
            binding.value.setEllipsize(TextUtils.TruncateAt.END);
            binding.value.setIncludeFontPadding(false);
            binding.value.setPadding(strip ? dp(7) : 0,0,0,0);
            binding.value.setAutoSizeTextTypeUniformWithConfiguration(10,strip ? 14 : small ? 13 : 16,
                    1,TypedValue.COMPLEX_UNIT_SP);
            content.addView(binding.value,strip ? new LinearLayout.LayoutParams(0,-1,1)
                    : new LinearLayout.LayoutParams(-1,dp(small ? 19 : 43)));
            card.addView(content,new FrameLayout.LayoutParams(-1,-1));
            binding.detail=text("",12,MUTED);
            card.setOnClickListener(v -> launchApp(spec.component));
        } else if (TileSpec.STORAGE.equals(spec.kind)) {
            addStorageReadout(card, binding, small, contour);
            card.setOnClickListener(v -> openSystemTile(spec.kind));
        } else {
            LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);
            content.setGravity(Gravity.CENTER_VERTICAL);content.setPadding(dp(small?7:12),dp(6),dp(small?7:12),dp(6));
            String heading = TileSpec.ALARM.equals(spec.kind) ? "Будильник"
                    : TileSpec.NETWORK.equals(spec.kind) ? "Связь" : title(spec);
            TextView title=text(heading,small?11:12,MUTED);title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);
            content.addView(title,new LinearLayout.LayoutParams(-1,-2));
            binding.value=text("—",small?17:28,TileSpec.BATTERY.equals(spec.kind) && !contour ? MINT : TEXT);
            binding.value.setTypeface(displayFace);
            binding.value.setMaxLines(1);
            binding.value.setEllipsize(TextUtils.TruncateAt.END);
            binding.value.setAutoSizeTextTypeUniformWithConfiguration(small?10:15,strip?25:small?18:40,1,TypedValue.COMPLEX_UNIT_SP);
            content.addView(binding.value,new LinearLayout.LayoutParams(-1,0,1));
            binding.detail=text("",12,MUTED);binding.detail.setMaxLines(2);binding.detail.setEllipsize(TextUtils.TruncateAt.END);
            if(!small)content.addView(binding.detail);
            if(TileSpec.BATTERY.equals(spec.kind)) {
                binding.progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
                binding.progress.setMax(100);binding.progress.setProgressTintList(ColorStateList.valueOf(contour ? BOARD_LINE : MINT));
                if(!small){LinearLayout.LayoutParams bar=new LinearLayout.LayoutParams(-1,dp(3));bar.topMargin=dp(8);content.addView(binding.progress,bar);}
            }
            card.addView(content,new FrameLayout.LayoutParams(-1,-1));
            card.setOnClickListener(v -> openSystemTile(spec.kind));
        }
        return card;
    }

    private void addStorageReadout(FrameLayout card, Binding binding, boolean small, boolean contour) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        // Keep a single focus target with the full spoken amount, even on a 1x1 tile.
        content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        int pad = dp(small ? (renderedColumns == 6 ? 3 : 6) : 11);
        content.setPadding(pad, pad, pad, pad);
        TextView heading = text(small ? "Память" : "Память · занято", 12, MUTED);
        binding.value = text("—", 18, TEXT);
        binding.value.setTypeface(displayFace);
        binding.detail = text("", 12, MUTED);
        storageRow(content, heading, small ? 11 : 13, 3);
        storageRow(content, binding.value, small ? 18 : 34, 5);
        storageRow(content, binding.detail, small ? 11 : 14, 3);
        binding.progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        binding.progress.setIndeterminate(false);
        binding.progress.setMax(1000);
        binding.progress.setProgressTintList(ColorStateList.valueOf(contour ? BOARD_LINE : MINT));
        binding.progress.setProgressBackgroundTintList(ColorStateList.valueOf(0xff3d494f));
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(-1, dp(small ? 3 : 4));
        bar.topMargin = dp(small ? 2 : 6);
        content.addView(binding.progress, bar);
        card.addView(content, new FrameLayout.LayoutParams(-1,-1));
    }

    private void storageRow(LinearLayout content, TextView row, int maxSp, int weight) {
        row.setIncludeFontPadding(false);
        row.setMaxLines(1);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setEllipsize(TextUtils.TruncateAt.END);
        // The narrowest six-column cell is 45 dp. Fit the actual typeface to
        // each row, keeping the bar outside the weighted text layout.
        int maxPx = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, maxSp,
                getResources().getDisplayMetrics()));
        row.setAutoSizeTextTypeUniformWithConfiguration(dp(8), Math.max(dp(9), maxPx), 1,
                TypedValue.COMPLEX_UNIT_PX);
        content.addView(row, new LinearLayout.LayoutParams(-1, 0, weight));
    }

    private static final class StorageReading {
        final String amount, limit, spoken;
        final int progress;

        StorageReading(Context context, long total, long free) {
            long used = total - free;
            amount = Formatter.formatShortFileSize(context, used);
            String capacity = Formatter.formatShortFileSize(context, total);
            // Use one unit for the common "46 ГБ / из 128" case.
            long gb = 1_000_000_000L;
            limit = "из " + (total % gb == 0 && total <= 900 * gb && used >= gb
                    ? Long.toString(total / gb) : capacity);
            spoken = "Память. Занято " + amount + " из " + capacity;
            progress = (int) Math.round(1000.0 * used / total);
        }
    }

    private StorageReading readStorage() {
        // Same user-visible capacity and reclaimable-space policy as Android Settings.
        try {
            StorageStatsManager stats = getSystemService(StorageStatsManager.class);
            if (stats == null) return null;
            long total = stats.getTotalBytes(StorageManager.UUID_DEFAULT);
            long free = stats.getFreeBytes(StorageManager.UUID_DEFAULT);
            if (total <= 0 || free < 0 || free > total) return null;
            return new StorageReading(this, total, free);
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private void requestStorageReading() {
        if (!resumed || loadingStorage || SystemClock.elapsedRealtime() < nextStorageRead) return;
        loadingStorage = true;
        worker.execute(() -> {
            StorageReading latest = readStorage();
            main.post(() -> {
                if (isDestroyed()) return;
                loadingStorage = false;
                storage = latest;
                nextStorageRead = SystemClock.elapsedRealtime() + (latest == null ? 15_000L : 60_000L);
                if (!resumed) return;
                // The board may have been recreated while the read was pending.
                for (Binding b : bindings) {
                    if (TileSpec.STORAGE.equals(b.spec.kind)) updateStorageReadout(b);
                }
            });
        });
    }

    private void updateStorageReadout(Binding b) {
        String state = storage == null ? "Память. Нет данных" : storage.spoken;
        b.progress.setProgress(storage == null ? 0 : storage.progress);
        if (TextUtils.equals(b.card.getContentDescription(), state)) return;
        b.value.setText(storage == null ? "—" : storage.amount);
        b.detail.setText(storage == null ? "" : storage.limit);
        b.progress.setVisibility(storage == null ? View.INVISIBLE : View.VISIBLE);
        b.card.setContentDescription(state);
    }

    private void refreshState() {
        if (clock == null || prefs == null) return;
        Date now = new Date();
        clock.setText(DateFormat.getTimeFormat(this).format(now));
        clock.setContentDescription(clock.getText() + ". Открыть будильники");
        date.setText(new SimpleDateFormat("EEEE\nd MMMM", Locale.getDefault()).format(now));
        boolean quiet = prefs.getBoolean(QuietTile.QUIET, false);
        PowerManager power = getSystemService(PowerManager.class);
        boolean savingPower = power != null && power.isPowerSaveMode();
        PresenceMode mode = resumed ? AssistantPresence.observe(this, batteryPercent, charging, savingPower)
                : AssistantPresence.read(this);
        if (resumed) {
            AssistantPresence.observeBatteryCue(this, batteryPercent, charging);
            CareReceiver.evaluateForeground(this, batteryPercent, charging);
        }
        boolean glitches = ChoiceProfile.glitchesAllowed(this);
        String presenceCaption = AssistantPresence.tileCaption(this, mode, batteryPercent, charging, quiet);
        if (presenceCaption.isEmpty() && !mode.isAway()) presenceCaption = CareReceiver.activeTileHint(this);
        boolean economical = savingPower || (batteryPercent >= 0 && batteryPercent <= 20 && !charging);
        boolean animate = resumed && !quiet && !economical && ValueAnimator.areAnimatorsEnabled();
        if (resumed) SystemGlitchService.sync(this);
        boolean useLocalGlitch = !SystemGlitchService.isActiveSystemWide(this) || !ChoiceProfile.glitchSystemWide(this);
        if (glitchOverlay != null) glitchOverlay.setActive(useLocalGlitch && animate && glitches && !mode.isAway());
        AlarmManager.AlarmClockInfo next = alarmManager == null ? null : alarmManager.getNextAlarmClock();
        String[] network = networkState();
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        long lastTalk = prefs.getLong(AssistantPresence.KEY_LAST_INTERACTION, 0L);
        boolean freshReturn = lastTalk > 0L && (System.currentTimeMillis() - lastTalk) < 120000L;

        for (Binding binding : bindings) {
            switch (binding.spec.kind) {
                case TileSpec.PRESENCE:
                    binding.presence.setTileMood(CharacterMood.chooseTileMood(hour, batteryPercent, charging, System.currentTimeMillis(), freshReturn));
                    binding.presence.setAway(mode.isAway());
                    binding.presence.setGlitchesEnabled(glitches);
                    binding.presence.setMoving(animate);
                    binding.value.setText(presenceCaption);
                    binding.value.setVisibility(binding.spec.span == TileSpec.SMALL
                            || presenceCaption.isEmpty() ? View.GONE : View.VISIBLE);
                    binding.card.setContentDescription(mode.isAway() ? "Мята. Сидит в углу спиной. Открыть диалог"
                            : !presenceCaption.isEmpty() ? "Мята. " + presenceCaption + ". Открыть диалог"
                            : "Мята. Открыть диалог");
                    binding.detail.setText("Открыть диалог");
                    break;
                case TileSpec.WIDGET:
                    refreshWidgetBinding(binding, mode, presenceCaption, glitches, animate, hour, freshReturn);
                    break;
                case TileSpec.BATTERY:
                    binding.value.setText(batteryPercent < 0 ? "—" : batteryPercent + "%");
                    binding.detail.setText(batteryPercent < 0 ? "Нет данных" : charging ? "На зарядке" : "От батареи");
                    if (binding.progress != null) binding.progress.setProgress(Math.max(0, batteryPercent));
                    break;
                case TileSpec.ALARM:
                    binding.value.setText(next == null ? "Нет" : DateFormat.getTimeFormat(this).format(new Date(next.getTriggerTime())));
                    binding.detail.setText(next == null ? "Будильник не задан" : new SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(new Date(next.getTriggerTime())));
                    break;
                case TileSpec.STORAGE:
                    updateStorageReadout(binding);
                    requestStorageReading();
                    break;
                case TileSpec.NETWORK:
                    binding.value.setText(network[0]);
                    binding.detail.setText(network[1]);
                    break;
                case TileSpec.APP:
                    AppEntry app = findApp(binding.spec.component);
                    binding.detail.setText(app != null ? "Открыть" : loadingApps ? "Проверка приложения…" : "Недоступно · удерживай");
                    break;
                default: break;
            }
        }
    }

    private void refreshWidgetBinding(Binding b, PresenceMode mode, String caption,
            boolean glitches, boolean animate, int hour, boolean freshReturn) {
        String slug = b.spec.component;
        if (WidgetCatalog.MYATA_CHAT.equals(slug)) {
            if (b.presence != null) {
                b.presence.setTileMood(CharacterMood.chooseTileMood(hour, batteryPercent, charging, System.currentTimeMillis(), freshReturn));
                b.presence.setAway(mode.isAway());
                b.presence.setGlitchesEnabled(glitches);
                b.presence.setMoving(animate);
            }
            b.value.setText(!caption.isEmpty() ? caption : "Напиши мне — изменю настройки или помогу с телефоном");
        } else if (WidgetCatalog.POWER_MODE.equals(slug)) {
            b.value.setText(PerformancePolicy.modeLabelRu(PerformanceGovernor.globalMode(this)));
            b.detail.setText("CPU: " + PerformanceGovernor.readHardwareClockSummary());
        } else if (WidgetCatalog.SMART_VPN.equals(slug)) {
            VpnPolicy.Profile prof = SmartVpnManager.activeProfile(this);
            boolean on = GlitchVpnService.isRunning() || SmartVpnManager.isEnabled(this);
            b.value.setText(prof == null ? "Профиль не задан" : (on ? "VPN Активен · " + prof.name : "VPN Выключен · " + prof.name));
            int routed = SmartVpnManager.allowedApps(this).size();
            int failed = SmartVpnManager.failedSuggestedApps(this).size();
            b.detail.setText("Приложений: " + routed + (failed > 0 ? " · не открылись: " + failed : ""));
        } else if (WidgetCatalog.MEDIA_PLAYER.equals(slug)) {
            String[] media = readNowPlaying();
            b.value.setText(media[0]);
            b.detail.setText(media[1]);
        } else if (WidgetCatalog.SYS_MONITOR.equals(slug)) {
            long freeStorage = -1;
            try {
                freeStorage = new StatFs(Environment.getDataDirectory().getAbsolutePath()).getAvailableBytes();
            } catch (IllegalArgumentException | SecurityException ignored) { }
            ActivityManager am = getSystemService(ActivityManager.class);
            String ram = "—";
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                long used = Math.max(0L, mi.totalMem - mi.availMem);
                ram = Formatter.formatShortFileSize(this, used) + " / " + Formatter.formatShortFileSize(this, mi.totalMem);
            }
            String temp = batteryTempDeciC > 0 ? String.format(Locale.US, "%.1f°C", batteryTempDeciC / 10.0) : "—";
            b.value.setText("CPU " + PerformanceGovernor.readBigClockShort() + " · " + (batteryPercent < 0 ? "—" : batteryPercent + "%"));
            b.detail.setText("ОЗУ: " + ram + " · " + temp + (freeStorage > 0 ? " · Свободно " + Formatter.formatShortFileSize(this, freeStorage) : ""));
        } else if (WidgetCatalog.FOCUS_NOTES.equals(slug)) {
            String note = store.focusNote();
            b.value.setText(note.isEmpty() ? "Нажми, чтобы добавить заметку" : note);
        }
    }

    private String[] readNowPlaying() {
        try {
            MediaSessionManager msm = getSystemService(MediaSessionManager.class);
            if (msm != null) {
                List<MediaController> list = msm.getActiveSessions(new ComponentName(this, CareListener.class));
                if (list != null && !list.isEmpty()) {
                    MediaController best = list.get(0);
                    for (MediaController mc : list) {
                        PlaybackState ps = mc.getPlaybackState();
                        if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) { best = mc; break; }
                    }
                    MediaMetadata md = best.getMetadata();
                    if (md != null) {
                        String title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                        String artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                        if (title != null && !title.isEmpty()) {
                            return new String[]{ title, (artist != null && !artist.isEmpty()) ? artist : best.getPackageName() };
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) { }
        return new String[]{ "Ничего не играет", "Нажми ⏯ для запуска плеера" };
    }

    private void readBattery(Intent intent) {
        batteryPercent = AssistantPresence.percent(intent);
        charging = AssistantPresence.plugged(intent);
        batteryTempDeciC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
    }

    private String[] networkState() {
        try {
            Network network = connectivity == null ? null : connectivity.getActiveNetwork();
            NetworkCapabilities caps = network == null ? null : connectivity.getNetworkCapabilities(network);
            if (caps == null) return new String[]{"Нет сети", "Открыть подключения"};
            String type = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? "VPN"
                    : caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi"
                    : caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "Мобильная"
                    : caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "Ethernet" : "Сеть";
            String status = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) ? "Нужен вход в сеть"
                    : caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? "Интернет доступен" : "Интернет не подтверждён";
            return new String[]{type, status};
        } catch (SecurityException e) { return new String[]{"—", "Нет доступа к состоянию"}; }
    }

    private void openSystemTile(String kind) {
        switch (kind) {
            case TileSpec.BATTERY: safeStart(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY)); break;
            case TileSpec.ALARM: openAlarms(); break;
            case TileSpec.STORAGE: safeStart(new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)); break;
            case TileSpec.NETWORK: safeStart(new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)); break;
            default: break;
        }
    }

    private void openAlarms() {
        if (!SystemAlarms.open(this)) toast("На телефоне не удалось открыть будильники.");
    }

    private void safeStart(Intent intent) {
        try { startActivity(intent); }
        catch (ActivityNotFoundException | SecurityException e) { toast("Этот экран недоступен в установленной системе"); }
    }

    private void stopAnimation() {
        for (Binding binding : bindings) if (binding.presence != null) binding.presence.setMoving(false);
        if (glitchOverlay != null) glitchOverlay.setActive(false);
    }

    private void loadApps() {
        if (loadingApps) return;
        loadingApps = true;
        worker.execute(() -> {
            List<AppEntry> found = new ArrayList<>();
            boolean success = false;
            try {
                Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> list = getPackageManager().queryIntentActivities(intent, PackageManager.MATCH_ALL);
                Set<String> seen = new HashSet<>();
                String ownPkg = getPackageName();
                for (ResolveInfo info : list) {
                    if (info.activityInfo == null || !info.activityInfo.exported || !info.activityInfo.enabled
                            || !info.activityInfo.applicationInfo.enabled) continue;
                    String label = info.loadLabel(getPackageManager()).toString();
                    if (AppListFilter.shouldHideFromLauncher(ownPkg, info.activityInfo.packageName,
                            info.activityInfo.name, label)) {
                        continue;
                    }
                    ComponentName component = new ComponentName(info.activityInfo.packageName, info.activityInfo.name);
                    String flat = component.flattenToString();
                    if (seen.add(flat)) found.add(new AppEntry(label, flat, info));
                }
                Collator collator = Collator.getInstance();
                Collections.sort(found, (a, b) -> collator.compare(a.label, b.label));
                success = true;
            } catch (RuntimeException ignored) { }
            final boolean scanSucceeded = success;
            main.post(() -> {
                if (isDestroyed()) return;
                loadingApps = false;
                apps.clear();
                apps.addAll(found);
                if (scanSucceeded && !found.isEmpty()) {
                    boolean autoAdd = ChoiceProfile.autoAddNewApps(HomeActivity.this);
                    boolean firstBoard = !store.hasLayout() && autoAdd
                            && !ChoiceProfile.isDesktopIconGrid(HomeActivity.this);
                    List<TileSpec> installed = new ArrayList<>();
                    boolean[] placed = new boolean[8];
                    for (AppEntry app : apps) {
                        int slot = firstBoard ? TileSpec.contourSlot(app.component) : -1;
                        int span = slot >= 0 && !placed[slot] ? TileSpec.firstSize(slot) : TileSpec.SMALL;
                        if (slot >= 0) placed[slot] = true;
                        installed.add(new TileSpec(TileSpec.APP, app.component, app.label, span));
                    }
                    if (firstBoard) {
                        Collections.sort(installed, (a, b) -> {
                            int x = TileSpec.contourSlot(a.component), y = TileSpec.contourSlot(b.component);
                            return Integer.compare(x < 0 ? 8 : x, y < 0 ? 8 : y);
                        });
                    }
                    tiles = store.syncApps(installed, autoAdd);
                }
                renderHome();
            });
        });
    }

    private AppEntry findApp(String component) { for (AppEntry app : apps) if (app.component.equals(component)) return app; return null; }

    private void launchApp(String flat) {
        ComponentName component = ComponentName.unflattenFromString(flat);
        if (component == null || findApp(flat) == null) { toast("Приложение недоступно. Удерживай иконку, чтобы убрать её"); return; }
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        safeStart(intent);
    }

    private View buildAppsPage(String initialQuery, boolean gridMode) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(BG);
        page.setPadding(dp(14), dp(8), dp(14), dp(8));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, dp(4), 0, dp(10));
        TextView back = text(renderedSwipeMode == ChoiceProfile.SWIPE_UP ? "⌄" : "←", 22, MINT);
        back.setPadding(dp(4), dp(4), dp(12), dp(4));
        back.setOnClickListener(v -> { hideKeyboard(); if (pager != null) pager.showPage(0, true); });
        header.addView(back);
        TextView heading = text("Все приложения", 20, TEXT);
        heading.setOnClickListener(v -> { hideKeyboard(); if (pager != null) pager.showPage(0, true); });
        header.addView(heading, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        page.addView(header);

        appSearch = new EditText(this);
        appSearch.setSingleLine(true);
        appSearch.setHint("Найти приложение");
        appSearch.setTextColor(TEXT);
        appSearch.setHintTextColor(MUTED);
        appSearch.setBackground(ripple(SURFACE, dp(14)));
        appSearch.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (initialQuery != null && !initialQuery.isEmpty()) appSearch.setText(initialQuery);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        searchLp.bottomMargin = dp(8);
        page.addView(appSearch, searchLp);

        appsAdapter = new AppAdapter(new ArrayList<>(apps), gridMode);
        if (initialQuery != null && !initialQuery.isEmpty()) appsAdapter.filter(initialQuery);

        AbsListView list;
        if (gridMode) {
            GridView grid = new GridView(this);
            grid.setNumColumns(renderedColumns == 6 ? 5 : 4);
            grid.setHorizontalSpacing(dp(6));
            grid.setVerticalSpacing(dp(10));
            grid.setVerticalScrollBarEnabled(false);
            grid.setAdapter(appsAdapter);
            list = grid;
        } else {
            ListView lv = new ListView(this);
            lv.setDivider(null);
            lv.setVerticalScrollBarEnabled(false);
            lv.setAdapter(appsAdapter);
            list = lv;
        }
        page.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        TextView empty = text(loadingApps && apps.isEmpty() ? "Загружаю приложения…"
                : apps.isEmpty() ? "Нет доступных приложений" : "Ничего не найдено", 15, MUTED);
        empty.setPadding(dp(8), dp(24), dp(8), dp(24));
        page.addView(empty);
        list.setEmptyView(empty);

        list.setOnItemClickListener((parent, view, position, id) -> {
            hideKeyboard();
            launchApp(appsAdapter.filtered.get(position).component);
            if (pager != null) pager.showPage(0, false);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            showAppMenu(appsAdapter.filtered.get(position));
            return true;
        });
        appSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { appsAdapter.filter(s.toString()); }
            @Override public void afterTextChanged(Editable editable) { }
        });
        return page;
    }

    private void openHomeSettings(String section) {
        safeStart(HomeSettingsActivity.page(this, section));
    }

    private void hideKeyboard() {
        if (appSearch != null) appSearch.clearFocus();
        android.view.inputmethod.InputMethodManager imm = getSystemService(android.view.inputmethod.InputMethodManager.class);
        View focus = getCurrentFocus();
        if (imm != null && focus != null) imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
    }

    private static String layoutSig(List<TileSpec> list) {
        StringBuilder sb = new StringBuilder();
        for (TileSpec t : list) sb.append(t.key()).append(':').append(t.span).append(';');
        return sb.toString();
    }

    private boolean hasTile(String key) { for (TileSpec tile : tiles) if (tile.key().equals(key)) return true; return false; }

    private void addTile(TileSpec tile) {
        if (hasTile(tile.key())) { toast("Уже добавлено на главный экран"); return; }
        if (tiles.size() >= HomeStore.MAX_TILES) { toast("Достигнут предел количества элементов"); return; }
        tiles.add(tile);
        commitLayout();
        toast("Добавлено на главный экран");
    }

    private void editTile(TileSpec spec) {
        int index = -1;
        for (int i = 0; i < tiles.size(); i++) if (tiles.get(i).key().equals(spec.key())) { index = i; break; }
        if (index < 0) return;
        final int selected = index;
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        String[] sizes = {"Маленькая · 1 × 1", "Средняя · 2 × 2", "Широкая · 4 × 2",
                "Большая · 4 × 4", "Горизонтальная · 2 × 1"};
        for (int size : new int[]{TileSpec.SMALL, TileSpec.STRIP, TileSpec.MEDIUM, TileSpec.WIDE, TileSpec.LARGE}) {
            if (size == TileSpec.STRIP && !spec.supportsStrip()) continue;
            final int chosen = size;
            if (size != spec.span) {
                labels.add(sizes[size - 1]);
                actions.add(() -> { tiles.set(selected, new TileSpec(spec.kind, spec.component, spec.label, chosen)); commitLayout(); });
            }
        }
        if (selected > 0) { labels.add("Раньше в порядке"); actions.add(() -> { Collections.swap(tiles, selected, selected - 1); commitLayout(); }); }
        if (selected < tiles.size() - 1) { labels.add("Позже в порядке"); actions.add(() -> { Collections.swap(tiles, selected, selected + 1); commitLayout(); }); }
        labels.add("+ Добавить виджет");
        actions.add(this::showAddWidgetDialog);
        labels.add("Убрать с главного экрана");
        actions.add(() -> { tiles.remove(selected); commitLayout(); });
        if (TileSpec.APP.equals(spec.kind)) {
            ComponentName appComp = ComponentName.unflattenFromString(spec.component);
            if (appComp != null) {
                final String pkg = appComp.getPackageName();
                boolean inVpn = SmartVpnManager.allowedApps(this).contains(pkg);
                labels.add(inVpn ? "Убрать из списка VPN" : "Пустить через VPN");
                actions.add(() -> { SmartVpnManager.setAppRouted(this, pkg, !inVpn); toast(!inVpn ? "Добавлено в VPN" : "Убрано из VPN"); });
                labels.add("Мощность в приложении…");
                actions.add(() -> showAppPowerOverrideDialog(pkg, spec.label));
                if (canUninstall(pkg)) {
                    labels.add("Удалить приложение");
                    actions.add(() -> requestUninstall(pkg));
                }
                labels.add("О приложении");
                actions.add(() -> safeStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg))));
            }
        }
        new AlertDialog.Builder(this).setTitle(title(spec)).setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setNegativeButton("Закрыть", null).show();
    }

    private void commitLayout() { store.write(tiles); renderHome(); }

    private boolean canUninstall(String pkg) {
        try {
            android.content.pm.ApplicationInfo info = getPackageManager().getApplicationInfo(pkg, 0);
            return (info.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0
                    || (info.flags & android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
        } catch (PackageManager.NameNotFoundException e) { return false; }
    }

    private void requestUninstall(String pkg) {
        safeStart(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg)));
    }

    private void showAppMenu(AppEntry entry) {
        ComponentName comp = ComponentName.unflattenFromString(entry.component);
        List<String> items = new ArrayList<>();
        List<Runnable> runs = new ArrayList<>();
        items.add("На главный экран");
        runs.add(() -> {
            addTile(new TileSpec(TileSpec.APP, entry.component, entry.label, TileSpec.SMALL));
            if (pager != null) pager.showPage(0, true);
        });
        if (comp != null) {
            final String pkg = comp.getPackageName();
            boolean inVpn = SmartVpnManager.allowedApps(this).contains(pkg);
            items.add(inVpn ? "Убрать из списка VPN" : "Пустить через VPN");
            runs.add(() -> { SmartVpnManager.setAppRouted(this, pkg, !inVpn); toast(!inVpn ? "Добавлено в VPN" : "Убрано из VPN"); });
            items.add("Мощность в приложении…");
            runs.add(() -> showAppPowerOverrideDialog(pkg, entry.label));
            if (canUninstall(pkg)) {
                items.add("Удалить приложение");
                runs.add(() -> requestUninstall(pkg));
            }
            items.add("О приложении");
            runs.add(() -> safeStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg))));
        }
        new AlertDialog.Builder(this).setTitle(entry.label)
                .setItems(items.toArray(new String[0]), (d, which) -> runs.get(which).run())
                .setNegativeButton("Закрыть", null).show();
    }

    private String title(TileSpec spec) {
        switch (spec.kind) {
            case TileSpec.PRESENCE: return "Мята";
            case TileSpec.BATTERY: return "Заряд";
            case TileSpec.ALARM: return "Следующий будильник";
            case TileSpec.STORAGE: return "Память";
            case TileSpec.NETWORK: return "Подключение";
            default: return spec.label;
        }
    }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setFontFeatureSettings("tnum");
        return view;
    }

    private RippleDrawable ripple(int color, int radius) {
        return ripple(color, radius, true);
    }

    private RippleDrawable ripple(int color, int radius, boolean outline) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(radius);
        if (outline && color != Color.TRANSPARENT) background.setStroke(dp(1), Color.argb(87, 94, 157, 142));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(28, 187, 242, 207)), background, mask);
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void toast(String value) { Toast.makeText(this, value, Toast.LENGTH_SHORT).show(); }

    private static final class Binding {
        final TileSpec spec;
        View card;
        TextView value;
        TextView detail;
        ProgressBar progress;
        PresenceView presence;
        Binding(TileSpec spec) { this.spec = spec; }
    }

    private static final class AppEntry {
        final String label;
        final String component;
        final ResolveInfo info;
        AppEntry(String label, String component, ResolveInfo info) { this.label = label; this.component = component; this.info = info; }
    }

    private final class AppAdapter extends BaseAdapter {
        final List<AppEntry> original;
        final List<AppEntry> filtered = new ArrayList<>();
        final boolean gridMode;
        AppAdapter(List<AppEntry> entries, boolean gridMode) { this.original = entries; this.gridMode = gridMode; filter(""); }
        void filter(String query) {
            String needle = query.trim().toLowerCase(Locale.getDefault());
            filtered.clear();
            for (AppEntry app : original) if (app.label.toLowerCase(Locale.getDefault()).contains(needle)) filtered.add(app);
            notifyDataSetChanged();
        }
        @Override public int getCount() { return filtered.size(); }
        @Override public Object getItem(int position) { return filtered.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            AppEntry entry = filtered.get(position);
            LinearLayout row;
            ImageView icon;
            TextView label;
            if (recycled instanceof LinearLayout) {
                row = (LinearLayout) recycled;
                icon = (ImageView) row.getChildAt(0);
                label = (TextView) row.getChildAt(1);
            } else {
                row = new LinearLayout(HomeActivity.this);
                icon = new ImageView(HomeActivity.this);
                icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                if (gridMode) {
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setGravity(Gravity.CENTER_HORIZONTAL);
                    row.setPadding(dp(4), dp(8), dp(4), dp(8));
                    row.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));
                    label = text("", 12, TEXT);
                    label.setGravity(Gravity.CENTER);
                    label.setMaxLines(1);
                    label.setEllipsize(TextUtils.TruncateAt.END);
                    label.setPadding(dp(2), dp(6), dp(2), 0);
                    row.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                } else {
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setMinimumHeight(dp(64));
                    row.setPadding(dp(10), dp(10), dp(10), dp(10));
                    row.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
                    label = text("", 16, TEXT);
                    label.setPadding(dp(16), 0, 0, 0);
                    row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                }
            }
            label.setText(entry.label);
            try { setAppArt(icon, entry, gridMode ? 48 : 36); }
            catch (RuntimeException ignored) { icon.setImageResource(R.drawable.ic_contour); }
            return row;
        }
    }
}
