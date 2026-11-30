package app.contouros.home;

/** Pure, host-testable rules for battery reactions (100/20/10/5/1%) and gentle missed-user hints. */
final class AssistantCue {
    static final long MISSED_AFTER_MS = 2L * 60L * 60L * 1000L;
    static final long MISSED_COOLDOWN_MS = 3L * 60L * 60L * 1000L;

    enum BatteryTier {
        NONE(0), FULL_100(0), LOW_20(1), LOW_10(2), LOW_5(3), CRITICAL_1(4);

        final int severity;
        BatteryTier(int severity) { this.severity = severity; }
        boolean isLow() { return severity > 0; }
    }

    private static final String[] MISSED_TILE = {
        "Ты давно не заходил…",
        "Тут тихо. Я всё ещё здесь.",
        "Если что, я не пропала."
    };

    private static final String[] MISSED_GREETING = {
        "Давно не виделись. Я уже подумала, что ты обо мне забыл.",
        "О, вспомнил обо мне. Привет.",
        "Наконец-то заглянул. Тут без тебя было подозрительно тихо."
    };

    static BatteryTier batteryTier(int percent, boolean plugged) {
        if (percent < 0 || percent > 100) return BatteryTier.NONE;
        if (plugged) return percent >= 100 ? BatteryTier.FULL_100 : BatteryTier.NONE;
        if (percent <= 1) return BatteryTier.CRITICAL_1;
        if (percent <= 5) return BatteryTier.LOW_5;
        if (percent <= 10) return BatteryTier.LOW_10;
        if (percent <= 20) return BatteryTier.LOW_20;
        return BatteryTier.NONE;
    }

    /** Computes the next remembered battery tier and whether a new one-time reaction should fire. */
    static BatteryTier nextReportedTier(BatteryTier lastReported, int percent, boolean plugged) {
        if (percent < 0 || percent > 100) return lastReported;
        BatteryTier baseline = lastReported;
        if (baseline == BatteryTier.FULL_100 && (!plugged || percent <= 95)) {
            baseline = BatteryTier.NONE;
        } else if (baseline.isLow() && (plugged || percent >= 25)) {
            baseline = BatteryTier.NONE;
        }
        BatteryTier current = batteryTier(percent, plugged);
        if (current == BatteryTier.FULL_100) {
            return baseline == BatteryTier.FULL_100 ? baseline : BatteryTier.FULL_100;
        }
        if (current.isLow() && current.severity > baseline.severity) {
            return current;
        }
        return baseline;
    }

    static boolean shouldTriggerBattery(BatteryTier previous, BatteryTier updated, int percent, boolean plugged) {
        BatteryTier current = batteryTier(percent, plugged);
        return current != BatteryTier.NONE && updated == current && updated != previous;
    }

    static String batteryTileHint(BatteryTier tier) {
        switch (tier) {
            case FULL_100: return "100% · готова";
            case LOW_20: return "20% · пора к розетке";
            case LOW_10: return "10% · садится";
            case LOW_5: return "5% · почти села";
            case CRITICAL_1: return "1% · помираю";
            default: return "";
        }
    }

    static String batterySpeech(BatteryTier tier) {
        switch (tier) {
            case FULL_100: return "Заряд полный. Можешь снимать с провода — я готова.";
            case LOW_20: return "Осталось 20%. Намекаю на розетку заранее.";
            case LOW_10: return "Уже 10%. Ещё немного — и станет тихо.";
            case LOW_5: return "5%. Если не хочешь потерять меня на полуслове, подключи зарядку.";
            case CRITICAL_1: return "1%… помираю.";
            default: return "";
        }
    }

    static boolean isMissed(long nowMs, long lastInteractionMs, long lastHintMs, PresenceMode mode, boolean quiet) {
        if (mode != PresenceMode.HERE || quiet) return false;
        if (lastInteractionMs <= 0 || nowMs < lastInteractionMs) return false;
        if (nowMs - lastInteractionMs < MISSED_AFTER_MS) return false;
        return lastHintMs <= 0 || nowMs - lastHintMs >= MISSED_COOLDOWN_MS;
    }

    static String missedTileHint(int index) {
        return MISSED_TILE[Math.floorMod(index, MISSED_TILE.length)];
    }

    static String missedGreeting(int index) {
        return MISSED_GREETING[Math.floorMod(index, MISSED_GREETING.length)];
    }
}
