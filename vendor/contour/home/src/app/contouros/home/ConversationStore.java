package app.contouros.home;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The dialog history is scoped to the current Android user's credential-encrypted storage. */
final class ConversationStore {
    static final int LIMIT = 60;
    static final class Message {
        final boolean owner;
        final String text;
        final boolean generated;
        final boolean startsNewDialog;

        Message(boolean owner, String text, boolean generated) {
            this(owner, text, generated, false);
        }
        Message(boolean owner, String text, boolean generated, boolean startsNewDialog) {
            this.owner = owner;
            this.text = text;
            this.generated = generated;
            this.startsNewDialog = owner && startsNewDialog;
        }
    }

    // The assistant cards share one main process. Any intervening write supersedes an in-flight reply.
    private static long historyRevision;
    private long questionRevision = -1;
    private final SharedPreferences prefs;
    ConversationStore(Context context) {
        prefs = context.getSharedPreferences("assistant_conversation_v1", Context.MODE_PRIVATE);
    }

    List<Message> read() {
        List<Message> messages = new ArrayList<>();
        try {
            JSONArray saved = new JSONArray(prefs.getString("messages", "[]"));
            for (int i = Math.max(0, saved.length() - LIMIT); i < saved.length(); i++) {
                JSONObject row = saved.getJSONObject(i);
                messages.add(new Message(row.getBoolean("owner"), row.getString("text"),
                        row.optBoolean("generated"), row.optBoolean("new_dialog")));
            }
        } catch (JSONException | ClassCastException ignored) { messages.clear(); }
        return messages;
    }

    void addUser(String text, boolean startsNewDialog) {
        append(new Message(true, text, false, startsNewDialog));
        questionRevision = historyRevision;
    }

    void addReply(String text, boolean generated) {
        append(new Message(false, text, generated));
    }

    boolean completeModelReply(String text, boolean generated) {
        if (questionRevision != historyRevision) return false;
        addReply(text, generated);
        return true;
    }

    // All writers run on the main thread. Read the latest rows if another card has been opened.
    private void append(Message message) {
        List<Message> messages = read();
        messages.add(message);
        JSONArray result = new JSONArray();
        try {
            for (int i = Math.max(0, messages.size() - LIMIT); i < messages.size(); i++) {
                Message m = messages.get(i);
                JSONObject row = new JSONObject().put("owner", m.owner).put("text", m.text);
                if (m.generated) row.put("generated", true);
                if (m.startsNewDialog) row.put("new_dialog", true);
                result.put(row);
            }
            prefs.edit().putString("messages", result.toString()).apply();
            historyRevision++;
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
}
