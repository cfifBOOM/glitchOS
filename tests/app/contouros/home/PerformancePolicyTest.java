package app.contouros.home;

public final class PerformancePolicyTest {
    public static void main(String[] args) {
        // Auto mode boosts games to max
        if (!PerformancePolicy.PROFILE_MAX.equals(PerformancePolicy.resolveProfile(
                PerformancePolicy.MODE_AUTO, "", "com.miHoYo.GenshinImpact", false, false, true))) {
            throw new AssertionError("Known game must scale to MAX in auto mode");
        }
        if (!PerformancePolicy.PROFILE_MAX.equals(PerformancePolicy.resolveProfile(
                PerformancePolicy.MODE_AUTO, "", "com.random.indie", true, false, true))) {
            throw new AssertionError("CATEGORY_GAME app must scale to MAX");
        }
        // Auto mode scales light readers/messengers to eco
        if (!PerformancePolicy.PROFILE_ECO.equals(PerformancePolicy.resolveProfile(
                PerformancePolicy.MODE_AUTO, "", "com.radolyn.ayugram", false, false, true))) {
            throw new AssertionError("Messenger should default to ECO in auto mode");
        }
        // Per-app override wins over automatic classification
        if (!PerformancePolicy.PROFILE_ECO.equals(PerformancePolicy.resolveProfile(
                PerformancePolicy.MODE_AUTO, PerformancePolicy.PROFILE_ECO, "com.miHoYo.GenshinImpact", true, false, true))) {
            throw new AssertionError("Explicit per-app override must win");
        }
        // Active local LLM always boosts to MAX so reply finishes fast
        if (!PerformancePolicy.PROFILE_MAX.equals(PerformancePolicy.resolveProfile(
                PerformancePolicy.MODE_AUTO, "", "app.contouros.home", false, true, false))) {
            throw new AssertionError("Active local LLM must boost CPU to MAX even if screen dims");
        }
        // Screen off returns to balanced when LLM is idle
        if (!PerformancePolicy.PROFILE_BALANCED.equals(PerformancePolicy.resolveProfile(
                PerformancePolicy.PROFILE_MAX, "", "com.miHoYo.GenshinImpact", true, false, false))) {
            throw new AssertionError("Idle screen-off must drop back to BALANCED");
        }

        System.out.println("PASS: PerformancePolicy auto game MAX, light ECO, overrides & LLM boost");
    }
}
