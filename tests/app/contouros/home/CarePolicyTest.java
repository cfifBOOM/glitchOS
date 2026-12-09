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

        System.out.println("PASS: CarePolicy bedtime, night DND, auto battery saver, screen time and morning brief");
    }
}
