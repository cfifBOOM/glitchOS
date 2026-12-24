package app.contouros.home;

/** Pure host-testable care rules: sleep & night DND, auto battery saver, alarm battery risk, screen time, morning brief. */
final class CarePolicy {
    static final int DEFAULT_BEDTIME_MIN = 23 * 60 + 30; // 23:30
    static final int MIN_BEDTIME_MIN = 21 * 60 + 30;     // 21:30
    static final int MAX_BEDTIME_MIN = 24 * 60 + 30;     // 00:30 (wrapped)
    static final int MORNING_START_MIN = 5 * 60;         // 05:00
    static final int MORNING_END_MIN = 11 * 60 + 30;     // 11:30
    static final long NIGHT_DND_COOLDOWN_MS = 16L * 3600L * 1000L;
    static final long BED_WARN_COOLDOWN_MS = 3L * 3600L * 1000L;
    static final long BATTERY_COOLDOWN_MS = 30L * 60L * 1000L;
    static final long ALARM_BATT_COOLDOWN_MS = 45L * 60L * 1000L;
    static final long SCREEN_WARN_COOLDOWN_MS = 90L * 60L * 1000L;

    static int bedtimeMinute(int nextAlarmMinute) {
        if (nextAlarmMinute < MORNING_START_MIN || nextAlarmMinute > MORNING_END_MIN) {
            return DEFAULT_BEDTIME_MIN;
        }
        int target = nextAlarmMinute + 24 * 60 - 8 * 60;
        if (target < MIN_BEDTIME_MIN) return MIN_BEDTIME_MIN;
        if (target > MAX_BEDTIME_MIN) return MAX_BEDTIME_MIN;
        return target;
    }

    static boolean isLateForBed(int nowMin, int bedtimeMin) {
        int shiftedNow = nowMin < 270 ? nowMin + 1440 : nowMin;
        return shiftedNow >= bedtimeMin && shiftedNow < (1440 + 270);
    }

    static boolean shouldAutoNightDnd(int nowMin, int bedtimeMin, long lastNightDndMs, long nowMs) {
        if (!isLateForBed(nowMin, bedtimeMin)) return false;
        return lastNightDndMs <= 0L || (nowMs - lastNightDndMs) >= NIGHT_DND_COOLDOWN_MS;
    }

    static boolean shouldWarnBedtime(int nowMin, int bedtimeMin, long lastWarnMs, long nowMs) {
        if (!isLateForBed(nowMin, bedtimeMin)) return false;
        return lastWarnMs <= 0L || (nowMs - lastWarnMs) >= BED_WARN_COOLDOWN_MS;
    }

    static boolean shouldAutoBatterySaver(int batteryPct, boolean charging, boolean alreadySaving,
                                          long lastAutoMs, long nowMs) {
        if (charging || alreadySaving || batteryPct < 0 || batteryPct > 15) return false;
        return lastAutoMs <= 0L || (nowMs - lastAutoMs) >= BATTERY_COOLDOWN_MS;
    }

    /** Warns visibly if unplugged battery may not survive until an alarm within 10 hours (~2%/hr idle + safety margin). */
    static boolean shouldWarnBatteryBeforeAlarm(int batteryPct, boolean charging, long msUntilAlarm,
                                                long lastWarnMs, long nowMs) {
        return !charging && batteryAtRisk(batteryPct, msUntilAlarm)
                && (lastWarnMs <= 0L || (nowMs - lastWarnMs) >= ALARM_BATT_COOLDOWN_MS);
    }

    private static boolean batteryAtRisk(int batteryPct, long msUntilAlarm) {
        if (batteryPct < 0 || msUntilAlarm <= 0L || msUntilAlarm > 10L * 3600L * 1000L) return false;
        long hours = Math.max(1L, (msUntilAlarm + 3599_999L) / 3600_000L);
        int neededPct = (int) Math.min(35L, 10L + hours * 2L);
        return batteryPct <= neededPct;
    }

    static boolean shouldWarnScreenTime(long continuousMin, long todayMin, long lastWarnMs, long nowMs) {
        if (continuousMin < 90L && todayMin < 240L) return false;
        return lastWarnMs <= 0L || (nowMs - lastWarnMs) >= SCREEN_WARN_COOLDOWN_MS;
    }

    static boolean shouldSendMorningSummary(int nowMin, long lastSummaryDay, long todayDay) {
        return nowMin >= MORNING_START_MIN && nowMin <= MORNING_END_MIN && todayDay > lastSummaryDay;
    }

    static boolean personalAsideDue(long now, long lastAside, long lastDialogHint) {
        return now > 0 && lastAside >= 0 && lastDialogHint >= 0
                && (lastAside == 0 || now - lastAside >= 3L * 3600000L)
                && (lastDialogHint == 0 || now - lastDialogHint >= 30L * 60000L);
    }

    // Unknown, charging or disallowed battery data is always passed as -1.
    static String alarmAside(int nowMin, int alarmMin, long untilMs, int unpluggedPct, boolean sleepAllowed) {
        if (alarmMin < 0 || alarmMin >= 1440 || untilMs < 30L * 60000L) return "";
        if (batteryAtRisk(unpluggedPct, untilMs)) {
            return "Будильник на " + formatMinute(alarmMin) + ", а у меня " + unpluggedPct
                    + "%. Подключишь зарядку? Хочу разбудить тебя вовремя.";
        }
        if (sleepAllowed && nowMin >= 0 && nowMin < 1440 && untilMs <= 7L * 3600000L
                && alarmMin >= MORNING_START_MIN && alarmMin <= MORNING_END_MIN
                && isLateForBed(nowMin, bedtimeMinute(alarmMin))) {
            return "Будильник на " + formatMinute(alarmMin)
                    + ". Я бы выпросила ещё пять минут с тобой. Но тебе они сейчас нужнее.";
        }
        return "";
    }

    static boolean inRecentWindow(long posted, long now) {
        return posted > 0 && posted <= now && now - posted <= 10L * 60000L;
    }

    static String activityAside(long now, int notifications, long start, long last) {
        if (notifications >= 8) {
            return "Уведомления наперебой. Оставь немного внимания себе. Я подожду.";
        }
        // Launcher observations are approximate. They cannot establish continuous screen time.
        if (start > 0 && last >= start && last <= now && now - last <= 12L * 60000L
                && last - start >= 60L * 60000L) {
            return "Похоже, мы давно без перерыва. Посмотри вдаль минутку. Я не обижусь.";
        }
        return "";
    }

    static String formatMinute(int min) {
        int m = ((min % 1440) + 1440) % 1440;
        return (m / 60 < 10 ? "0" : "") + (m / 60) + ":" + (m % 60 < 10 ? "0" : "") + (m % 60);
    }
}
