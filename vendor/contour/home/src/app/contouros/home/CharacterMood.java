package app.contouros.home;

/** Pure host-testable mood/pose selector for living glitchOS character scenes & Home tile. */
final class CharacterMood {
    static final int POSE_STAND = 0;
    static final int POSE_SIT = 1;
    static final int POSE_DESK = 2;
    static final int POSE_LIE = 3;
    static final int POSE_SLEEPY = 4;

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
