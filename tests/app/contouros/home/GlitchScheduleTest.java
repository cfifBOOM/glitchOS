package app.contouros.home;

import java.util.HashSet;
import java.util.Set;

public final class GlitchScheduleTest {
    public static void main(String[] args) {
        Set<Integer> seen = new HashSet<>();
        int prev = -1;
        long prevStart = -1;
        long minGap = Long.MAX_VALUE;
        long maxGap = 0;
        for (int i = 0; i < 48; i++) {
            long start = GlitchSchedule.eventStartMs(i);
            int type = GlitchSchedule.typeForEvent(i);
            if (type < 0 || type >= GlitchSchedule.TYPE_COUNT) {
                throw new AssertionError("Invalid type " + type);
            }
            if (type == prev) {
                throw new AssertionError("Consecutive repeat at event " + i + ": " + type);
            }
            if (prevStart >= 0) {
                long gap = start - prevStart;
                if (gap < minGap) minGap = gap;
                if (gap > maxGap) maxGap = gap;
            }
            GlitchSchedule.Burst b = GlitchSchedule.activeAt(start + 40L);
            if (b == null || b.type != type) {
                throw new AssertionError("Missing active burst at event " + i);
            }
            seen.add(type);
            prev = type;
            prevStart = start;
        }
        if (seen.size() != GlitchSchedule.TYPE_COUNT) {
            throw new AssertionError("Expected all 6 glitch types, got " + seen.size());
        }
        if (minGap < 3000L || maxGap < 240000L || maxGap > 305000L) {
            throw new AssertionError("Expected organic 4s..300s gaps, got " + minGap + ".." + maxGap);
        }
        System.out.println("PASS: 48 organic bursts (" + (minGap / 1000L) + "s.." + (maxGap / 1000L)
                + "s gaps), all 6 types, zero repeats");
    }
}
