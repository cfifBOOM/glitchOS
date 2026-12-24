package app.contouros.home;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A likelihood from recurring lock periods, never an identity or physiological observation. */
final class SleepPattern {
    static final long MIN = 60000L, HOUR = 60L * MIN;
    private static final long MAX_GAP = 10L * HOUR;
    private final ZoneId zone;
    private final List<long[]> nights = new ArrayList<>();
    private long lockedAt, previous;
    private boolean invalid;

    SleepPattern(ZoneId zone) { this.zone = zone; }

    void lock(long at) {
        if (!valid(at)) return;
        if (lockedAt == 0) lockedAt = at;
    }

    void unlock(long at) {
        if (!valid(at)) return;
        long duration = at - lockedAt;
        if (lockedAt > 0 && duration >= 6L * HOUR && duration <= MAX_GAP) {
            nights.add(new long[]{lockedAt, at});
        }
        lockedAt = 0;
    }

    void interrupt(long at) { if (valid(at)) lockedAt = 0; }

    private boolean valid(long at) {
        if (at <= 0 || at < previous) invalid = true;
        previous = at;
        return !invalid;
    }

    private ZonedDateTime local(long ms) { return Instant.ofEpochMilli(ms).atZone(zone); }
    private int minute(long ms) { return local(ms).toLocalTime().toSecondOfDay() / 60; }

    boolean likely(long now, boolean lockedNow, long observedAlarm) {
        if (!lockedNow || invalid || previous > now || lockedAt <= 0
                || now - lockedAt < 30L * MIN || now - lockedAt > MAX_GAP) return false;
        // Treat the recorded alarm as the end of this sleep window, even while still locked.
        if (observedAlarm > lockedAt && now >= observedAlarm) return false;
        int start = minute(lockedAt);
        Set<Long> days = new HashSet<>();
        int similar = 0;
        for (long[] n : nights) {
            long end = n[1];
            if (n[0] < now - 14L * 24L * HOUR || end > lockedAt) continue;
            int delta = Math.abs(start - minute(n[0]));
            if (Math.min(delta, 1440 - delta) > 75) continue;
            long day = local(n[0]).toLocalDate().toEpochDay();
            if (!days.add(day)) continue;
            long elapsed = now - lockedAt;
            if (elapsed < end - n[0]) similar++;
        }
        return similar >= 3 && similar * 3 >= 2 * days.size();
    }

    /** Automatic requests may advance a future alarm, never postpone or cancel one. */
    static boolean validWake(long now, long wake, long event, long nextAlarm, ZoneId zone) {
        if (wake < now + 5L * MIN || wake >= event || event - now > 24L * HOUR
                || (nextAlarm > now && nextAlarm <= wake)) return false;
        return OfflineCommand.stockMinute(wake, now, zone) == wake;
    }
}
