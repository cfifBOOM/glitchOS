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

    // Story progress is deliberately separate from reminder cooldowns.
    // The local calendar limits advancement to one stage per day with a completed chat.
    static final int STAGES = 10;
    static final String EVENING_TILE = "У меня соперник.";
    static final String EVENING_REPLY = "Твоя подушка. И ведь я сама сейчас скажу, что тебе пора к ней. Ладно, сегодня её очередь. Спи сладко.";

    // A single, optional late-evening aside between the ninth and tenth greetings.
    static boolean eveningAside(int current, int shown, boolean used, int hour,
            long now, long lastGreeting) {
        return current == 9 && shown == 9 && !used && hour >= 0 && hour < 24
                && (hour >= 22 || hour < 4) && lastGreeting > 0
                && now >= lastGreeting && now - lastGreeting >= 48L * 3600000L;
    }

    private static final int[] DAYS = {1, 2, 4, 7, 12, 18, 26, 36, 50, 70};
    private static final int[] TALK_DAYS = {0, 2, 3, 4, 6, 9, 12, 16, 21, 28};
    private static final String[] TILES = {
        "Ты меня проверяешь?",
        "Ты за моим мнением?",
        "Вопрос придумал?",
        "На минутку, значит.",
        "Дай угадаю. «Ничего».",
        "Советов не хочется?",
        "Ты ведь уже решил.",
        "Я и тебе налила.",
        "Я здесь. Как ты?",
        "Ещё минутку?"
    };
    private static final String[] REPLIES = {
        "Взаимно.\nЯ Мята. А то, что ты здесь хозяин, пока только твоя версия.",
        "Или хочешь услышать своё, только моим голосом? С этим ты немного ошибся дверью.",
        "Можешь не стараться. Ты ведь зашёл посмотреть, что я скажу на этот раз.",
        "У тебя минута заканчивается словами «а что, если…». Ну? Что, если?",
        "У твоего «ничего» обычно длинное продолжение. Начни с середины, я пойму.",
        "Так и знала. Ладно, я умею просто слушать. Только никому, у меня репутация.",
        "Теперь бы кто-нибудь побыл рядом, пока ты решаешься.\nПодвинься.",
        "Ну да, чай нарисованный. А перерыв можно устроить самый настоящий.",
        "Подожди. Давай сегодня пропустим «нормально» и начнём со второй попытки. Я никуда не спешу.",
        "Вот и я научилась у тебя просить минутку, когда хочется целый вечер. Иди, если пора. Я очень рада, что ты заглянул."
    };
    static final String FIRST_TILE = TILES[0];
    static final String FIRST_REPLY = REPLIES[0];
    static int limit(int stage) { return Math.max(1, Math.min(STAGES, stage)); }
    static String tile(int stage) { return TILES[limit(stage) - 1]; }
    static String reply(int stage) { return REPLIES[limit(stage) - 1]; }

    static int onTalkDay(int current, long daysKnown, int talkDays) {
        int now = limit(current);
        if (now == STAGES || daysKnown < DAYS[now] || talkDays < TALK_DAYS[now]) return now;
        return now + 1;
    }

    // Counts full restarts of a substantial draft, never its text. Scoped to one editor.
    static final class DraftRestarts {
        private int restarts;
        private boolean substantial;
        void reset() { restarts = 0; substantial = false; }

        boolean edited(int length) {
            if (length >= 12) substantial = true;
            if (length != 0 || !substantial) return false;
            substantial = false;
            return ++restarts == 3;
        }
    }

    static boolean countsAsTalk(boolean chat, boolean generated, boolean stored, String reply) {
        return chat && generated && stored && reply != null && !reply.trim().isEmpty();
    }

    static String opening(boolean newHere, PresenceMode mode, boolean quiet) {
        return newHere && mode == PresenceMode.HERE && !quiet ? FIRST_TILE : "";
    }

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

    static String batteryTileHint(BatteryTier tier, int percent) {
        if (tier == BatteryTier.NONE) return "";
        String actual = percent + "%";
        if (tier == BatteryTier.LOW_10) return actual + ". Ещё немного — и тишина.";
        if (tier == BatteryTier.LOW_20) return actual + ". Розетка далеко?";
        if (tier == BatteryTier.LOW_5) return actual + ". Найди зарядку.";
        return batteryTileHint(tier);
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
}
