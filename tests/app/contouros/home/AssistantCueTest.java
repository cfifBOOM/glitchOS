package app.contouros.home;

public final class AssistantCueTest {
    private static int count;
    private static void eq(Object actual, Object expected) {
        count++;
        if (!actual.equals(expected)) throw new AssertionError(actual + " != " + expected);
    }

    public static void main(String[] args) {
        // Battery tier mapping
        eq(AssistantCue.batteryTier(-1, false), AssistantCue.BatteryTier.NONE);
        eq(AssistantCue.batteryTier(100, false), AssistantCue.BatteryTier.NONE);
        eq(AssistantCue.batteryTier(100, true), AssistantCue.BatteryTier.FULL_100);
        eq(AssistantCue.batteryTier(99, true), AssistantCue.BatteryTier.NONE);
        eq(AssistantCue.batteryTier(21, false), AssistantCue.BatteryTier.NONE);
        eq(AssistantCue.batteryTier(20, false), AssistantCue.BatteryTier.LOW_20);
        eq(AssistantCue.batteryTier(11, false), AssistantCue.BatteryTier.LOW_20);
        eq(AssistantCue.batteryTier(10, false), AssistantCue.BatteryTier.LOW_10);
        eq(AssistantCue.batteryTier(5, false), AssistantCue.BatteryTier.LOW_5);
        eq(AssistantCue.batteryTier(1, false), AssistantCue.BatteryTier.CRITICAL_1);
        eq(AssistantCue.batteryTier(1, true), AssistantCue.BatteryTier.NONE);

        // Escalation and deduplication without spam
        AssistantCue.BatteryTier last = AssistantCue.BatteryTier.NONE;
        AssistantCue.BatteryTier next = AssistantCue.nextReportedTier(last, 20, false);
        eq(next, AssistantCue.BatteryTier.LOW_20);
        eq(AssistantCue.shouldTriggerBattery(last, next, 20, false), true);
        last = next;

        // Same bucket does not re-trigger
        next = AssistantCue.nextReportedTier(last, 18, false);
        eq(next, AssistantCue.BatteryTier.LOW_20);
        eq(AssistantCue.shouldTriggerBattery(last, next, 18, false), false);

        // Dropping to 10%, 5%, 1% triggers once each
        for (int pct : new int[]{10, 5, 1}) {
            next = AssistantCue.nextReportedTier(last, pct, false);
            eq(AssistantCue.shouldTriggerBattery(last, next, pct, false), true);
            last = next;
            eq(AssistantCue.shouldTriggerBattery(last, AssistantCue.nextReportedTier(last, pct, false), pct, false), false);
        }
        eq(AssistantCue.batterySpeech(AssistantCue.BatteryTier.CRITICAL_1), "1%… помираю.");

        // Slight bounce up to 12% without plugging in does not re-trigger LOW_20
        next = AssistantCue.nextReportedTier(last, 12, false);
        eq(next, AssistantCue.BatteryTier.CRITICAL_1);
        eq(AssistantCue.shouldTriggerBattery(last, next, 12, false), false);

        // Plugging in resets low battery memory, reaching 100% fires FULL_100 once
        last = AssistantCue.nextReportedTier(last, 15, true);
        eq(last, AssistantCue.BatteryTier.NONE);
        next = AssistantCue.nextReportedTier(last, 100, true);
        eq(next, AssistantCue.BatteryTier.FULL_100);
        eq(AssistantCue.shouldTriggerBattery(last, next, 100, true), true);
        last = next;
        eq(AssistantCue.shouldTriggerBattery(last, AssistantCue.nextReportedTier(last, 100, true), 100, true), false);
        // Unplugging resets FULL_100
        eq(AssistantCue.nextReportedTier(last, 100, false), AssistantCue.BatteryTier.NONE);

        // Missed-user gentle hint timing and respect for quiet / away modes
        long t0 = 1_700_000_000_000L;
        long h1 = t0 + 1L * 3600_000L;
        long h2 = t0 + 2L * 3600_000L;
        long h4 = t0 + 4L * 3600_000L;
        long h5 = t0 + 5L * 3600_000L;
        eq(AssistantCue.isMissed(h1, t0, 0, PresenceMode.HERE, false), false);
        eq(AssistantCue.isMissed(h2, t0, 0, PresenceMode.HERE, false), true);
        eq(AssistantCue.isMissed(h2, t0, 0, PresenceMode.HERE, true), false);
        eq(AssistantCue.isMissed(h2, t0, 0, PresenceMode.ALONE, false), false);
        eq(AssistantCue.isMissed(h2, t0, 0, PresenceMode.ASKING, false), false);
        eq(AssistantCue.isMissed(h2, t0, 0, PresenceMode.MAY_OFFER, false), false);
        // Cooldown prevents repeating within 3h
        eq(AssistantCue.isMissed(h4, t0, h2, PresenceMode.HERE, false), false);
        eq(AssistantCue.isMissed(h5, t0, h2, PresenceMode.HERE, false), true);
        eq(AssistantCue.missedTileHint(0).isEmpty(), false);
        eq(AssistantCue.missedGreeting(1).isEmpty(), false);

        System.out.println("PASS: " + count + " battery reaction and missed-hint assertions");
    }
}
