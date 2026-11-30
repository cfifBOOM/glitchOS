package app.contouros.home;

/** Pure host-testable scheduler for 6 varied Simulacra glitch bursts with truly uneven 5..46 s gaps. */
final class GlitchSchedule {
    static final int TYPE_SCANLINE_TEAR = 0;
    static final int TYPE_CRT_ROLL = 1;
    static final int TYPE_SIGNAL_FLICKER = 2;
    static final int TYPE_DATA_BLOCKS = 3;
    static final int TYPE_EDGE_SHIFT = 4;
    static final int TYPE_WHISPER_HEX = 5;
    static final int TYPE_COUNT = 6;

    // 12 irregular cumulative offsets (ms) inside a 1032 s (~17.2 min) macro-cycle:
    // gaps = 18s, 14s, 42s, 11s, 118s, 27s, 245s (~4m), 9s, 84s, 295s (~5m), 19s, 150s
    static final long MACRO_MS = 1032000L;
    private static final long[] BASE_OFFSETS = {
        6000L, 20000L, 62000L, 73000L, 191000L, 218000L,
        463000L, 472000L, 556000L, 851000L, 870000L, 1020000L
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
        long jitter = (hash(eventIndex * 43L + 5L) % 3400L) - 1700L;
        return macro * MACRO_MS + BASE_OFFSETS[local] + jitter;
    }

    static Burst activeAt(long uptimeMs) {
        if (uptimeMs < 0) return null;
        long macro = uptimeMs / MACRO_MS;
        long baseIdx = macro * BASE_OFFSETS.length;
        for (int i = -1; i <= BASE_OFFSETS.length; i++) {
            long idx = baseIdx + i;
            if (idx < 0) continue;
            long start = eventStartMs(idx);
            int type = typeForEvent(idx);
            long dur = durationForType(type);
            long elapsed = uptimeMs - start;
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
