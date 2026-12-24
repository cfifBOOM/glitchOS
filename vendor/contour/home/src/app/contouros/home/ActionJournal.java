package app.contouros.home;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Last 40 assistant actions with optional undo data (credential-encrypted storage). */
final class ActionJournal {
    static final int LIMIT = 40;
    private static final String PREFS = "agent_journal";
    private static final String KEY = "entries_v1";

    static final class Entry {
        final long time;
        final String text, kind, prev;
        final boolean undone;
        Entry(long time, String text, String kind, String prev, boolean undone) {
            this.time = time; this.text = text; this.kind = kind; this.prev = prev; this.undone = undone;
        }
        boolean canUndo() { return kind != null && !"dnd".equals(kind) && !"ringer".equals(kind) && prev != null && !undone; }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static synchronized List<Entry> read(Context c) {
        List<Entry> out = new ArrayList<>();
        try {
            List<Object> arr = MiniJson.arr(MiniJson.parse(prefs(c).getString(KEY, "[]")));
            for (Object o : arr) {
                Map<String, Object> m = MiniJson.obj(o);
                if (m == null) continue;
                Object t = m.get("t");
                out.add(new Entry(t instanceof Number ? ((Number) t).longValue() : 0L, MiniJson.str(m, "x"),
                        MiniJson.str(m, "k"), MiniJson.str(m, "p"), Boolean.TRUE.equals(m.get("u"))));
            }
        } catch (RuntimeException ignored) { }
        return out;
    }

    private static void write(Context c, List<Entry> entries) {
        List<Object> arr = new ArrayList<>();
        for (Entry e : entries) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("t", e.time); m.put("x", e.text); m.put("k", e.kind); m.put("p", e.prev); m.put("u", e.undone);
            arr.add(m);
        }
        prefs(c).edit().putString(KEY, MiniJson.write(arr)).apply();
    }

    static synchronized void add(Context c, String text, String kind, String prev) {
        List<Entry> list = read(c);
        list.add(0, new Entry(System.currentTimeMillis(), text, kind, prev, false));
        while (list.size() > LIMIT) list.remove(list.size() - 1);
        write(c, list);
    }

    static synchronized String undo(Context c, int index) {
        List<Entry> list = read(c);
        if (index < 0 || index >= list.size() || !list.get(index).canUndo()) return "Это действие не отменяется.";
        Entry e = list.get(index);
        String result = AgentTools.undo(c, e.kind, e.prev);
        list.set(index, new Entry(e.time, e.text, e.kind, e.prev, true));
        write(c, list);
        return result;
    }

    static synchronized void clear(Context c) { prefs(c).edit().remove(KEY).apply(); }
}
