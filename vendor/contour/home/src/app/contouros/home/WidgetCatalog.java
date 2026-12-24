package app.contouros.home;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure host-testable catalog of glitchOS specific desktop widgets addable from the desktop
 * or by asking Myata.
 */
final class WidgetCatalog {
    static final String MYATA_CHAT = "myata_chat";
    static final String POWER_MODE = "power_mode";
    static final String SMART_VPN = "smart_vpn";
    static final String MEDIA_PLAYER = "media_player";
    static final String SYS_MONITOR = "sys_monitor";
    static final String FOCUS_NOTES = "focus_notes";

    static final class Entry {
        final String slug;
        final String title;
        final String subtitle;
        final int defaultSpan;

        Entry(String slug, String title, String subtitle, int defaultSpan) {
            this.slug = slug;
            this.title = title;
            this.subtitle = subtitle;
            this.defaultSpan = defaultSpan;
        }
    }

    private static final List<Entry> ALL = Collections.unmodifiableList(Arrays.asList(
            new Entry(MYATA_CHAT, "Мята · Быстрый чат", "Живой статус и быстрый вопрос в 1 тап", TileSpec.WIDE),
            new Entry(POWER_MODE, "Мощность · Игры / Авто / Эко", "Частота CPU и 1-тап переключение мощности", TileSpec.WIDE),
            new Entry(SMART_VPN, "Умный VPN и обход", "Вкл/Выкл VPN и добавить не открывшееся приложение", TileSpec.WIDE),
            new Entry(MEDIA_PLAYER, "Плеер · Музыка", "Текущий трек и кнопки ⏮ ⏯ ⏭", TileSpec.WIDE),
            new Entry(SYS_MONITOR, "Монитор · CPU / ОЗУ / Заряд", "Свободная ОЗУ, частота, температура и память", TileSpec.WIDE),
            new Entry(FOCUS_NOTES, "Заметка и фокус", "Быстрая заметка на стол + фокус DND 30 мин", TileSpec.WIDE)
    ));

    private WidgetCatalog() { }

    static List<Entry> all() { return ALL; }

    static Entry find(String slug) {
        if (slug == null) return null;
        String s = slug.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < ALL.size(); i++) {
            if (ALL.get(i).slug.equals(s)) return ALL.get(i);
        }
        return null;
    }

    /** Resolves Russian/English natural-language widget names from Myata commands to a canonical slug. */
    static String resolveSlug(String query) {
        if (query == null) return null;
        String q = query.trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (q.isEmpty()) return null;
        if (find(q) != null) return q;
        if (q.contains("мят") || q.contains("myata") || q.contains("чат") || q.contains("ассист")) return MYATA_CHAT;
        if (q.contains("мощн") || q.contains("игр") || q.contains("power") || q.contains("производ") || q.contains("эко")) return POWER_MODE;
        if (q.contains("впн") || q.contains("vpn") || q.contains("обход") || q.contains("прокси")) return SMART_VPN;
        if (q.contains("плеер") || q.contains("музык") || q.contains("трек") || q.contains("media") || q.contains("аудио")) return MEDIA_PLAYER;
        if (q.contains("монитор") || q.contains("озу") || q.contains("ram") || q.contains("cpu") || q.contains("систем") || q.contains("температ")) return SYS_MONITOR;
        if (q.contains("заметк") || q.contains("фокус") || q.contains("note") || q.contains("focus")) return FOCUS_NOTES;
        return null;
    }

    static TileSpec toTile(String slug) {
        Entry e = find(slug);
        if (e == null) return null;
        return new TileSpec(TileSpec.WIDGET, e.slug, e.title, e.defaultSpan);
    }
}
