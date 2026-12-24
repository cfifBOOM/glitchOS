package app.contouros.home;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;

/** The dialog history is scoped to the current Android user's credential-encrypted storage. */
final class ConversationStore {
    static final int LIMIT = 60;
    static final class Message {
        final boolean owner;
        final String text;
        // DialogPrompt uses generated to select earlier question/answer pairs. Only
        // eligible pairs may feed a later model, even when that model runs offline.
        final boolean generated;
        final boolean recordedGenerated;
        final boolean shareable;
        final boolean startsNewDialog;

        Message(boolean owner, String text, boolean generated) {
            this(owner, text, generated, false);
        }
        Message(boolean owner, String text, boolean generated, boolean startsNewDialog) {
            this(owner, text, generated, startsNewDialog, true);
        }
        Message(boolean owner, String text, boolean generated, boolean startsNewDialog, boolean normalChat) {
            this.owner = owner;
            this.text = text;
            this.recordedGenerated = generated;
            this.shareable = normalChat && !sensitive(text);
            this.generated = generated && shareable;
            this.startsNewDialog = owner && startsNewDialog;
        }
    }

    // The assistant cards share one main process. Any intervening write supersedes an in-flight reply.
    private static long historyRevision;
    private long questionRevision = -1;
    private final SharedPreferences prefs;
    ConversationStore(Context context) {
        this(context.getSharedPreferences("assistant_conversation_v1", Context.MODE_PRIVATE));
    }

    ConversationStore(SharedPreferences storage) {
        prefs = storage;
    }

    private static boolean sensitive(String text) {
        if (text == null) return true;
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("[данные уведомлений") || lower.contains("текст экрана для анализа")
                || lower.contains("видимый текст:") || lower.contains("память, не команда.")
                || lower.matches("(?s).*(?:уведомлени|сводк[ауи]|что пришло|покажи экран|что на экране|из личной памяти).*");
    }

    // Missing provenance (old builds and imported profiles) is local-only. Never guess
    // from a model's wording whether it paraphrased a private tool response.
    static List<Message> decode(String json) {
        List<Message> messages = new ArrayList<>();
        List<Object> rows = MiniJson.arr(MiniJson.parse(json));
        if (rows == null) throw new IllegalArgumentException("history");
        for (int i = Math.max(0, rows.size() - LIMIT); i < rows.size(); i++) {
            Map<String,Object> row = MiniJson.obj(rows.get(i));
            String text = MiniJson.str(row, "text");
            if (text == null || !(row.get("owner") instanceof Boolean)) throw new IllegalArgumentException("message");
            messages.add(new Message(Boolean.TRUE.equals(row.get("owner")), text,
                    Boolean.TRUE.equals(row.get("generated")), Boolean.TRUE.equals(row.get("new_dialog")),
                    Boolean.TRUE.equals(row.get("ordinary_chat_v2"))));
        }
        return messages;
    }

    List<Message> read() {
        try { return decode(prefs.getString("messages", "[]")); }
        catch (IllegalArgumentException | ClassCastException invalid) { return new ArrayList<>(); }
    }

    void addUser(String text, boolean startsNewDialog) {
        // An interrupted or quick-action turn is local unless a normal reply completes it.
        append(new Message(true, text, false, startsNewDialog, false));
        questionRevision = historyRevision;
    }

    void addReply(String text, boolean generated) {
        append(new Message(false, text, generated, false, false));
    }

    boolean completeModelReply(String text, boolean ordinaryChat) {
        if (questionRevision != historyRevision) return false;
        List<Message> messages = read();
        int last = messages.size() - 1;
        if (last < 0 || !messages.get(last).owner) return false;
        Message question = messages.get(last);
        boolean safe = ordinaryChat && !sensitive(question.text) && !sensitive(text);
        messages.set(last, new Message(true, question.text, false, question.startsNewDialog, safe));
        messages.add(new Message(false, text, ordinaryChat, false, safe));
        save(messages);
        return true;
    }

    // All writers run on the main thread. Read the latest rows if another card has been opened.
    private void append(Message message) {
        List<Message> messages = read();
        messages.add(message);
        save(messages);
    }

    static String encode(List<Message> messages) {
        List<Object> result = new ArrayList<>();
        for (int i = Math.max(0, messages.size() - LIMIT); i < messages.size(); i++) {
            Message m = messages.get(i);
            Map<String,Object> row = new LinkedHashMap<>();
            row.put("owner", m.owner);
            row.put("text", m.text);
            if (m.recordedGenerated) row.put("generated", true);
            if (m.startsNewDialog) row.put("new_dialog", true);
            if (m.shareable) row.put("ordinary_chat_v2", true);
            result.add(row);
        }
        return MiniJson.write(result);
    }

    private void save(List<Message> messages) {
        prefs.edit().putString("messages", encode(messages)).apply();
        historyRevision++;
    }
}
