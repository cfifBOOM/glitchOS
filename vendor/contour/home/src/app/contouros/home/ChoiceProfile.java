package app.contouros.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;

/**
 * Pure + Android preference model for the MintGlitchØS "Always 3 Choices" system:
 * 0 = QUALITY (MintGlitchØS), 1 = FAMILIAR (classic), 2 = CUSTOM / OFF.
 */
final class ChoiceProfile {
    static final int QUALITY = 0;
    static final int FAMILIAR = 1;
    static final int CUSTOM = 2;

    static final int CAT_DESKTOP = 0;
    static final int CAT_AI = 1;
    static final int CAT_GLITCH = 2;
    static final int CAT_SHADE = 3;
    static final int CAT_SYS_PRIVACY = 4;
    static final int CAT_MYATA_CARE = 5;
    static final int CAT_ROOT = 6;
    static final int CAT_ADBLOCK = 7;
    static final int CAT_BROWSER = 8;
    static final int CAT_YOUTUBE = 9;
    static final int CAT_TELEGRAM = 10;
    static final int CAT_GAPPS = 11;
    static final int CATEGORY_COUNT = 12;

    static final int SWIPE_LEFT = 0;
    static final int SWIPE_UP = 1;
    static final int SWIPE_NONE = 2;

    static final int GLITCH_MASK_ALL = 0x3F;

    private static final String PREFS = "glitchos_choices_v1";
    private static final String[] CAT_KEYS = {
        "cat_desktop", "cat_ai", "cat_glitch", "cat_shade",
        "cat_sys_privacy", "cat_myata_care", "cat_root", "cat_adblock",
        "cat_browser", "cat_youtube", "cat_telegram", "cat_gapps"
    };

    private static final String KEY_WIZARD_DONE = "wizard_done_v1";
    private static final String KEY_PRESET = "master_preset";
    private static final String KEY_DESKTOP_SWIPE = "custom_desktop_swipe";
    private static final String KEY_DESKTOP_GRID = "custom_desktop_drawer_grid";
    private static final String KEY_DESKTOP_AUTO_ADD = "custom_desktop_auto_add";
    private static final String KEY_SHOW_MYATA_TILE = "custom_show_myata_tile";
    private static final String KEY_GLITCH_SPEED = "custom_glitch_speed";
    private static final String KEY_GLITCH_MASK = "custom_glitch_mask";
    private static final String KEY_GLITCH_SYSWIDE = "custom_glitch_syswide";
    private static final String KEY_PRIV_SCAN = "custom_priv_block_scan";
    private static final String KEY_PRIV_ERRORS = "custom_priv_block_errors";
    private static final String KEY_PRIV_TELEMETRY = "custom_priv_block_telemetry";
    private static final String KEY_CARE_NOTIF = "custom_care_notif";
    private static final String KEY_CARE_SLEEP = "custom_care_sleep";
    private static final String KEY_CARE_BATTERY = "custom_care_battery";
    private static final String KEY_CARE_SCREEN = "custom_care_screen";
    private static final String KEY_CARE_MORNING = "custom_care_morning";
    private static final String KEY_CARE_SHADOW = "custom_care_shadow";

    private ChoiceProfile() { }

    static int clampChoice(int value) {
        return value < 0 ? 0 : (value > 2 ? 2 : value);
    }

    /** Master 3-way presets pre-fill all 12 editable fields without locking any field. */
    static int[] presetValues(int preset) {
        int p = clampChoice(preset);
        if (p == FAMILIAR) {
            // Classic Android feel: bottom-up icon drawer, local offline Myata, no glitches,
            // standard single shade, balanced privacy, on-demand care, no root, stock YouTube.
            return new int[] {
                FAMILIAR, FAMILIAR, FAMILIAR, FAMILIAR,
                FAMILIAR, FAMILIAR, FAMILIAR, FAMILIAR,
                FAMILIAR, FAMILIAR, FAMILIAR, QUALITY
            };
        }
        if (p == CUSTOM) {
            // Maximum control: custom tiles, hybrid AI, custom glitches, dual shade,
            // max privacy, custom care, KernelSU-Next root, custom adblock, Jelly/custom browser,
            // ReVanced, AyuGram, Minimal Google.
            return new int[] {
                CUSTOM, QUALITY, CUSTOM, QUALITY,
                CUSTOM, CUSTOM, QUALITY, CUSTOM,
                CUSTOM, QUALITY, QUALITY, QUALITY
            };
        }
        // QUALITY (default MintGlitchØS signature experience)
        return new int[] {
            QUALITY, QUALITY, QUALITY, QUALITY,
            QUALITY, QUALITY, QUALITY, QUALITY,
            QUALITY, QUALITY, QUALITY, QUALITY
        };
    }

    /** Mandatory rule: NonRoot YouTube ReVanced requires explicit MicroG (GmsCore) warning. */
    static boolean requiresMicroGWarning(int rootMode, int youtubeMode) {
        return youtubeMode == QUALITY && rootMode == FAMILIAR;
    }

    static int glitchSpeedPermilleForIndex(int idx) {
        if (idx <= 0) return 550;   // more frequent
        if (idx == 1) return 1000;  // organic default
        return 2400;                // rare
    }

    static String categoryTitle(int cat) {
        switch (cat) {
            case CAT_DESKTOP: return "Рабочий стол и жесты";
            case CAT_AI: return "Мята (ИИ-помощница)";
            case CAT_GLITCH: return "Визуальные глюки";
            case CAT_SHADE: return "Шторка и Центр управления";
            case CAT_SYS_PRIVACY: return "Приватность системы (Android/Google)";
            case CAT_MYATA_CARE: return "Наблюдение и забота Мяты";
            case CAT_ROOT: return "Root и модули";
            case CAT_ADBLOCK: return "Блокировщик рекламы";
            case CAT_BROWSER: return "Браузер";
            case CAT_YOUTUBE: return "YouTube";
            case CAT_TELEGRAM: return "Telegram";
            case CAT_GAPPS: return "Google-сервисы";
            default: return "Настройка";
        }
    }

    // IDs remain stable across upgrades. Only presentation follows the user's preferred order.
    static int[] displayOrder() {
        return new int[] { FAMILIAR, QUALITY, CUSTOM };
    }

    static String profileName(int id) {
        switch (id) {
            case FAMILIAR: return "Привычное";
            case QUALITY: return "Рекомендуемое";
            case CUSTOM: return "Настраиваемое";
            default: throw new IllegalArgumentException("Invalid profile ID " + id);
        }
    }

    static String[] displayLabels(int cat) {
        String[] labels = optionLabels(cat);
        int[] order = displayOrder();
        return new String[] { labels[order[0]], labels[order[1]], labels[order[2]] };
    }

    // Indexed by stored ID, including the third choice that disables some features.
    static String[] optionLabels(int cat) {
        String[] details = optionDetails(cat);
        for (int id = 0; id < details.length; id++) {
            details[id] = profileName(id) + (details[id].isEmpty() ? "" : " · " + details[id]);
        }
        return details;
    }

    static String[] optionDetails(int cat) {
        switch (cat) {
            case CAT_DESKTOP: return new String[] {
                "Плитки + свайп влево",
                "Сетка иконок везде + свайп снизу",
                "Свой жест и сетка"
            };
            case CAT_AI: return new String[] {
                "ПК (Qwen 4) / Облако + Мята",
                "Только локальная Мята",
                "Выключить Мяту"
            };
            case CAT_GLITCH: return new String[] {
                "Органические глитчи",
                "Без глюков (чистый OLED)",
                "Частота, зоны и типы"
            };
            case CAT_SHADE: return new String[] {
                "Уведомления слева, плитки справа",
                "Единая шторка Android",
                "Инверсия сторон (плитки слева)"
            };
            case CAT_SYS_PRIVACY: return new String[] {
                "Усиленная приватность",
                "Сбалансированно",
                "Выбор тумблеров"
            };
            case CAT_MYATA_CARE: return new String[] {
                "Полная забота Мяты",
                "Только по запросу",
                "Выбор действий, теневой режим или отключение"
            };
            case CAT_ROOT: return new String[] {
                "KernelSU-Next и модули",
                "Без Root",
                "Magisk 31.1 (+ addon.d)"
            };
            case CAT_ADBLOCK: return new String[] {
                "Системный фильтр доменов",
                "Без блокировщика",
                "Списки, белый/чёрный, AdAway"
            };
            case CAT_BROWSER: return new String[] {
                "Brave (встроен офлайн)",
                "Google Chrome / текущий",
                "Jelly (встроен) / Firefox"
            };
            case CAT_YOUTUBE: return new String[] {
                "YouTube ReVanced (офлайн)",
                "Обычный YouTube (офлайн)",
                "Открывать YouTube в браузере"
            };
            case CAT_TELEGRAM: return new String[] {
                "AyuGram + Vosk RU (офлайн)",
                "Обычный Telegram",
                "Без Telegram"
            };
            case CAT_GAPPS: return new String[] {
                "Минимальные Google Play",
                "Полные Google-сервисы",
                "Заморозить сервисы Google и Play"
            };
            default: return new String[] { "", "", "" };
        }
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static int get(Context c, int cat) {
        if (cat < 0 || cat >= CATEGORY_COUNT) return QUALITY;
        if (cat == CAT_ROOT) {
            int active = MintRootTransition.active(RootManager.readRootStatus());
            if (active >= 0) {
                if (prefs(c).getInt(CAT_KEYS[cat], -1) != active) {
                    prefs(c).edit().putInt(CAT_KEYS[cat], active).apply();
                }
                return active;
            }
        }
        return clampChoice(prefs(c).getInt(CAT_KEYS[cat], cat == CAT_ROOT ? FAMILIAR : QUALITY));
    }

    static void set(Context c, int cat, int value) {
        if (cat < 0 || cat >= CATEGORY_COUNT) return;
        int v = clampChoice(value);
        prefs(c).edit().putInt(CAT_KEYS[cat], v).apply();
        applySideEffects(c, cat, v);
    }

    static int masterPreset(Context c) {
        return clampChoice(prefs(c).getInt(KEY_PRESET, QUALITY));
    }

    static void applyMasterPreset(Context c, int preset) {
        int p = clampChoice(preset);
        int[] vals = presetValues(p);
        SharedPreferences.Editor ed = prefs(c).edit().putInt(KEY_PRESET, p);
        for (int i = 0; i < CATEGORY_COUNT; i++) if (i != CAT_ROOT) ed.putInt(CAT_KEYS[i], vals[i]);
        if (p == FAMILIAR) {
            ed.putInt(KEY_DESKTOP_SWIPE, SWIPE_UP).putBoolean(KEY_DESKTOP_GRID, true);
        } else if (p == QUALITY) {
            ed.putInt(KEY_DESKTOP_SWIPE, SWIPE_LEFT).putBoolean(KEY_DESKTOP_GRID, false);
        }
        ed.apply();
        applySideEffects(c, CAT_GLITCH, vals[CAT_GLITCH]);
        applySideEffects(c, CAT_SHADE, vals[CAT_SHADE]);
        applySideEffects(c, CAT_SYS_PRIVACY, vals[CAT_SYS_PRIVACY]);
        applySideEffects(c, CAT_MYATA_CARE, vals[CAT_MYATA_CARE]);
        applySideEffects(c, CAT_AI, vals[CAT_AI]);
    }

    static boolean isWizardDone(Context c) { return prefs(c).getBoolean(KEY_WIZARD_DONE, false); }
    static void setWizardDone(Context c, boolean done) { prefs(c).edit().putBoolean(KEY_WIZARD_DONE, done).apply(); }

    // --- Desktop ---
    static int desktopSwipeMode(Context c) {
        int m = get(c, CAT_DESKTOP);
        if (m == QUALITY) return SWIPE_LEFT;
        if (m == FAMILIAR) return SWIPE_UP;
        return clampChoice(prefs(c).getInt(KEY_DESKTOP_SWIPE, SWIPE_LEFT));
    }
    static void setCustomDesktopSwipe(Context c, int swipe) {
        prefs(c).edit().putInt(KEY_DESKTOP_SWIPE, clampChoice(swipe)).apply();
    }
    static boolean isDrawerGrid(Context c) {
        int m = get(c, CAT_DESKTOP);
        if (m == QUALITY) return false;
        if (m == FAMILIAR) return true;
        return prefs(c).getBoolean(KEY_DESKTOP_GRID, false);
    }
    /** True when Android app icon grid replaces Windows tiles EVERYWHERE (both Page 0 desktop & drawer). */
    static boolean isDesktopIconGrid(Context c) {
        return isDrawerGrid(c);
    }
    static void setCustomDrawerGrid(Context c, boolean grid) {
        prefs(c).edit().putBoolean(KEY_DESKTOP_GRID, grid).apply();
    }
    static boolean autoAddNewApps(Context c) {
        return prefs(c).getBoolean(KEY_DESKTOP_AUTO_ADD, true);
    }
    static void setAutoAddNewApps(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_DESKTOP_AUTO_ADD, on).apply();
    }
    static boolean showMyataTile(Context c) {
        if (get(c, CAT_AI) == CUSTOM) return false; // AI Off
        return prefs(c).getBoolean(KEY_SHOW_MYATA_TILE, true);
    }
    static void setShowMyataTile(Context c, boolean show) {
        prefs(c).edit().putBoolean(KEY_SHOW_MYATA_TILE, show).apply();
    }

    // --- AI ---
    static boolean isAiEnabled(Context c) { return get(c, CAT_AI) != CUSTOM; }
    static boolean isRemoteAiAllowed(Context c) { return get(c, CAT_AI) == QUALITY; }

    // --- Glitches ---
    static boolean glitchesAllowed(Context c) {
        return get(c, CAT_GLITCH) != FAMILIAR && AssistantPresence.glitchesEnabled(c);
    }
    static int glitchSpeedPermille(Context c) {
        if (get(c, CAT_GLITCH) != CUSTOM) return 1000;
        return glitchSpeedPermilleForIndex(prefs(c).getInt(KEY_GLITCH_SPEED, 1));
    }
    static int customGlitchSpeedIndex(Context c) { return clampChoice(prefs(c).getInt(KEY_GLITCH_SPEED, 1)); }
    static void setCustomGlitchSpeedIndex(Context c, int idx) { prefs(c).edit().putInt(KEY_GLITCH_SPEED, clampChoice(idx)).apply(); }
    static int glitchTypeMask(Context c) {
        if (get(c, CAT_GLITCH) != CUSTOM) return GLITCH_MASK_ALL;
        int m = prefs(c).getInt(KEY_GLITCH_MASK, GLITCH_MASK_ALL) & GLITCH_MASK_ALL;
        return m == 0 ? GLITCH_MASK_ALL : m;
    }
    static void setCustomGlitchMask(Context c, int mask) { prefs(c).edit().putInt(KEY_GLITCH_MASK, mask & GLITCH_MASK_ALL).apply(); }
    static boolean glitchSystemWide(Context c) {
        if (get(c, CAT_GLITCH) != CUSTOM) return true;
        return prefs(c).getBoolean(KEY_GLITCH_SYSWIDE, true);
    }
    static void setCustomGlitchSystemWide(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_GLITCH_SYSWIDE, on).apply();
        SystemGlitchService.sync(c);
    }

    // --- System Privacy (independent from Myata Care!) ---
    static boolean blockBackgroundScans(Context c) {
        int m = get(c, CAT_SYS_PRIVACY);
        if (m == QUALITY) return true;
        if (m == FAMILIAR) return false;
        return prefs(c).getBoolean(KEY_PRIV_SCAN, true);
    }
    static boolean blockErrorReports(Context c) {
        int m = get(c, CAT_SYS_PRIVACY);
        if (m == QUALITY) return true;
        if (m == FAMILIAR) return false;
        return prefs(c).getBoolean(KEY_PRIV_ERRORS, true);
    }
    static boolean blockTelemetryDns(Context c) {
        int m = get(c, CAT_SYS_PRIVACY);
        if (m == QUALITY) return true;
        if (m == FAMILIAR) return false;
        return prefs(c).getBoolean(KEY_PRIV_TELEMETRY, true);
    }
    static void setCustomSysPrivacy(Context c, boolean scan, boolean errors, boolean telemetry) {
        prefs(c).edit()
                .putBoolean(KEY_PRIV_SCAN, scan)
                .putBoolean(KEY_PRIV_ERRORS, errors)
                .putBoolean(KEY_PRIV_TELEMETRY, telemetry)
                .apply();
        applySystemPrivacy(c);
    }

    // --- Myata Care & Observation (independent from System Privacy!) ---
    static boolean allowsNotificationRead(Context c) {
        if (!isAiEnabled(c)) return false;
        int m = get(c, CAT_MYATA_CARE);
        if (m == QUALITY) return true;
        if (m == FAMILIAR) return false;
        return prefs(c).getBoolean(KEY_CARE_NOTIF, false);
    }
    static boolean allowsSleepCare(Context c) {
        if (!isAiEnabled(c)) return false;
        int m = get(c, CAT_MYATA_CARE);
        if (m == QUALITY) return true;
        if (m == FAMILIAR) return false;
        return prefs(c).getBoolean(KEY_CARE_SLEEP, false);
    }
    static boolean allowsBatteryCare(Context c) {
        if (!isAiEnabled(c)) return false;
        int m = get(c, CAT_MYATA_CARE);
        if (m == QUALITY) return true;
        if (m == FAMILIAR) return false;
        return prefs(c).getBoolean(KEY_CARE_BATTERY, false);
    }
    static boolean allowsScreenTimeCare(Context c) {
        if (!isAiEnabled(c)) return false;
        int m = get(c, CAT_MYATA_CARE);
        if (m == QUALITY) return true;
        if (m == FAMILIAR) return false;
        return prefs(c).getBoolean(KEY_CARE_SCREEN, false);
    }
    static boolean allowsMorningBrief(Context c) {
        if (!isAiEnabled(c)) return false;
        int m = get(c, CAT_MYATA_CARE);
        if (m == QUALITY) return true;
        if (m == FAMILIAR) return false;
        return prefs(c).getBoolean(KEY_CARE_MORNING, false);
    }
    static boolean isShadowInitiative(Context c) {
        return prefs(c).getBoolean(KEY_CARE_SHADOW, false);
    }
    static void setShadowInitiative(Context c, boolean shadow) {
        prefs(c).edit().putBoolean(KEY_CARE_SHADOW, shadow).apply();
    }
    static void setCustomMyataCare(Context c, boolean notif, boolean sleep, boolean batt, boolean screen, boolean morning) {
        prefs(c).edit()
                .putBoolean(KEY_CARE_NOTIF, notif)
                .putBoolean(KEY_CARE_SLEEP, sleep)
                .putBoolean(KEY_CARE_BATTERY, batt)
                .putBoolean(KEY_CARE_SCREEN, screen)
                .putBoolean(KEY_CARE_MORNING, morning)
                .apply();
        if (!notif) CareListener.clearBuffer();
        CareReceiver.setEnabled(c, notif || sleep || batt || screen || morning);
    }

    static void applySideEffects(Context c, int cat, int value) {
        switch (cat) {
            case CAT_GLITCH:
                AssistantPresence.setGlitchesEnabled(c, value != FAMILIAR);
                SystemGlitchService.sync(c);
                break;
            case CAT_SHADE:
                applyShadeMode(c, value);
                break;
            case CAT_SYS_PRIVACY:
                applySystemPrivacy(c);
                break;
            case CAT_MYATA_CARE:
                if (value == FAMILIAR) {
                    CareListener.clearBuffer();
                    CareReceiver.setEnabled(c, false);
                } else if (value == QUALITY) {
                    CareReceiver.setEnabled(c, true);
                    CareReceiver.ensureScheduled(c);
                }
                break;
            case CAT_AI:
                if (value == CUSTOM) {
                    CareListener.clearBuffer();
                    CareReceiver.setEnabled(c, false);
                    SystemGlitchService.sync(c);
                }
                break;
            case CAT_ADBLOCK:
                if (value == FAMILIAR) {
                    HostsBlocker.setEnabled(c, false);
                    AgentTools.setAdblock(c, false, "adguard");
                } else if (value == QUALITY) {
                    HostsBlocker.applyEffective(c);
                }
                break;
            default:
                break;
        }
    }

    /** Writes 3-way shade mode: 0->dual right(1), 1->single Android(0), 2->dual left(2). */
    static void applyShadeMode(Context c, int shadeChoice) {
        int pulldown = shadeChoice == FAMILIAR ? 0 : (shadeChoice == CUSTOM ? 2 : 1);
        try {
            Settings.Secure.putInt(c.getContentResolver(), "glitchos_shade_mode", pulldown);
        } catch (SecurityException ignored) { }
        try {
            Bundle args = new Bundle();
            args.putString("value", String.valueOf(pulldown));
            c.getContentResolver().call(Uri.parse("content://lineagesettings/system"),
                    "PUT_system", "status_bar_quick_qs_pulldown", args);
        } catch (RuntimeException ignored) { }
    }

    // --- Control Center (SystemUI live Settings.Secure keys) ---
    static boolean isControlCenterVertical(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), "glitchos_cc_vertical", 1) != 0;
    }
    static void setControlCenterVertical(Context c, boolean vertical) {
        try { Settings.Secure.putInt(c.getContentResolver(), "glitchos_cc_vertical", vertical ? 1 : 0); }
        catch (SecurityException ignored) { }
    }
    static int controlCenterColumns(Context c) {
        int v = Settings.Secure.getInt(c.getContentResolver(), "glitchos_cc_columns", 3);
        return v < 2 ? 2 : (v > 4 ? 4 : v);
    }
    static void setControlCenterColumns(Context c, int cols) {
        int v = cols < 2 ? 2 : (cols > 4 ? 4 : cols);
        try { Settings.Secure.putInt(c.getContentResolver(), "glitchos_cc_columns", v); }
        catch (SecurityException ignored) { }
    }
    static boolean isControlCenterFeatured(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), "glitchos_cc_featured", 1) != 0;
    }
    static void setControlCenterFeatured(Context c, boolean featured) {
        try { Settings.Secure.putInt(c.getContentResolver(), "glitchos_cc_featured", featured ? 1 : 0); }
        catch (SecurityException ignored) { }
    }
    static boolean isControlCenterBrightnessPct(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), "glitchos_cc_brightness_pct", 1) != 0;
    }
    static void setControlCenterBrightnessPct(Context c, boolean show) {
        try { Settings.Secure.putInt(c.getContentResolver(), "glitchos_cc_brightness_pct", show ? 1 : 0); }
        catch (SecurityException ignored) { }
    }

    static void applySystemPrivacy(Context c) {
        try {
            int scan = blockBackgroundScans(c) ? 0 : 1;
            Settings.Global.putInt(c.getContentResolver(), "wifi_scan_always_enabled", scan);
            Settings.Global.putInt(c.getContentResolver(), "ble_scan_always_enabled", scan);
        } catch (SecurityException ignored) { }
        try {
            int err = blockErrorReports(c) ? 0 : 1;
            Settings.Secure.putInt(c.getContentResolver(), "send_action_app_error", err);
        } catch (SecurityException ignored) { }
        HostsBlocker.applyEffective(c);
    }
}
