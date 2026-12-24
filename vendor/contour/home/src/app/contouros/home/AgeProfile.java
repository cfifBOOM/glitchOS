package app.contouros.home;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent age profile, content-safety preferences, and adaptive age estimation for Myata.
 */
final class AgeProfile {
    private static final String PREFS = "glitchos_age_v1";
    private static final String KEY_AGE = "user_age";
    private static final String KEY_AUTO = "auto_adjust_age";
    private static final String KEY_LOCKED = "manual_lock";
    private static final String KEY_BLOCK_PROFANITY_ADULT = "block_profanity_adult";
    private static final String KEY_REASON = "last_age_reason";

    private AgeProfile() { }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static int age(Context c) {
        return AgePolicy.clampAge(prefs(c).getInt(KEY_AGE, AgePolicy.DEFAULT_AGE));
    }

    static boolean isAutoAdjust(Context c) {
        return !isLocked(c) && prefs(c).getBoolean(KEY_AUTO, true);
    }

    static boolean isLocked(Context c) {
        return prefs(c).getBoolean(KEY_LOCKED, false);
    }

    static boolean blockProfanityAlways(Context c) {
        return age(c) < 18 || prefs(c).getBoolean(KEY_BLOCK_PROFANITY_ADULT, false);
    }

    static String lastReason(Context c) {
        return prefs(c).getString(KEY_REASON, "По умолчанию (безопасный режим 13–17)");
    }

    static void setAgeManual(Context c, int age, String reason) {
        int clamped = AgePolicy.clampAge(age);
        prefs(c).edit()
                .putInt(KEY_AGE, clamped)
                .putString(KEY_REASON, reason == null || reason.isEmpty() ? "Задано вручную" : reason)
                .apply();
    }

    static void setAutoAdjust(Context c, boolean auto) {
        prefs(c).edit().putBoolean(KEY_AUTO, auto).apply();
    }

    static void setLocked(Context c, boolean locked) {
        prefs(c).edit().putBoolean(KEY_LOCKED, locked).apply();
    }

    static void setBlockProfanityAdult(Context c, boolean block) {
        prefs(c).edit().putBoolean(KEY_BLOCK_PROFANITY_ADULT, block).apply();
    }

    /**
     * Analyzes user chat text and automatically edits stored age when auto-adjust is enabled
     * and not locked manually.
     */
    static boolean observeUserMessage(Context c, String userText) {
        if (!isAutoAdjust(c) || userText == null || userText.trim().isEmpty()) return false;
        int cur = age(c);
        AgePolicy.Analysis res = AgePolicy.analyzeUserMessage(userText, cur);
        if (res == null || res.detectedAge == cur) return false;
        prefs(c).edit()
                .putInt(KEY_AGE, AgePolicy.clampAge(res.detectedAge))
                .putString(KEY_REASON, "Автоанализ: " + res.reason)
                .apply();
        return true;
    }

    static String sanitizeHistory(Context c, String text) {
        return AgePolicy.sanitizeLearnedHistory(text, age(c), blockProfanityAlways(c));
    }

    static String filterOutput(Context c, String text) {
        return AgePolicy.filterAssistantOutput(text, age(c), blockProfanityAlways(c));
    }

    static String promptRule(Context c) {
        return AgePolicy.systemPromptRule(age(c), blockProfanityAlways(c));
    }

    static String summary(Context c) {
        int a = age(c);
        return a + " лет · " + AgePolicy.tierLabel(a)
                + (isLocked(c) ? " · замок" : (isAutoAdjust(c) ? " · автоанализ вкл" : " · вручную"));
    }
}
