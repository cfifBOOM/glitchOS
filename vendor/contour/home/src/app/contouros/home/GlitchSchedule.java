package app.contouros.home;

/** Pure host-testable scheduler for 6 varied glitch bursts with uneven 0.5..60 s gaps. */
final class GlitchSchedule {
    static final int TYPE_SCANLINE_TEAR = 0;
    static final int TYPE_CRT_ROLL = 1;
    static final int TYPE_SIGNAL_FLICKER = 2;
    static final int TYPE_DATA_BLOCKS = 3;
    static final int TYPE_EDGE_SHIFT = 4;
    static final int TYPE_WHISPER_HEX = 5;
    static final int TYPE_COUNT = 6;

    // 12 irregular cumulative offsets (ms) strictly inside 0.5..60 s gaps (worst-case ±250ms jitter => 550ms..59500ms)
    static final long MACRO_MS = 251650L;
    private static final long[] BASE_OFFSETS = {
        1050L, 42050L, 45250L, 104250L, 116750L, 117900L,
        144900L, 151300L, 200300L, 202100L, 235100L, 250600L
    };

    static final class Burst {
        final int type;
        final long elapsedMs;
        final long durationMs;
        final long seed;

        Burst(int type, long elapsedMs, long durationMs, long seed) {
            this.type = type;
            this.elapsedMs = elapsedMs;
            this.durationMs = durationMs;
            this.seed = seed;
        }
    }

    static long hash(long n) {
        long x = n ^ 0x5bf03635L;
        x = (x ^ (x >>> 16)) * 0x45d9f3bL;
        x = (x ^ (x >>> 16)) * 0x45d9f3bL;
        return Math.abs(x ^ (x >>> 16));
    }

    private static int[] cycleOrder(long cycle) {
        int[] order = {0, 1, 2, 3, 4, 5};
        long h = hash(cycle * 97L + 13L);
        for (int i = TYPE_COUNT - 1; i > 0; i--) {
            int j = (int) (Math.abs(h + i * 31L) % (i + 1));
            h = hash(h + i);
            int tmp = order[i];
            order[i] = order[j];
            order[j] = tmp;
        }
        return order;
    }

    static int typeForEvent(long eventIndex) {
        if (eventIndex < 0) return 0;
        long cycle = eventIndex / TYPE_COUNT;
        int idx = (int) (eventIndex % TYPE_COUNT);
        int[] order = cycleOrder(cycle);
        if (cycle > 0) {
            int prevLast = cycleOrder(cycle - 1L)[TYPE_COUNT - 1];
            if (order[0] == prevLast) {
                int tmp = order[0];
                order[0] = order[1];
                order[1] = tmp;
            }
        }
        return order[idx];
    }

    static long durationForType(int type) {
        switch (type) {
            case TYPE_CRT_ROLL: return 420L;
            case TYPE_SIGNAL_FLICKER: return 290L;
            case TYPE_WHISPER_HEX: return 260L;
            case TYPE_DATA_BLOCKS: return 240L;
            case TYPE_EDGE_SHIFT: return 210L;
            default: return 260L;
        }
    }

    static long eventStartMs(long eventIndex) {
        long macro = eventIndex / BASE_OFFSETS.length;
        int local = (int) (eventIndex % BASE_OFFSETS.length);
        long jitter = (hash(eventIndex * 43L + 5L) % 501L) - 250L;
        return macro * MACRO_MS + BASE_OFFSETS[local] + jitter;
    }

    static Burst activeAt(long uptimeMs) {
        return activeAt(uptimeMs, 1000, 0x3F);
    }

    static Burst activeAt(long uptimeMs, int speedScalePermille, int allowedTypesMask) {
        if (uptimeMs < 0) return null;
        int scale = Math.max(250, Math.min(4000, speedScalePermille));
        int mask = allowedTypesMask & 0x3F;
        if (mask == 0) return null;
        long scaledTime = scale == 1000 ? uptimeMs : (uptimeMs * 1000L) / scale;
        long macro = scaledTime / MACRO_MS;
        long baseIdx = macro * BASE_OFFSETS.length;
        for (int i = -1; i <= BASE_OFFSETS.length; i++) {
            long idx = baseIdx + i;
            if (idx < 0) continue;
            long start = eventStartMs(idx);
            int type = typeForEvent(idx);
            if ((mask & (1 << type)) == 0) continue;
            long dur = durationForType(type);
            long elapsed = scaledTime - start;
            if (elapsed >= 0 && elapsed < dur) {
                return new Burst(type, elapsed, dur, hash(idx * 131L + (elapsed / 42L)));
            }
        }
        return null;
    }

    static long nextDelayMs(long uptimeMs) {
        if (activeAt(uptimeMs) != null) return 33L;
        long macro = Math.max(0L, uptimeMs / MACRO_MS);
        long baseIdx = macro * BASE_OFFSETS.length;
        long best = 1000L;
        for (int i = 0; i <= BASE_OFFSETS.length + 1; i++) {
            long start = eventStartMs(baseIdx + i);
            if (start > uptimeMs) {
                best = start - uptimeMs;
                break;
            }
        }
        return Math.max(33L, Math.min(best, 500L));
    }
}
