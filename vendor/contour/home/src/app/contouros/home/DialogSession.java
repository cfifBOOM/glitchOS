package app.contouros.home;

import android.content.Context;
import java.util.List;

/**
 * Application-scoped owner of Myata's in-flight dialog session.
 * Decouples generation from Activity onStop/rotation/screen-off so replies finish cleanly without timeouts.
 */
final class DialogSession {
    interface Observer {
        void onSessionProgress(long requestId, String text);
        void onSessionComplete(long requestId, String text, boolean generated);
    }

    private static DialogSession instance;

    private final Context app;
    private final ConversationStore memory;
    private final BrainRouter router;
    private Observer observer;
    private long requestId;
    private boolean active;
    private String currentPartial;
    private String lastReply;
    private boolean privateRequest;
    private boolean conversation;
    private boolean privateReply;

    private DialogSession(Context context) {
        this.app = context.getApplicationContext();
        this.memory = new ConversationStore(this.app);
        this.router = new BrainRouter(this.app, new BrainRouter.Listener() {
            @Override public void onProgress(String text) {
                if (!active) return;
                currentPartial = text;
                if (observer != null) observer.onSessionProgress(requestId, text);
            }

            @Override public void onComplete(String text, boolean generated, boolean conversational) {
                if (!active) return;
                boolean activeRequest = active;
                active = false;
                currentPartial = null;
                PerformanceGovernor.setLocalLlmActive(app, false);
                String safeText = AgeProfile.filterOutput(app, text);
                // Screen answers can quote private text. Keep them out of export and later prompts.
                // A tool's result may be paraphrased without any of its original markers.
                // Promote a pair to reusable history only after a plain conversation.
                boolean stored = !privateRequest && memory.completeModelReply(safeText, generated && conversational);
                if (activeRequest && conversational && AssistantCue.countsAsTalk(conversation, generated, stored, safeText)) {
                    AssistantPresence.completedChat(app);
                }
                conversation = false;
                String finalText = privateRequest || stored
                        ? safeText : "Разговор продолжился в другой карточке.";
                privateReply = privateRequest;
                privateRequest = false;
                lastReply = privateReply ? "" : finalText;
                if (observer != null) observer.onSessionComplete(requestId, finalText, generated);
            }
        });
    }

    static synchronized DialogSession get(Context context) {
        if (instance == null) instance = new DialogSession(context);
        return instance;
    }

    ConversationStore memory() { return memory; }

    void attach(Observer obs) { this.observer = obs; }
    void detach(Observer obs) { if (this.observer == obs) this.observer = null; }

    boolean isActive() { return active || router.active(); }
    long currentRequestId() { return requestId; }
    String currentPartial() { return currentPartial; }
    String lastReply() { return lastReply; }
    boolean hasPrivateOutput() { return privateRequest || privateReply; }

    void ask(List<ConversationStore.Message> prior, String text, boolean startsNewDialog, String screen) {
        cancelSilent();
        requestId++;
        privateReply = false;
        privateRequest = screen != null;
        conversation = !privateRequest && !startsNewDialog
                && text != null && !text.trim().isEmpty();
        if (!privateRequest) memory.addUser(text, startsNewDialog);
        active = true;
        currentPartial = "Думаю…";
        PerformanceGovernor.setLocalLlmActive(app, true);
        if (observer != null) observer.onSessionProgress(requestId, currentPartial);
        router.ask(prior, text, screen);
    }

    // Like a shared screen, a note must stay out of chat history, export and remote requests.
    void askWithNote(String text, PersonalNotes.Entry note) {
        cancelSilent();
        requestId++;
        privateReply = false;
        privateRequest = true;
        active = true;
        currentPartial = "Думаю…";
        PerformanceGovernor.setLocalLlmActive(app, true);
        if (observer != null) observer.onSessionProgress(requestId, currentPartial);
        router.askWithNote(text, note);
    }

    String cancelByUser() {
        if (!isActive()) return null;
        cancelSilent();
        lastReply = "Остановила. Можешь написать снова.";
        return lastReply;
    }

    void cancelSilent() {
        conversation = false;
        privateRequest = false;
        active = false;
        currentPartial = null;
        PerformanceGovernor.setLocalLlmActive(app, false);
        router.cancel();
    }
}
