package app.contouros.home;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Full-screen atmospheric Myata First-Time Setup Wizard (3 steps matching MintGlitchØS design):
 * - Top: 3 step indicator dots + "MintGlitchØS" wordmark (white + mint).
 * - Full-bleed living animated Myata backdrop fading into dark OLED bottom.
 * - Step 0: 3 Master Variants (Привычное / Рекомендуемое / Настраиваемое) offered first after standard Android setup.
 * - Step 1: Fine-grained 12 categories + age tier (scrollable over lower glass layer).
 * - Step 2: Summary & hand-off ("Дальше просто напиши Мяте").
 * - Bottom bar: <- left arrow + mint pill CTA on the right.
 */
public final class ChoiceWizardActivity extends Activity {
    static final String EXTRA_FROM_SETUP_WIZARD = "from_setup_wizard";
    static final String EXTRA_START_STEP = "start_step";
    static final String EXTRA_FOCUS_CATEGORY = "focus_category";

    private static final int BG = Color.rgb(9, 13, 18);
    private static final int SURFACE = Color.argb(208, 18, 24, 33);
    private static final int ACTIVE_BG = Color.argb(228, 22, 50, 42);
    private static final int TEXT = Color.rgb(239, 244, 248);
    private static final int MUTED = Color.rgb(162, 176, 189);
    private static final int MINT = Color.rgb(187, 242, 207);
    private static final int LILAC = Color.rgb(203, 195, 243);
    private static final int DOT_OFF = Color.rgb(80, 88, 102);

    private HomeStore store;
    private PresenceView hero;
    private ScrollView detailsScroll;
    private boolean fromSetupWizard;
    private int step;
    private boolean foreground;
    private Runnable pendingFrame;

    private String momentKey() { return "myata_intro_frame_v1_" + step; }

    private boolean allowMoment() {
        if (!fromSetupWizard || settingsCategory >= 0 || step != 0) return false;
        SharedPreferences p = getSharedPreferences(QuietTile.PREFERENCES, MODE_PRIVATE);
        android.os.PowerManager power = getSystemService(android.os.PowerManager.class);
        android.view.accessibility.AccessibilityManager access =
                getSystemService(android.view.accessibility.AccessibilityManager.class);
        return CharacterMood.setupMoment(step, !ChoiceProfile.isWizardDone(this),
                ChoiceProfile.glitchesAllowed(this), ValueAnimator.areAnimatorsEnabled(),
                p.getBoolean(QuietTile.QUIET, false) || (power != null && power.isPowerSaveMode())
                        || (access != null && access.isTouchExplorationEnabled()),
                p.getBoolean(momentKey(), false));
    }

    private void cancelMoment() {
        if (hero != null && pendingFrame != null) hero.removeCallbacks(pendingFrame);
        pendingFrame = null;
    }

    private void scheduleMoment() {
        scheduleMomentAfter(1500L);
    }

    private void scheduleMomentAfter(long delay) {
        cancelMoment();
        if (!foreground || hero == null || !allowMoment()) return;
        final PresenceView target = hero;
        final int page = step;
        pendingFrame = () -> {
            pendingFrame = null;
            if (!foreground || hero != target || page != step || !hasWindowFocus()
                    || !target.isShown() || !allowMoment() || isFinishing()) return;
            SharedPreferences p = getSharedPreferences(QuietTile.PREFERENCES, MODE_PRIVATE);
            long now = android.os.SystemClock.elapsedRealtime();
            long previous = p.getLong("myata_last_frame_elapsed_v1", -1L);
            if (previous >= 0 && now >= previous && now - previous < 6000L) {
                // Recheck the page, foreground, focus and preferences after the remaining delay.
                scheduleMomentAfter(6000L - (now - previous));
                return;
            }
            // Do not block wizard controls or request a new window. One background frame only.
            if (target.showSetupMoment(page)) {
                p.edit().putBoolean(momentKey(), true).putLong("myata_last_frame_elapsed_v1", now).apply();
            }
        };
        target.postDelayed(pendingFrame, delay);
    }

    private int focusCategory = -1;
    private static final String EXTRA_PAGE = "settings_category";
    private int settingsCategory = -1;

    // Reuse the same choice handlers without changing the saved wizard step or preset.
    static Intent categoryPage(Activity owner, int category) {
        return new Intent(owner, ChoiceWizardActivity.class).putExtra(EXTRA_PAGE, category);
    }

    private static int settingsCategory(int cat) {
        switch (cat) {
            case ChoiceProfile.CAT_DESKTOP:
            case ChoiceProfile.CAT_AI:
            case ChoiceProfile.CAT_SHADE:
            case ChoiceProfile.CAT_GLITCH:
            case ChoiceProfile.CAT_SYS_PRIVACY:
            case ChoiceProfile.CAT_MYATA_CARE:
            case ChoiceProfile.CAT_BROWSER:
            case ChoiceProfile.CAT_TELEGRAM:
            case ChoiceProfile.CAT_YOUTUBE:
            case ChoiceProfile.CAT_GAPPS:
                return cat;
            default:
                return -1;
        }
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarContrastEnforced(false);
        SharedPreferences prefs = getSharedPreferences(QuietTile.PREFERENCES, MODE_PRIVATE);
        store = new HomeStore(prefs);
        fromSetupWizard = getIntent().getBooleanExtra(EXTRA_FROM_SETUP_WIZARD, false);
        focusCategory = getIntent().getIntExtra(EXTRA_FOCUS_CATEGORY, -1);
        if (!fromSetupWizard) settingsCategory = settingsCategory(getIntent().getIntExtra(EXTRA_PAGE, -1));
        if (savedInstanceState != null) {
            step = savedInstanceState.getInt("step", 0);
        } else if (focusCategory >= 0 && focusCategory < ChoiceProfile.CATEGORY_COUNT) {
            step = 1;
        } else {
            step = Math.max(0, Math.min(2, getIntent().getIntExtra(EXTRA_START_STEP, 0)));
        }
        render();
        WindowInsetsController ctrl = getWindow().getInsetsController();
        if (ctrl != null) ctrl.setSystemBarsAppearance(0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("step", step);
    }

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        scheduleMoment();
        if (hero != null) hero.setMoving(ValueAnimator.areAnimatorsEnabled());
    }

    @Override protected void onPause() {
        foreground = false;
        cancelMoment();
        if (hero != null) hero.setMoving(false);
        super.onPause();
    }

    @Override public void onBackPressed() {
        handleBack();
    }

    private void handleBack() {
        if (settingsCategory >= 0) {
            finish();
            return;
        }
        if (step > 0) {
            step--;
            render();
            return;
        }
        if (fromSetupWizard) {
            setResult(RESULT_CANCELED, new Intent().putExtra("onBackPressed", true));
        } else {
            setResult(RESULT_CANCELED);
        }
        finish();
    }

    private void handlePrimaryNext() {
        if (step == 0) {
            // If user chose Quality or Familiar, jump cleanly to Step 1 (details) or Step 2;
            // Custom always opens Step 1 so all 12 cards are immediately ready.
            step = 1;
            render();
        } else if (step == 1) {
            step = 2;
            render();
        } else {
            ChoiceProfile.setWizardDone(this, true);
            toast("Настройка MintGlitchØS сохранена");
            setResult(RESULT_OK);
            finish();
        }
    }

    private void renderCategoryPage(int oldScroll) {
        setTitle(ChoiceProfile.categoryTitle(settingsCategory));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(BG);
        page.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(10), dp(16), dp(10));
        TextView back = label("←", 22, MINT);
        back.setContentDescription("Назад");
        back.setGravity(Gravity.CENTER);
        back.setFocusable(true);
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = label(getTitle().toString(), 20, TEXT);
        title.setAccessibilityHeading(true);
        MintTypography.applyDotHeader(this, title);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(bar);
        detailsScroll = new ScrollView(this);
        detailsScroll.setPadding(dp(16), dp(6), dp(16), dp(28));
        detailsScroll.addView(buildCategoryCard(settingsCategory), new ScrollView.LayoutParams(-1, -2));
        page.addView(detailsScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
        page.requestApplyInsets();
        detailsScroll.post(() -> { if (!isDestroyed()) detailsScroll.scrollTo(0, oldScroll); });
    }

    private void render() {
        cancelMoment();
        final int oldScroll = detailsScroll == null ? 0 : detailsScroll.getScrollY();
        if (settingsCategory >= 0) {
            renderCategoryPage(oldScroll);
            return;
        }

        FrameLayout host = new FrameLayout(this);
        host.setBackgroundColor(BG);

        // Layer 0: Full-screen atmospheric Myata character canvas
        hero = new PresenceView(this);
        hero.setFullPortrait(true);
        hero.setFullBleed(true);
        hero.setGlitchesEnabled(ChoiceProfile.glitchesAllowed(this));
        hero.setPose(step == 0 ? (allowMoment() ? CharacterMood.PEEK : CharacterMood.POSE_STAND)
                : step == 1 ? CharacterMood.POSE_SIT : CharacterMood.POSE_DESK);
        hero.setMoving(ValueAnimator.areAnimatorsEnabled());
        host.addView(hero, new FrameLayout.LayoutParams(-1, -1));

        // Layer 1: Foreground setup chrome (step dots + MintGlitchØS logo at top, choices at bottom, <- & mint pill)
        LinearLayout chrome = new LinearLayout(this);
        chrome.setOrientation(LinearLayout.VERTICAL);
        chrome.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });

        // Top step dots + MintGlitchØS logo
        LinearLayout topBrand = new LinearLayout(this);
        topBrand.setOrientation(LinearLayout.VERTICAL);
        topBrand.setGravity(Gravity.CENTER_HORIZONTAL);
        topBrand.setPadding(dp(20), dp(14), dp(20), dp(8));

        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        for (int i = 0; i < 3; i++) {
            View dot = new View(this);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(i <= step ? MINT : DOT_OFF);
            dot.setBackground(gd);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
            if (i > 0) dlp.leftMargin = dp(10);
            dots.addView(dot, dlp);
        }
        topBrand.addView(dots);

        SpannableString brand = new SpannableString("MintGlitchØS");
        brand.setSpan(new ForegroundColorSpan(TEXT), 0, 10, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        brand.setSpan(new ForegroundColorSpan(MINT), 10, 12, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView logo = new TextView(this);
        logo.setText(brand);
        logo.setTextSize(30);
        logo.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        logo.setGravity(Gravity.CENTER);
        logo.setPadding(0, dp(10), 0, dp(4));
        topBrand.addView(logo);
        chrome.addView(topBrand);

        if (step == 0) {
            // Expose Myata's portrait generously in upper/middle screen, matching the mockup layout
            chrome.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1.0f));
            chrome.addView(buildStep0MasterChoices());
        } else if (step == 1) {
            // Keep Myata visible above, scrollable glass sheet below
            chrome.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(110)));
            detailsScroll = new ScrollView(this);
            detailsScroll.setVerticalScrollBarEnabled(false);
            detailsScroll.addView(buildStep1Details(), new ScrollView.LayoutParams(-1, -2));
            chrome.addView(detailsScroll, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        } else {
            chrome.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1.0f));
            chrome.addView(buildStep2Summary());
        }

        chrome.addView(buildBottomBar());
        host.addView(chrome, new FrameLayout.LayoutParams(-1, -1));
        setContentView(host);
        scheduleMoment();
        chrome.requestApplyInsets();

        if (step == 1 && detailsScroll != null) {
            detailsScroll.post(() -> {
                if (!isDestroyed() && detailsScroll != null) detailsScroll.scrollTo(0, oldScroll);
            });
        }
    }

    private View buildStep0MasterChoices() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(12));

        TextView heading = label("Выбери характер системы", 24, TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        box.addView(heading);

        TextView sub = label(allowMoment() ? "Ты прекрасно пахнешь. Выбирай, я подожду."
                : "Три готовых варианта. После настройки просто напиши мне — я помогу поменять любую деталь.", 14, MUTED);
        sub.setPadding(0, dp(6), 0, dp(16));
        box.addView(sub);

        int active = ChoiceProfile.masterPreset(this);
        int[] order = ChoiceProfile.displayOrder();
        String[] descs = {
            "Живые плитки, двойная шторка, Мята с ПК или облаком, фильтр доменов, Brave, ReVanced, AyuGram",
            "Сетка иконок везде, локальная Мята, чистый OLED без глитчей, единая шторка, без Root",
            "Свободный выбор каждой из 12 категорий, возраста, мощности, панели управления и VPN"
        };
        for (int i = 0; i < order.length; i++) {
            final int p = order[i];
            boolean sel = active == p;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(16), dp(13), dp(16), dp(13));
            card.setBackground(pillBg(sel ? ACTIVE_BG : SURFACE, sel ? MINT : Color.argb(56, 203, 195, 243)));
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(v -> {
                ChoiceProfile.applyMasterPreset(ChoiceWizardActivity.this, p);
                render();
            });
            TextView t = label((sel ? "●  " : "○  ") + ChoiceProfile.profileName(p), 15, sel ? MINT : TEXT);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(t);
            TextView d = label(descs[p], 12, MUTED);
            d.setPadding(dp(18), dp(3), 0, 0);
            card.addView(d);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lp.topMargin = dp(8);
            box.addView(card, lp);
        }
        return box;
    }

    private View buildStep1Details() {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(6), dp(16), dp(16));

        TextView head = label("Тонкая настройка (всегда 3 выбора)", 20, TEXT);
        head.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        head.setPadding(dp(4), 0, dp(4), dp(8));
        list.addView(head);

        // Age safety card right in primary setup
        list.addView(buildAgeCard());

        // If focused on a specific category, put it first so the user sees it immediately
        if (focusCategory >= 0 && focusCategory < ChoiceProfile.CATEGORY_COUNT) {
            list.addView(buildCategoryCard(focusCategory));
        }
        for (int cat = 0; cat < ChoiceProfile.CATEGORY_COUNT; cat++) {
            if (cat == focusCategory) continue;
            list.addView(buildCategoryCard(cat));
        }
        return list;
    }

    private View buildAgeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(cardBg());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = dp(10);
        card.setLayoutParams(clp);

        TextView title = label("Возраст и фильтр контента Мяты", 15, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);
        TextView st = label(AgeProfile.summary(this) + " · без мата и 18+ для несовершеннолетних", 12, LILAC);
        st.setPadding(0, dp(3), 0, dp(8));
        card.addView(st);

        int tier = AgePolicy.tierForAge(AgeProfile.age(this));
        String[] labels = { "До 13 лет · Детский", "13–17 лет · Подросток", "18+ лет · Взрослый" };
        int[] presetAges = { 11, 16, 21 };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView opt = optionRow(labels[i], tier == idx);
            opt.setOnClickListener(v -> {
                AgeProfile.setAgeManual(ChoiceWizardActivity.this, presetAges[idx], "Выбрано при настройке");
                render();
            });
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) olp.topMargin = dp(6);
            card.addView(opt, olp);
        }
        return card;
    }

    private View buildStep2Summary() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(12));

        TextView heading = label("Почти всё готово.", 25, TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        box.addView(heading);

        String desktopDesc = ChoiceProfile.isDesktopIconGrid(this) ? "Сетка иконок везде" : "Живые плитки";
        String summary = "Профиль: " + ChoiceProfile.profileName(ChoiceProfile.masterPreset(this))
                + "\nРабочий стол: " + desktopDesc
                + "\nВозраст и фильтр ИИ: " + AgeProfile.summary(this)
                + "\nПанель управления: " + (ChoiceProfile.isControlCenterVertical(this) ? "бесконечная вниз" : "по страницам")
                + "\nМощность: " + PerformancePolicy.modeLabelRu(PerformanceGovernor.globalMode(this))
                + "\n\nПосле завершения просто напиши мне, если захочешь что-то поменять — я предложу выбор или открою этот экран снова.";
        TextView body = label(summary, 14, MUTED);
        body.setPadding(0, dp(10), 0, dp(14));
        box.addView(body);
        return box;
    }

    private View buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(20), dp(12), dp(20), dp(18));

        TextView back = label("←", 24, TEXT);
        back.setPadding(dp(12), dp(8), dp(18), dp(8));
        back.setOnClickListener(v -> handleBack());
        bar.addView(back);

        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        String ctaText = step < 2 ? "Далее" : (fromSetupWizard ? "Продолжить настройку" : "Готово");
        TextView next = label(ctaText, 15, BG);
        next.setTypeface(Typeface.DEFAULT_BOLD);
        next.setGravity(Gravity.CENTER);
        next.setPadding(dp(26), dp(12), dp(26), dp(12));
        next.setBackground(pillBgRadius(MINT, MINT, 24));
        next.setOnClickListener(v -> handlePrimaryNext());
        bar.addView(next);
        return bar;
    }

    private View buildCategoryCard(final int cat) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(cardBg());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = dp(10);
        card.setLayoutParams(clp);

        if (settingsCategory < 0) {
            TextView head = label((cat + 1) + ". " + ChoiceProfile.categoryTitle(cat), 15, TEXT);
            head.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(head);
        }

        String status = categoryStatus(cat);
        if (!status.isEmpty()) {
            TextView st = label(status, 12, LILAC);
            st.setPadding(0, dp(3), 0, dp(8));
            card.addView(st);
        } else {
            card.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(8)));
        }

        int current = ChoiceProfile.get(this, cat);
        String[] labels = settingsCategory >= 0
                ? ChoiceProfile.optionDetails(cat) : ChoiceProfile.optionLabels(cat);
        int[] order = ChoiceProfile.displayOrder();
        for (int i = 0; i < order.length; i++) {
            final int choice = order[i];
            TextView opt = optionRow(labels[choice], current == choice);
            opt.setOnClickListener(v -> handleChoiceTap(cat, choice));
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) olp.topMargin = dp(6);
            card.addView(opt, olp);
        }

        String actionLabel = settingsCategory == ChoiceProfile.CAT_AI ? null : categoryActionLabel(cat, current);
        if (actionLabel != null) {
            TextView act = label(actionLabel, 13, MINT);
            act.setGravity(Gravity.CENTER);
            act.setPadding(dp(12), dp(9), dp(12), dp(9));
            act.setBackground(pillBg(Color.rgb(20, 36, 38), Color.argb(120, 187, 242, 207)));
            act.setMinHeight(dp(48));
            act.setFocusable(true);
            act.setOnClickListener(v -> handleCategoryAction(cat, current));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
            alp.topMargin = dp(8);
            card.addView(act, alp);
        }
        return card;
    }

    private String categoryStatus(int cat) {
        switch (cat) {
            case ChoiceProfile.CAT_ROOT:
                return "KernelSU-Next: " + (RootManager.isManagerInstalled(this) ? "установлен" : "офлайн APK готов")
                        + " · Magisk 31.1: " + (RootManager.isMagiskInstalled(this) ? "установлен" : "офлайн APK готов")
                        + (RootManager.hasMagiskAddonD() ? " (addon.d ✓)" : "");
            case ChoiceProfile.CAT_BROWSER:
                return "Brave: " + (AppChoiceInstaller.isInstalled(this, AppChoiceInstaller.PKG_BRAVE) ? "установлен" : "нет")
                        + " · Jelly: " + (AppChoiceInstaller.isInstalled(this, AppChoiceInstaller.PKG_JELLY) ? "установлен" : "нет")
                        + (AppChoiceInstaller.isInstalled(this, AppChoiceInstaller.PKG_CHROME) ? " · Chrome ✓" : "");
            case ChoiceProfile.CAT_YOUTUBE:
                return "NonRoot RVX: " + (AppChoiceInstaller.isInstalled(this, AppChoiceInstaller.PKG_RVX_NONROOT) ? "установлен" : "офлайн")
                        + " · Stock YT: " + (AppChoiceInstaller.isInstalled(this, AppChoiceInstaller.PKG_YOUTUBE) ? "установлен" : "офлайн");
            case ChoiceProfile.CAT_TELEGRAM:
                return "AyuGram: " + (AppChoiceInstaller.isInstalled(this, AppChoiceInstaller.PKG_AYUGRAM) ? "установлен" : "офлайн APK")
                        + " · Vosk RU: офлайн встроен";
            case ChoiceProfile.CAT_GAPPS:
                return "Google Play / GMS: " + (AppChoiceInstaller.isInstalled(this, "com.google.android.gms") ? "активны" : "заморожены");
            case ChoiceProfile.CAT_ADBLOCK:
                return HostsBlocker.isEnabled(this) ? "Активно доменов в DnsResolver: " + HostsBlocker.domainCount(this) : "Hosts-лист сейчас выключен";
            default:
                return "";
        }
    }

    private String categoryActionLabel(int cat, int current) {
        switch (cat) {
            case ChoiceProfile.CAT_DESKTOP:
                return current == ChoiceProfile.CUSTOM ? "Настроить жест, сетку и виджет Мяты…" : null;
            case ChoiceProfile.CAT_AI:
                return current == ChoiceProfile.QUALITY ? "Настроить ПК (Qwen 4) / Облако…" : null;
            case ChoiceProfile.CAT_GLITCH:
                return current == ChoiceProfile.CUSTOM ? "Настроить частоту, зоны и типы глитчей…" : null;
            case ChoiceProfile.CAT_SYS_PRIVACY:
                return current == ChoiceProfile.CUSTOM ? "Выбрать тумблеры системной приватности…" : null;
            case ChoiceProfile.CAT_MYATA_CARE:
                return current == ChoiceProfile.CUSTOM ? "Настроить заботу Мяты / Теневой режим / Ноль…" : null;
            case ChoiceProfile.CAT_ROOT:
                if (current == ChoiceProfile.QUALITY) return RootManager.isManagerInstalled(this) ? "Открыть KernelSU-Next" : "Установить KernelSU-Next офлайн";
                if (current == ChoiceProfile.FAMILIAR) return "Применить режим «Без Root»";
                return RootManager.isMagiskInstalled(this) ? "Открыть Magisk 31.1" : "Установить Magisk 31.1 офлайн";
            case ChoiceProfile.CAT_ADBLOCK:
                return current == ChoiceProfile.FAMILIAR ? null : "Обновить hosts-лист / Белый и чёрный списки…";
            case ChoiceProfile.CAT_BROWSER:
                return "Выбрать браузер по умолчанию";
            case ChoiceProfile.CAT_YOUTUBE:
                if (current == ChoiceProfile.QUALITY) return "Установить YouTube ReVanced (офлайн)…";
                if (current == ChoiceProfile.FAMILIAR) return "Установить обычный YouTube (офлайн)";
                return "Отключить установленный YouTube";
            case ChoiceProfile.CAT_TELEGRAM:
                if (current == ChoiceProfile.QUALITY) return "Установить AyuGram + русскую Vosk RU (офлайн)";
                if (current == ChoiceProfile.FAMILIAR) return AppChoiceInstaller.isInstalled(this, AppChoiceInstaller.PKG_TELEGRAM)
                        ? "Открыть Telegram" : "Установить Telegram из Play / APK";
                return "Отключить AyuGram";
            case ChoiceProfile.CAT_GAPPS:
                return current == ChoiceProfile.CUSTOM ? "Заморозить Google-сервисы сейчас" : "Включить Google-сервисы сейчас";
            default:
                return null;
        }
    }

    private void handleChoiceTap(int cat, int choice) {
        if (cat != ChoiceProfile.CAT_ROOT) ChoiceProfile.set(this, cat, choice);
        if (cat == ChoiceProfile.CAT_DESKTOP && choice == ChoiceProfile.CUSTOM) {
            showDesktopCustomDialog();
        } else if (cat == ChoiceProfile.CAT_GLITCH && choice == ChoiceProfile.CUSTOM) {
            showGlitchCustomDialog();
        } else if (cat == ChoiceProfile.CAT_SYS_PRIVACY && choice == ChoiceProfile.CUSTOM) {
            showSysPrivacyCustomDialog();
        } else if (cat == ChoiceProfile.CAT_MYATA_CARE && choice == ChoiceProfile.CUSTOM) {
            showMyataCareCustomDialog();
        } else if (cat == ChoiceProfile.CAT_ROOT) {
            applyRootChoiceWithFeedback(choice);
        } else if (cat == ChoiceProfile.CAT_GAPPS) {
            toast(AppChoiceInstaller.applyGappsEnabled(this, choice != ChoiceProfile.CUSTOM));
        }
        render();
    }

    private void handleCategoryAction(int cat, int current) {
        switch (cat) {
            case ChoiceProfile.CAT_DESKTOP: showDesktopCustomDialog(); break;
            case ChoiceProfile.CAT_AI: startActivity(HomeSettingsActivity.page(this, "ai")); break;
            case ChoiceProfile.CAT_GLITCH: showGlitchCustomDialog(); break;
            case ChoiceProfile.CAT_SYS_PRIVACY: showSysPrivacyCustomDialog(); break;
            case ChoiceProfile.CAT_MYATA_CARE: showMyataCareCustomDialog(); break;
            case ChoiceProfile.CAT_ROOT:
                applyRootChoiceWithFeedback(current);
                break;
            case ChoiceProfile.CAT_ADBLOCK: startActivity(HomeSettingsActivity.page(this, "hosts")); break;
            case ChoiceProfile.CAT_BROWSER: AppChoiceInstaller.openDefaultAppsSettings(this); break;
            case ChoiceProfile.CAT_YOUTUBE: handleYoutubeAction(current); break;
            case ChoiceProfile.CAT_TELEGRAM: handleTelegramAction(current); break;
            case ChoiceProfile.CAT_GAPPS:
                toast(AppChoiceInstaller.applyGappsEnabled(this, current != ChoiceProfile.CUSTOM));
                render();
                break;
            default: break;
        }
    }

    private void handleYoutubeAction(int current) {
        if (current == ChoiceProfile.QUALITY) {
            int rootMode = ChoiceProfile.get(this, ChoiceProfile.CAT_ROOT);
            if (ChoiceProfile.requiresMicroGWarning(rootMode, ChoiceProfile.QUALITY)) {
                showMicroGWarningAndInstall();
            } else {
                String[] opts = {
                    "Root-модуль ReVanced (офлайн /vendor/etc/glitchos/revanced-module.zip)",
                    "NonRoot ReVanced + ReVanced GmsCore (офлайн)"
                };
                new AlertDialog.Builder(this).setTitle("Выбор установки YouTube ReVanced")
                        .setItems(opts, (d, which) -> {
                            if (which == 0) {
                                new AlertDialog.Builder(this).setTitle("Root-модуль ReVanced")
                                        .setMessage("Архив модуля уже лежит офлайн по пути:\n/vendor/etc/glitchos/revanced-module.zip\n\nОткрой менеджер Root → Модули → Установить из хранилища и выбери этот ZIP.")
                                        .setPositiveButton("Открыть Root-менеджер", (d2, w2) -> {
                                            if (rootMode == ChoiceProfile.CUSTOM) RootManager.openOrInstallMagisk(this);
                                            else RootManager.openOrInstall(this);
                                        })
                                        .setNegativeButton("Закрыть", null).show();
                            } else {
                                showMicroGWarningAndInstall();
                            }
                        }).setNegativeButton("Отмена", null).show();
            }
        } else if (current == ChoiceProfile.FAMILIAR) {
            toast("Распаковываю и ставлю обычный YouTube офлайн…");
            AppChoiceInstaller.installStockYoutubeOfflineAsync(this, (ok, msg) -> {
                toast(msg);
                if (!isDestroyed()) render();
            });
        } else {
            boolean a = AppChoiceInstaller.setPackageEnabled(this, AppChoiceInstaller.PKG_YOUTUBE, false);
            boolean b = AppChoiceInstaller.setPackageEnabled(this, AppChoiceInstaller.PKG_RVX_NONROOT, false);
            toast((a || b) ? "Приложения YouTube отключены — ссылки откроются в браузере." : "YouTube не установлен.");
            render();
        }
    }

    private void showMicroGWarningAndInstall() {
        new AlertDialog.Builder(this)
                .setTitle("Внимание: требуется MicroG (ReVanced GmsCore)")
                .setMessage("В режиме без Root YouTube ReVanced не может использовать системные Google-сервисы и работает через ReVanced GmsCore (microG).\n\n"
                        + "• GmsCore работает как отдельный фоновый процесс для входа в аккаунт YouTube.\n"
                        + "• Оба проверенных APK (GmsCore и NonRoot ReVanced) уже встроены офлайн — интернет не нужен.\n"
                        + "• Если ты не хочешь ставить microG, выбери Root-модуль, обычный YouTube или «Без YouTube».")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Понимаю — установить офлайн", (d, w) -> {
                    toast("Устанавливаю ReVanced GmsCore и YouTube ReVanced офлайн…");
                    AppChoiceInstaller.installNonRootRevancedAsync(this, (ok, msg) -> {
                        toast(msg);
                        if (!isDestroyed()) {
                            render();
                            if (ok) AppChoiceInstaller.openLinkDefaults(this, AppChoiceInstaller.PKG_RVX_NONROOT);
                        }
                    });
                }).show();
    }

    private void handleTelegramAction(int current) {
        if (current == ChoiceProfile.QUALITY) {
            toast("Устанавливаю AyuGram и офлайн-модель Vosk RU…");
            AppChoiceInstaller.installAyuGramWithVoskRuAsync(this, (ok, msg) -> {
                toast(msg);
                if (!isDestroyed()) render();
            });
        } else if (current == ChoiceProfile.FAMILIAR) {
            if (AppChoiceInstaller.isInstalled(this, AppChoiceInstaller.PKG_TELEGRAM)) {
                Intent launch = getPackageManager().getLaunchIntentForPackage(AppChoiceInstaller.PKG_TELEGRAM);
                if (launch != null) startActivity(launch);
            } else {
                toast("Telegram не встроен — его можно поставить из Play или официального APK.");
            }
        } else {
            boolean ok = AppChoiceInstaller.setPackageEnabled(this, AppChoiceInstaller.PKG_AYUGRAM, false);
            toast(ok ? "AyuGram отключён." : "AyuGram не установлен.");
            render();
        }
    }

    private void showDesktopCustomDialog() {
        LinearLayout box = dialogBox();
        final int[] swipe = { ChoiceProfile.desktopSwipeMode(this) };
        String[] swLabels = { "Свайп влево (плитки)", "Свайп снизу вверх (Android)", "Отключить свайп" };
        final TextView swBtn = label("Жест меню: " + swLabels[swipe[0]], 14, MINT);
        swBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        swBtn.setBackground(pillBg(SURFACE, Color.argb(90, 187, 242, 207)));
        swBtn.setOnClickListener(v -> {
            swipe[0] = (swipe[0] + 1) % 3;
            swBtn.setText("Жест меню: " + swLabels[swipe[0]]);
        });
        box.addView(swBtn);

        final CheckBox cbGrid = check("Сетка иконок везде вместо плиток", ChoiceProfile.isDesktopIconGrid(this));
        final CheckBox cbCols6 = check("Компактная плотность (5/6 колонок)", store.columns() == 6);
        final CheckBox cbAutoAdd = check("Автодобавление новых приложений на стол", ChoiceProfile.autoAddNewApps(this));
        final CheckBox cbMyata = check("Показывать живой блок Мяты на столе", ChoiceProfile.showMyataTile(this));
        box.addView(cbGrid); box.addView(cbCols6); box.addView(cbAutoAdd); box.addView(cbMyata);

        new AlertDialog.Builder(this).setTitle("Настройка рабочего стола")
                .setView(box)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, w) -> {
                    ChoiceProfile.setCustomDesktopSwipe(this, swipe[0]);
                    ChoiceProfile.setCustomDrawerGrid(this, cbGrid.isChecked());
                    store.setColumns(cbCols6.isChecked() ? 6 : 4);
                    ChoiceProfile.setAutoAddNewApps(this, cbAutoAdd.isChecked());
                    ChoiceProfile.setShowMyataTile(this, cbMyata.isChecked());
                    toast("Рабочий стол обновлён");
                    render();
                }).show();
    }

    private void showGlitchCustomDialog() {
        LinearLayout box = dialogBox();
        final int[] speed = { ChoiceProfile.customGlitchSpeedIndex(this) };
        String[] spLabels = { "Чаще (~2×)", "Стандарт (органично)", "Редко (~2.4× тише)" };
        final TextView spBtn = label("Частота: " + spLabels[speed[0]], 14, MINT);
        spBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        spBtn.setBackground(pillBg(SURFACE, Color.argb(90, 187, 242, 207)));
        spBtn.setOnClickListener(v -> {
            speed[0] = (speed[0] + 1) % 3;
            spBtn.setText("Частота: " + spLabels[speed[0]]);
        });
        box.addView(spBtn);

        final CheckBox cbSysWide = check("По всей системе (выкл = только экран Мяты)", ChoiceProfile.glitchSystemWide(this));
        box.addView(cbSysWide);

        int mask = ChoiceProfile.glitchTypeMask(this);
        String[] effectNames = { "Срез кадра", "Скан-линии", "RGB-сдвиг", "Микро-титр", "Вспышка", "Шум" };
        final CheckBox[] checks = new CheckBox[6];
        for (int i = 0; i < 6; i++) {
            checks[i] = check(effectNames[i], (mask & (1 << i)) != 0);
            box.addView(checks[i]);
        }

        new AlertDialog.Builder(this).setTitle("Настройка визуальных глитчей")
                .setView(box)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, w) -> {
                    ChoiceProfile.setCustomGlitchSpeedIndex(this, speed[0]);
                    ChoiceProfile.setCustomGlitchSystemWide(this, cbSysWide.isChecked());
                    int m = 0;
                    for (int i = 0; i < 6; i++) if (checks[i].isChecked()) m |= (1 << i);
                    ChoiceProfile.setCustomGlitchMask(this, m == 0 ? ChoiceProfile.GLITCH_MASK_ALL : m);
                    SystemGlitchService.sync(this);
                    toast("Глитчи настроены");
                    render();
                }).show();
    }

    private void showSysPrivacyCustomDialog() {
        LinearLayout box = dialogBox();
        final CheckBox cbScan = check("Запретить фоновое Wi-Fi и BLE сканирование", ChoiceProfile.blockBackgroundScans(this));
        final CheckBox cbErr = check("Отключить системные отчёты об ошибках", ChoiceProfile.blockErrorReports(this));
        final CheckBox cbTel = check("Блокировать домены телеметрии (Google/OnePlus/Яндекс/VK)", ChoiceProfile.blockTelemetryDns(this));
        box.addView(cbScan); box.addView(cbErr); box.addView(cbTel);
        new AlertDialog.Builder(this).setTitle("Приватность системы (Android/Google)")
                .setMessage("Не влияет на работу Мяты — её наблюдение настраивается отдельно.")
                .setView(box)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Применить", (d, w) -> {
                    ChoiceProfile.setCustomSysPrivacy(this, cbScan.isChecked(), cbErr.isChecked(), cbTel.isChecked());
                    toast("Системная приватность применена");
                    render();
                }).show();
    }

    private void showMyataCareCustomDialog() {
        LinearLayout box = dialogBox();
        final CheckBox cbNotif = check("Чтение уведомлений для сводки (банки/OTP всегда исключены)", ChoiceProfile.allowsNotificationRead(this));
        final CheckBox cbSleep = check("Забота о сне и подсказки о режиме «Не беспокоить»", ChoiceProfile.allowsSleepCare(this));
        final CheckBox cbBatt = check("Автоэкономия заряда и проверка заряда до будильника", ChoiceProfile.allowsBatteryCare(this));
        final CheckBox cbScreen = check("Напоминание о перерыве для глаз", ChoiceProfile.allowsScreenTimeCare(this));
        final CheckBox cbMorn = check("Утренняя сводка дня", ChoiceProfile.allowsMorningBrief(this));
        final CheckBox cbShadow = check("Теневой режим инициативы (только журнал, без действий)", ChoiceProfile.isShadowInitiative(this));
        box.addView(cbNotif); box.addView(cbSleep); box.addView(cbBatt);
        box.addView(cbScreen); box.addView(cbMorn); box.addView(cbShadow);
        new AlertDialog.Builder(this).setTitle("Наблюдение и забота Мяты")
                .setView(box)
                .setNeutralButton("Выключить в ноль", (d, w) -> {
                    ChoiceProfile.setCustomMyataCare(this, false, false, false, false, false);
                    ChoiceProfile.setShadowInitiative(this, false);
                    toast("Наблюдение Мяты отключено полностью");
                    render();
                })
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, w) -> {
                    ChoiceProfile.setCustomMyataCare(this, cbNotif.isChecked(), cbSleep.isChecked(),
                            cbBatt.isChecked(), cbScreen.isChecked(), cbMorn.isChecked());
                    ChoiceProfile.setShadowInitiative(this, cbShadow.isChecked());
                    toast("Наблюдение Мяты обновлено");
                    render();
                }).show();
    }

    private LinearLayout dialogBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(4));
        return box;
    }

    private CheckBox check(String text, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setChecked(checked);
        cb.setTextColor(TEXT);
        cb.setPadding(dp(4), dp(8), dp(4), dp(8));
        return cb;
    }

    private TextView optionRow(String text, boolean active) {
        TextView v = label((active ? "●  " : "○  ") + text, 14, active ? MINT : TEXT);
        v.setMinHeight(dp(48));
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setFocusable(true);
        v.setSelected(active);
        v.setContentDescription(text);
        v.setPadding(dp(12), dp(10), dp(12), dp(10));
        v.setBackground(pillBg(active ? ACTIVE_BG : Color.argb(190, 14, 20, 27),
                active ? MINT : Color.argb(46, 203, 195, 243)));
        return v;
    }

    private RippleDrawable cardBg() {
        return pillBg(SURFACE, Color.argb(46, 203, 195, 243));
    }

    private RippleDrawable pillBg(int fill, int stroke) {
        return pillBgRadius(fill, stroke, 14);
    }

    private RippleDrawable pillBgRadius(int fill, int stroke, int radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(dp(radiusDp));
        bg.setStroke(dp(1), stroke);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(32, 187, 242, 207)), bg, mask);
    }

    private TextView label(String text, float sp, int color) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    private void applyRootChoiceWithFeedback(int choice) {
        toast("Применяю режим Root…");
        RootManager.applyRootModeAsync(this, choice, status -> {
            if (isFinishing() || isDestroyed()) return;
            toast(RootManager.statusLabelRu(status));
            render();
        });
    }

    private void toast(String msg) { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show(); }
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
