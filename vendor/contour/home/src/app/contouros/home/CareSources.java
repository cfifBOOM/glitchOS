package app.contouros.home;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;

/** Notification rules use Android source metadata, never titles, names or message text. */
final class CareSources {
    static final int INHERIT = -1;
    static final int BLOCK = 0;
    static final int SUGGEST = 1;
    static final int AUTO = 2;

    private CareSources() {}

    // Never use a partial or conflicting identity to decide which conversation this is.
    static String chatKey(String pkg, String shortcut, String conversation, String rankedId) {
        String id = null;
        for (String value : new String[]{shortcut, conversation, rankedId}) {
            if (value == null || value.trim().isEmpty()) continue;
            if (id != null && !id.equals(value)) return null;
            id = value;
        }
        if (id == null) return "";
        // Keep only an equality key in private preferences. No readable labels or external IDs.
        try {
            byte[] data = (pkg + "\0" + id).getBytes(StandardCharsets.UTF_8);
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder key = new StringBuilder(pkg).append('/');
            for (byte b : bytes) {
                key.append(Character.forDigit((b & 255) >>> 4, 16));
                key.append(Character.forDigit(b & 15, 16));
            }
            return key.toString();
        } catch (NoSuchAlgorithmException unavailable) {
            return null;
        }
    }

    static int mode(Map<String, ?> rules, String source) {
        Object value = rules.get(source);
        if (value == null) return source.contains("/") ? INHERIT : SUGGEST;
        if (!(value instanceof Integer)) return BLOCK;
        int n = (Integer) value;
        return n >= BLOCK && n <= AUTO ? n : BLOCK;
    }

    static int resolve(Map<String, ?> rules, String pkg, String chatKey, boolean groupSummary) {
        if (pkg == null || pkg.isEmpty()) return BLOCK;
        int app = mode(rules, pkg);
        if (app == BLOCK) return BLOCK;
        String prefix = pkg + "/";
        if (groupSummary || chatKey == null || !chatKey.startsWith(prefix)
                || chatKey.length() != prefix.length() + 64) {
            // Summaries and unidentified notifications can quote any excluded conversation.
            boolean individualized = false;
            for (String key : rules.keySet()) {
                if (!key.startsWith(prefix)) continue;
                if (mode(rules, key) == BLOCK) return BLOCK;
                individualized = true;
            }
            // Only a deliberate app-wide choice can cover an unthreaded source (e.g. email).
            // A null key means contradictory metadata. An empty key means the app supplied none.
            return groupSummary || individualized || !"".equals(chatKey) ? SUGGEST : app;
        }
        int chat = mode(rules, chatKey);
        return chat == INHERIT ? app : chat;
    }

    static boolean autoAllowed(int mode, long posted, long changed, long now, boolean live) {
        return live && mode == AUTO && changed > 0 && posted > changed && posted <= now;
    }
}
