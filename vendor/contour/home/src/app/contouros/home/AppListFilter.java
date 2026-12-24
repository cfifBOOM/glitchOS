package app.contouros.home;

import java.util.Locale;

/**
 * Pure host-testable filter ensuring internal/duplicate Myata or SetupWizard entries
 * never appear as app icons in the launcher app grid or drawer.
 */
final class AppListFilter {
    private AppListFilter() { }

    static boolean shouldHideFromLauncher(String ownPkg, String pkg, String activityName, String label) {
        if (pkg == null || pkg.trim().isEmpty()) return true;
        String p = pkg.trim().toLowerCase(Locale.ROOT);
        if (ownPkg != null && p.equals(ownPkg.trim().toLowerCase(Locale.ROOT))) return true;
        if (p.startsWith("app.contouros.")
                || p.startsWith("app.glitchos.")
                || p.startsWith("com.glitchos.")
                || p.equals("org.lineageos.setupwizard")
                || p.equals("com.google.android.setupwizard")) {
            return true;
        }
        if (activityName != null) {
            String act = activityName.toLowerCase(Locale.ROOT);
            if (act.endsWith(".assistantactivity") || act.endsWith(".choicewizardactivity")) {
                return true;
            }
        }
        if (label != null) {
            String norm = label.trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
            if ("мята".equals(norm)
                    || "myata".equals(norm)
                    || "glitchos dialog".equals(norm)
                    || "contour home".equals(norm)
                    || "glitchos".equals(norm)) {
                return true;
            }
        }
        return false;
    }
}
