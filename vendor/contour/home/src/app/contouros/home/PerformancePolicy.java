package app.contouros.home;

import java.util.Locale;

/**
 * Pure host-testable policy for per-app hardware CPU scaling (no Android Battery Saver,
 * zero impact on notifications, background sync, GPS, vibration, or animations).
 */
final class PerformancePolicy {
    static final String MODE_AUTO = "auto";
    static final String PROFILE_MAX = "max";
    static final String PROFILE_BALANCED = "balanced";
    static final String PROFILE_ECO = "eco";

    private static final String[] GAME_PREFIXES = {
        "com.mihoyo.", "com.hoyoverse.", "com.tencent.ig", "com.pubg.", "com.activision.",
        "com.supercell.", "com.roblox.", "com.mojang.", "com.epicgames.", "com.dts.freefire",
        "com.axlebolt.", "com.riotgames.", "com.wargaming.", "com.gaijinent.", "com.ea.game.",
        "com.gameloft.", "com.rockstargames.", "com.blizzard.", "com.netease.", "com.nekki."
    };

    private static final String[] LIGHT_ECO_PREFIXES = {
        "org.telegram.", "com.radolyn.ayugram", "com.whatsapp", "com.viber.", "org.thoughtcrime.securesms",
        "org.readera", "com.flyersoft.moonreader", "com.fbreader", "org.koreader.",
        "com.google.android.keep", "md.obsidian", "com.simplemobiletools.notes",
        "com.android.deskclock", "com.google.android.deskclock", "com.android.calculator2",
        "com.spotify.music", "ru.yandex.music", "com.maxmpz.audioplayer"
    };

    private PerformancePolicy() { }

    static String normalizeMode(String raw) {
        if (raw == null) return MODE_AUTO;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (PROFILE_MAX.equals(s) || "game".equals(s) || "games".equals(s) || "high".equals(s)) return PROFILE_MAX;
        if (PROFILE_ECO.equals(s) || "low".equals(s) || "quiet".equals(s) || "save".equals(s)) return PROFILE_ECO;
        if (PROFILE_BALANCED.equals(s) || "normal".equals(s) || "std".equals(s) || "default".equals(s)) return PROFILE_BALANCED;
        return MODE_AUTO;
    }

    static String normalizeAppOverride(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (MODE_AUTO.equals(s)) return "";
        if (PROFILE_MAX.equals(s) || PROFILE_BALANCED.equals(s) || PROFILE_ECO.equals(s)) return s;
        return "";
    }

    static boolean isKnownGamePackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        String p = pkg.toLowerCase(Locale.ROOT);
        if (p.contains(".game.") || p.endsWith(".game") || p.contains("minecraft") || p.contains("standoff")) {
            return true;
        }
        for (int i = 0; i < GAME_PREFIXES.length; i++) {
            if (p.startsWith(GAME_PREFIXES[i])) return true;
        }
        return false;
    }

    static boolean isKnownLightEcoPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        String p = pkg.toLowerCase(Locale.ROOT);
        for (int i = 0; i < LIGHT_ECO_PREFIXES.length; i++) {
            if (p.startsWith(LIGHT_ECO_PREFIXES[i])) return true;
        }
        return false;
    }

    static String resolveProfile(String globalMode, String appOverride, String pkg,
            boolean isAndroidGameCategory, boolean localLlmActive, boolean screenOn) {
        if (localLlmActive) return PROFILE_MAX;
        if (!screenOn) return PROFILE_BALANCED;
        String mode = normalizeMode(globalMode);
        if (!MODE_AUTO.equals(mode)) return mode;
        String ov = normalizeAppOverride(appOverride);
        if (!ov.isEmpty()) return ov;
        if (isAndroidGameCategory || isKnownGamePackage(pkg)) return PROFILE_MAX;
        if (isKnownLightEcoPackage(pkg)) return PROFILE_ECO;
        return PROFILE_BALANCED;
    }

    static String modeLabelRu(String mode) {
        String m = normalizeMode(mode);
        if (PROFILE_MAX.equals(m)) return "Максимум (2.80 ГГц)";
        if (PROFILE_ECO.equals(m)) return "Эко-мощность (1.54 ГГц)";
        if (PROFILE_BALANCED.equals(m)) return "Стандарт";
        return "Авто Мяты (Игры=Макс / Лёгкие=Эко)";
    }

    static String profileShortRu(String profile) {
        if (PROFILE_MAX.equals(profile)) return "Макс";
        if (PROFILE_ECO.equals(profile)) return "Эко";
        return "Стандарт";
    }
}
