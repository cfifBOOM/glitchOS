package app.contouros.home;

public final class WidgetCatalogTest {
    public static void main(String[] args) {
        if (WidgetCatalog.all().size() != 6) {
            throw new AssertionError("Expected 6 specific glitchOS widgets, got " + WidgetCatalog.all().size());
        }
        if (!WidgetCatalog.SMART_VPN.equals(WidgetCatalog.resolveSlug("добавь виджет впн"))) {
            throw new AssertionError("Failed RU VPN widget resolve");
        }
        if (!WidgetCatalog.POWER_MODE.equals(WidgetCatalog.resolveSlug("мощность для игр"))) {
            throw new AssertionError("Failed RU power widget resolve");
        }
        if (!WidgetCatalog.MEDIA_PLAYER.equals(WidgetCatalog.resolveSlug("виджет плеера"))) {
            throw new AssertionError("Failed RU media widget resolve");
        }
        if (!WidgetCatalog.SYS_MONITOR.equals(WidgetCatalog.resolveSlug("монитор системы озу"))) {
            throw new AssertionError("Failed RU monitor widget resolve");
        }
        if (!WidgetCatalog.FOCUS_NOTES.equals(WidgetCatalog.resolveSlug("заметку"))) {
            throw new AssertionError("Failed RU notes widget resolve");
        }
        if (!WidgetCatalog.MYATA_CHAT.equals(WidgetCatalog.resolveSlug("быстрый чат мяты"))) {
            throw new AssertionError("Failed RU myata widget resolve");
        }

        TileSpec tile = WidgetCatalog.toTile(WidgetCatalog.POWER_MODE);
        if (tile == null || !TileSpec.WIDGET.equals(tile.kind) || !TileSpec.knownKind(TileSpec.WIDGET)
                || !TileSpec.knownKind(TileSpec.APPWIDGET) || !"widget:power_mode".equals(tile.key())) {
            throw new AssertionError("TileSpec widget representation mismatch");
        }

        System.out.println("PASS: WidgetCatalog (6 glitchOS widgets), RU query resolver & TileSpec.WIDGET");
    }
}
