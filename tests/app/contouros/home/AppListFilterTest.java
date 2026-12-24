package app.contouros.home;

public final class AppListFilterTest {
    public static void main(String[] args) {
        String own = "app.contouros.home";
        if (!AppListFilter.shouldHideFromLauncher(own, own, "app.contouros.home.HomeActivity", "glitchOS"))
            throw new AssertionError("Own package must be hidden");
        if (!AppListFilter.shouldHideFromLauncher(own, "app.glitchos.mint", "app.glitchos.mint.Main", "Мята"))
            throw new AssertionError("Standalone glitchos package must be hidden");
        if (!AppListFilter.shouldHideFromLauncher(own, "com.example.oldprototype", "com.example.Main", "Мята"))
            throw new AssertionError("Duplicate app labeled Мята must be hidden");
        if (!AppListFilter.shouldHideFromLauncher(own, "com.example.oldprototype", "com.example.Main", "myata"))
            throw new AssertionError("Duplicate app labeled Myata must be hidden");
        if (!AppListFilter.shouldHideFromLauncher(own, "org.lineageos.setupwizard", "org.lineageos.setupwizard.SetupWizardActivity", "Setup"))
            throw new AssertionError("SetupWizard must be hidden");

        if (AppListFilter.shouldHideFromLauncher(own, "com.brave.browser", "com.google.android.apps.chrome.Main", "Brave"))
            throw new AssertionError("Brave must remain visible");
        if (AppListFilter.shouldHideFromLauncher(own, "com.radolyn.ayugram", "org.telegram.ui.LaunchActivity", "AyuGram"))
            throw new AssertionError("AyuGram must remain visible");
        if (AppListFilter.shouldHideFromLauncher(own, "app.revanced.android.youtube", "com.google.android.youtube.HomeActivity", "YouTube"))
            throw new AssertionError("YouTube must remain visible");
        if (AppListFilter.shouldHideFromLauncher(own, "com.miHoYo.GenshinImpact", "com.miHoYo.GetMobileInfo.MainActivity", "Genshin Impact"))
            throw new AssertionError("User games must remain visible");

        System.out.println("PASS: AppListFilter hides internal/duplicate Myata entries while keeping user apps");
    }
}
