package app.contouros.home;

/** Pure host-testable mood/pose selector for living glitchOS character scenes & Home tile. */
final class CharacterMood {
    static final int POSE_STAND = 0;
    static final int POSE_SIT = 1;
    static final int POSE_DESK = 2;
    static final int POSE_LIE = 3;
    static final int POSE_SLEEPY = 4;

    static final int PEEK = 5, BOOKS = 6, LAPTOP = 7, WISTFUL = 8, TEA = 9, OFFER = 10;

    // Discrete displacements in the 384-dp reference scene. Sample by elapsed time,
    // never by draw count: slow devices skip a step instead of extending the burst.
    private static final int[] TEAR_X = {0,-16,10,-29,22,-7,4,0,-13,15,-18,8,-2,0};
    private static final int[] TEAR_Y = {0,3,-4,-1,3,-2,2,0,1,-2,-1,2,-1,0};
    private static final int[] TEAR_BAND = {28,33,40,44,37,35,38,38,37,36,39,41,26,23};
    private static final int[] ECHO_X = {65,51,55,32,28,12,16,6,0,-1,1,1,-5,-11,-10,-21,-24,-48};
    static final int STEP_MS = 40;

    static int momentDuration(int page) {
        return STEP_MS * (page == 0 ? TEAR_X.length : page == 2 ? ECHO_X.length : 0);
    }

    static int momentTick(int page, long elapsed) {
        return elapsed < 0 || elapsed >= momentDuration(page) ? -1 : (int)(elapsed / STEP_MS);
    }

    static float momentStrength(int page, int tick) {
        int count = momentDuration(page) / STEP_MS;
        return Math.max(0f, Math.min(1f, Math.min((tick + 1) / 3f, (count - tick) / 4f)));
    }

    static int momentX(int page, int tick) { return page == 0 ? TEAR_X[tick] : ECHO_X[tick]; }
    static int momentY(int page, int tick) {
        return page == 0 ? TEAR_Y[tick] : TEAR_Y[(tick + 3) % TEAR_Y.length] / 2;
    }
    static int bandTop(int tick) { return TEAR_BAND[tick]; }

    static boolean setupMoment(int page, boolean firstRun, boolean glitches, boolean motion,
            boolean quiet, boolean seen) {
        // A. The first setup page may tear. Ordinary use never selects the silhouette.
        return page == 0 && firstRun && glitches && motion && !quiet && !seen;
    }

    // B. Neither a locked screen nor a voice request to find the phone proves retention.
    static boolean lostMoment(boolean confirmedLost, boolean held, boolean glitches, boolean motion,
            boolean quiet, boolean seen) {
        return confirmedLost && held && glitches && motion && !quiet && !seen;
    }

    static int greetingPose(int stage) {
        switch (stage) {
            case 1: return PEEK;
            case 2: return POSE_DESK;
            case 3: return LAPTOP;
            case 4: return BOOKS;
            case 5: return WISTFUL;
            case 6: return POSE_SIT;
            case 7: return TEA;
            case 8: return OFFER;
            case 9: return POSE_LIE;
            case 10: return POSE_SLEEPY;
            default: return POSE_STAND;
        }
    }

    static final int TILE_GREET = 0;
    static final int TILE_CHEEK = 1;
    static final int TILE_SLEEPY = 2;

    static int chooseFullPose(int hourOfDay, int batteryPct, boolean charging, long nowMs, boolean freshReturn) {
        if ((batteryPct >= 0 && batteryPct <= 15 && !charging) || (hourOfDay >= 0 && hourOfDay < 6)) {
            return POSE_SLEEPY;
        }
        if (charging || hourOfDay >= 21 || hourOfDay == 20 && ((nowMs / 1800000L) & 1L) == 1L) {
            return POSE_LIE;
        }
        if (freshReturn && hourOfDay >= 7 && hourOfDay < 21) {
            return POSE_STAND;
        }
        long slot = Math.max(0L, nowMs / 2700000L); // rotates naturally every ~45 minutes
        if (hourOfDay >= 9 && hourOfDay < 18) {
            int phase = (int) (slot % 3L);
            if (phase == 0) return POSE_DESK;
            if (phase == 1) return POSE_SIT;
            return POSE_STAND;
        }
        return ((slot & 1L) == 0L) ? POSE_SIT : POSE_LIE;
    }

    static int chooseTileMood(int hourOfDay, int batteryPct, boolean charging, long nowMs, boolean freshReturn) {
        if ((batteryPct >= 0 && batteryPct <= 15 && !charging) || (hourOfDay >= 0 && hourOfDay < 6)) {
            return TILE_SLEEPY;
        }
        if (freshReturn) {
            return TILE_GREET;
        }
        long slot = Math.max(0L, nowMs / 1800000L); // shifts naturally every ~30 minutes
        return ((slot % 3L) == 0L) ? TILE_GREET : TILE_CHEEK;
    }
}
