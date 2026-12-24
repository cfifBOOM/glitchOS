package app.contouros.home;

public final class CarePolicyTest {
    public static void main(String[] args) {
        // 1. Bedtime derived from morning alarm (8h sleep target, clamped to 21:30..00:30)
        if (CarePolicy.bedtimeMinute(7 * 60 + 30) != 23 * 60 + 30)
            throw new AssertionError("7:30 alarm -> 23:30 bedtime");
        if (CarePolicy.bedtimeMinute(6 * 60) != 22 * 60)
            throw new AssertionError("6:00 alarm -> 22:00 bedtime");
        if (CarePolicy.bedtimeMinute(5 * 60) != 21 * 60 + 30)
            throw new AssertionError("5:00 alarm should clamp to 21:30");
        if (CarePolicy.bedtimeMinute(10 * 60) != 24 * 60 + 30)
            throw new AssertionError("10:00 alarm should clamp to 00:30");
        if (CarePolicy.bedtimeMinute(-1) != CarePolicy.DEFAULT_BEDTIME_MIN)
            throw new AssertionError("No alarm -> default 23:30");

        // 2. Late-for-bed window wraps past midnight cleanly
        int bed = CarePolicy.bedtimeMinute(7 * 60 + 30); // 23:30
        if (CarePolicy.isLateForBed(23 * 60, bed)) throw new AssertionError("23:00 is not late");
        if (!CarePolicy.isLateForBed(23 * 60 + 45, bed)) throw new AssertionError("23:45 is late");
        if (!CarePolicy.isLateForBed(1 * 60 + 30, bed)) throw new AssertionError("01:30 is late");
        if (CarePolicy.isLateForBed(6 * 60, bed)) throw new AssertionError("06:00 is morning, not late");

        // 3. Cooldowns prevent spam
        long now = 1_000_000_000L;
        if (!CarePolicy.shouldAutoNightDnd(23 * 60 + 40, bed, 0L, now))
            throw new AssertionError("First night DND must trigger");
        if (CarePolicy.shouldAutoNightDnd(23 * 60 + 50, bed, now, now + 600_000L))
            throw new AssertionError("Night DND cooldown must block repeat");
        if (!CarePolicy.shouldAutoBatterySaver(15, false, false, 0L, now))
            throw new AssertionError("15% unplugged should enable battery saver");
        if (CarePolicy.shouldAutoBatterySaver(15, true, false, 0L, now))
            throw new AssertionError("Charging must not trigger battery saver");
        if (CarePolicy.shouldAutoBatterySaver(15, false, true, 0L, now))
            throw new AssertionError("Already saving must not repeat");

        // 4. Screen time & morning brief
        if (CarePolicy.shouldWarnScreenTime(45, 120, 0L, now))
            throw new AssertionError("Short session must not warn");
        if (!CarePolicy.shouldWarnScreenTime(95, 120, 0L, now))
            throw new AssertionError("95m continuous session should warn");
        if (!CarePolicy.shouldSendMorningSummary(8 * 60, 2026333L, 2026334L))
            throw new AssertionError("Morning summary must trigger once per day");
        if (CarePolicy.shouldSendMorningSummary(8 * 60, 2026334L, 2026334L))
            throw new AssertionError("Morning summary must not repeat same day");
        if (CarePolicy.shouldSendMorningSummary(14 * 60, 2026333L, 2026334L))
            throw new AssertionError("Afternoon must not send morning summary");

        // 5. Battery-before-alarm warning (Decisions §6 / Master Spec §4)
        long fiveHoursMs = 5L * 3600000L;
        if (!CarePolicy.shouldWarnBatteryBeforeAlarm(20, false, fiveHoursMs, 0L, now))
            throw new AssertionError("20% unplugged with alarm in 5h must warn");
        if (CarePolicy.shouldWarnBatteryBeforeAlarm(20, true, fiveHoursMs, 0L, now))
            throw new AssertionError("Charging must not warn before alarm");
        if (CarePolicy.shouldWarnBatteryBeforeAlarm(65, false, fiveHoursMs, 0L, now))
            throw new AssertionError("65% unplugged is plenty for 5h and must not warn");
        if (CarePolicy.shouldWarnBatteryBeforeAlarm(20, false, 15L * 3600000L, 0L, now))
            throw new AssertionError("Alarm 15h away is outside overnight window");
        if (CarePolicy.shouldWarnBatteryBeforeAlarm(20, false, fiveHoursMs, now, now + 30L * 60000L))
            throw new AssertionError("Cooldown must prevent repeat alarm-battery warning");

        personalAsides(now);
        System.out.println("PASS: CarePolicy bedtime, night DND, battery-before-alarm, auto battery saver, screen time, morning brief and personal asides");
    }

    private static void personalAsides(long now) {
        long minute = 60_000L, hour = 60 * minute;
        if (!CarePolicy.personalAsideDue(now, 0, 0)
                || !CarePolicy.personalAsideDue(now, now - 3 * hour, now - 30 * minute)
                || CarePolicy.personalAsideDue(now, now - 3 * hour + 1, 0)
                || CarePolicy.personalAsideDue(now, 0, now - 30 * minute + 1)
                || CarePolicy.personalAsideDue(now, now + 1, 0)
                || CarePolicy.personalAsideDue(now, 0, now + 1))
            throw new AssertionError("Separate cooldowns, including clock rollback");

        int night = 2 * 60, morning = 7 * 60;
        String low = CarePolicy.alarmAside(night, morning, 5 * hour, 20, true);
        if (!low.contains("07:00") || !low.contains("20%")
                || !low.equals(CarePolicy.alarmAside(night, morning, 5 * hour, 20, false)))
            throw new AssertionError("Actual low battery takes precedence");
        String sleep = CarePolicy.alarmAside(night, morning, 5 * hour, -1, true);
        if (!sleep.contains("07:00") || sleep.contains("%")
                || !sleep.equals(CarePolicy.alarmAside(night, morning, 5 * hour, 21, true)))
            throw new AssertionError("Sleep aside independent of battery access");
        if (!CarePolicy.alarmAside(night, morning, 5 * hour, -1, false).isEmpty()
                || !CarePolicy.alarmAside(night, -1, 5 * hour, 4, true).isEmpty()
                || !CarePolicy.alarmAside(night, morning, -hour, 4, true).isEmpty()
                || !CarePolicy.alarmAside(night, morning, 12 * hour, 4, true).isEmpty()
                || !CarePolicy.alarmAside(night, morning, 29 * minute, 4, true).isEmpty()
                || !CarePolicy.alarmAside(night, 4 * 60, 2 * hour, -1, true).isEmpty()
                || !CarePolicy.alarmAside(5 * 60, morning, 2 * hour, -1, true).isEmpty()
                || !CarePolicy.alarmAside(23 * 60, morning, 8 * hour, -1, true).isEmpty())
            throw new AssertionError("No guessed alarms or unsupported sleep nudges");

        if (!CarePolicy.inRecentWindow(now - 10 * minute, now)
                || CarePolicy.inRecentWindow(now - 10 * minute - 1, now)
                || CarePolicy.inRecentWindow(now + 1, now)
                || CarePolicy.inRecentWindow(0, now))
            throw new AssertionError("Only valid notification timestamps count");
        String burst = CarePolicy.activityAside(now, 8, 0, 0);
        String session = CarePolicy.activityAside(now, 7, now - hour, now);
        if (burst.isEmpty() || session.isEmpty() || session.equals(burst)
                || !burst.equals(CarePolicy.activityAside(now, 8, now - hour, now))
                || !CarePolicy.activityAside(now, 7, 0, now).isEmpty()
                || !CarePolicy.activityAside(now, 0, now - hour + 1, now).isEmpty()
                || !CarePolicy.activityAside(now, 0, now - 2 * hour, now - 13 * minute).isEmpty()
                || !CarePolicy.activityAside(now, 0, now - 2 * hour, now + 1).isEmpty())
            throw new AssertionError("Ignore short, missing, stale and future sessions");
    }
}
