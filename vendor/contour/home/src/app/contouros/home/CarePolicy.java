package app.contouros.home;

/** Pure host-testable care rules: sleep & night DND, auto battery saver, screen time, morning brief. */
final class CarePolicy {
    static final int DEFAULT_BEDTIME_MIN = 23 * 60 + 30; // 23:30
    static final int MIN_BEDTIME_MIN = 21 * 60 + 30;     // 21:30
    static final int MAX_BEDTIME_MIN = 24 * 60 + 30;     // 00:30 (wrapped)
    static final int MORNING_START_MIN = 5 * 60;         // 05:00
    static final int MORNING_END_MIN = 11 * 60 + 30;     // 11:30
    static final long NIGHT_DND_COOLDOWN_MS = 16L * 3600L * 1000L;
    static final long BED_WARN_COOLDOWN_MS = 3L * 3600L * 1000L;
    static final long BATTERY_COOLDOWN_MS = 30L * 60L * 1000L;
    static final long SCREEN_WARN_COOLDOWN_MS = 90L * 60L * 1000L;

    /** Recommended bedtime in minutes from 00:00 (may be >= 1440 for after-midnight 00:00..00:30). */
    static int bedtimeMinute(int nextAlarmMinute) {
        if (nextAlarmMinute < MORNING_START_MIN || nextAlarmMinute > MORNING_END_MIN) {
            return DEFAULT_BEDTIME_MIN;
        }
        int target = nextAlarmMinute + 24 * 60 - 8 * 60; // 8h before morning alarm
        if (target < MIN_BEDTIME_MIN) return MIN_BEDTIME_MIN;
        if (target > MAX_BEDTIME_MIN) return MAX_BEDTIME_MIN;
        return target;
    }

    /** True if current minute-of-day (0..1439) is at or past bedtime until 04:30. */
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

    static boolean shouldWarnScreenTime(long continuousMin, long todayMin, long lastWarnMs, long nowMs) {
        if (continuousMin < 90L && todayMin < 240L) return false;
        return lastWarnMs <= 0L || (nowMs - lastWarnMs) >= SCREEN_WARN_COOLDOWN_MS;
    }

    static boolean shouldSendMorningSummary(int nowMin, long lastSummaryDay, long todayDay) {
        return nowMin >= MORNING_START_MIN && nowMin <= MORNING_END_MIN && todayDay > lastSummaryDay;
    }

    /** Formats a bedtimeMinute (possibly >= 1440) as HH:MM. */
    static String formatMinute(int min) {
        int m = ((min % 1440) + 1440) % 1440;
        return (m / 60 < 10 ? "0" : "") + (m / 60) + ":" + (m % 60 < 10 ? "0" : "") + (m % 60);
    }
}
