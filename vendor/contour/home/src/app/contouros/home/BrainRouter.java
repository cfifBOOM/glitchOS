package app.contouros.home;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Routes requests: fast local commands -> CloudBrain (with tools + injection guard) -> local Qwen fallback. */
final class BrainRouter {
    interface Listener {
        void onProgress(String text);
        void onComplete(String text, boolean generated);
    }

    private final Context app;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final AtomicInteger seq = new AtomicInteger();
    private final DialogClient local;
    private volatile boolean cloudActive;

    BrainRouter(Context context, Listener listener) {
        this.app = context.getApplicationContext();
        this.listener = listener;
        this.local = new DialogClient(app, new DialogClient.Listener() {
            @Override public void progress(String text) {
                String visible = ToolCatalog.visiblePartial(text);
                listener.onProgress(visible.isEmpty() ? "Думаю…" : visible);
            }
            @Override public void complete(String text, boolean generated) {
                ToolCatalog.Parsed parsed = ToolCatalog.parseQwen(text);
                if (parsed.calls.isEmpty()) {
                    listener.onComplete(parsed.text.isEmpty() ? text : parsed.text, generated);
                    return;
                }
                StringBuilder out = new StringBuilder();
                if (!parsed.text.isEmpty()) out.append(parsed.text).append('\n');
                for (ToolCatalog.Call call : parsed.calls) {
                    AgentTools.Result res = AgentTools.run(app, call);
                    if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
                    out.append(res.text);
                }
                listener.onComplete(out.toString().trim(), generated);
            }
        });
    }

    boolean active() { return cloudActive || local.active(); }

    void cancel() {
        seq.incrementAndGet();
        cloudActive = false;
        local.cancel();
    }

    /** Instant deterministic action commands (0 ms, no LLM needed). Returns null if free-form. */
    static String tryQuickAction(Context c, String input) {
        if (input == null) return null;
        String s = input.trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (s.matches(".*\\b(не надо|не включай|не выключай)\\b.*")) return null;
        boolean wantOff = s.matches(".*\\b(выкл|выключи|откл|отключи|убери|погаси|останови)\\b.*");
        boolean wantOn = s.matches(".*\\b(вкл|включи|запусти|поставь|активируй|раздавай)\\b.*");
        if (s.matches(".*(вай[- ]?фай|wi[- ]?fi).*") && (wantOn ^ wantOff)) {
            return runOne(c, "wifi", "state", wantOn ? "on" : "off");
        }
        if (s.matches(".*(блютуз|bluetooth|бт).*") && (wantOn ^ wantOff)) {
            return runOne(c, "bluetooth", "state", wantOn ? "on" : "off");
        }
        if (s.matches(".*(фонарик|фонарь).*") && (wantOn ^ wantOff)) {
            return runOne(c, "flashlight", "state", wantOn ? "on" : "off");
        }
        if (s.matches(".*(не беспокоить|dnd|днд).*") && (wantOn ^ wantOff)) {
            return runOne(c, "do_not_disturb", "state", wantOn ? "on" : "off");
        }
        if (s.matches(".*(экономи[юя]|энергосбережен).*") && (wantOn ^ wantOff)) {
            return runOne(c, "battery_saver", "state", wantOn ? "on" : "off");
        }
        if (s.matches(".*(реклам|adblock|адблок).*") && (wantOn ^ wantOff)) {
            return runOne(c, "adblock", "state", wantOn ? "on" : "off");
        }
        if (s.matches(".*(раздач.*vpn|раздавай.*vpn|vpn.*точк|впн.*точк|раздач.*впн|раздавай.*впн).*") && (wantOn ^ wantOff)) {
            return runOne(c, "vpn_tethering", "state", wantOn ? "on" : "off");
        }
        if (s.matches(".*(экранн.*врем|сколько в экран|статистик.*экран).*")) {
            return AgentTools.screenTime(c);
        }
        if (s.matches("^(сводка|уведомления|что пришло|что нового в уведомлениях)[?!.]?$")) {
            return CareListener.digest(c);
        }
        if (s.matches("^(статус|статус телефона|как телефон)[?!.]?$")) {
            return AgentTools.deviceStatus(c);
        }
        if (s.matches("^(журнал|журнал действий|что ты делала|последние действия)[?!.]?$")) {
            List<ActionJournal.Entry> list = ActionJournal.read(c);
            if (list.isEmpty()) return "Журнал действий пока пуст.";
            StringBuilder b = new StringBuilder("Последние действия:\n");
            for (int i = 0; i < Math.min(6, list.size()); i++) {
                ActionJournal.Entry e = list.get(i);
                b.append("• ").append(e.text).append(e.undone ? " (отменено)" : "").append("\n");
            }
            return b.toString().trim();
        }
        if (s.matches("^(отмени|отмени последнее|верни как было|откат)[!.]?$")) {
            List<ActionJournal.Entry> list = ActionJournal.read(c);
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).canUndo()) return ActionJournal.undo(c, i) + " (" + list.get(i).text + ")";
            }
            return "Нет недавних действий, которые можно отменить.";
        }
        if (s.matches(".*(обнови.*(реклам|hosts|хост)|обновить.*(реклам|hosts|хост)).*")) {
            HostsBlocker.updateAsync(c, null, (ok, msg) -> CareReceiver.postHint(c, msg));
            return "Запустила обновление hosts-списка в фоне. Результат появится на карточке.";
        }
        return null;
    }

    private static String runOne(Context c, String name, String k, String v) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put(k, v);
        return AgentTools.run(c, new ToolCatalog.Call(name, a, "quick")).text;
    }

    void ask(List<ConversationStore.Message> prior, String input) {
        cancel();
        int token = seq.incrementAndGet();
        if (CloudBrain.configured(app) && CloudBrain.online(app)) {
            cloudActive = true;
            listener.onProgress("Думаю…");
            net.execute(() -> runCloud(token, prior, input));
            return;
        }
        startLocal(prior, input);
    }

    private void runCloud(int token, List<ConversationStore.Message> prior, String input) {
        try {
            List<Object> msgs = new ArrayList<>();
            msgs.add(CloudBrain.msg("system", DialogPrompt.SYSTEM
                    + "\nЕсли пользователь просит выполнить действие на телефоне, вызывай инструменты сразу, без переспрашиваний."));
            int start = Math.max(0, prior.size() - 8);
            for (int i = start; i < prior.size(); i++) {
                ConversationStore.Message m = prior.get(i);
                if (m.startsNewDialog && i > start) msgs.subList(1, msgs.size()).clear();
                msgs.add(CloudBrain.msg(m.owner ? "user" : "assistant", m.text));
            }
            msgs.add(CloudBrain.msg("user", input));

            boolean allowTools = true;
            String lastText = "";
            for (int step = 0; step < 3; step++) {
                if (seq.get() != token) return;
                CloudBrain.Reply reply = CloudBrain.chat(app, msgs, allowTools);
                if (seq.get() != token) return;
                if (reply.calls.isEmpty() || !allowTools) {
                    lastText = reply.content;
                    break;
                }
                Map<String, Object> assistantMsg = new LinkedHashMap<>();
                assistantMsg.put("role", "assistant");
                assistantMsg.put("content", reply.content.isEmpty() ? null : reply.content);
                assistantMsg.put("tool_calls", reply.rawToolCalls);
                msgs.add(assistantMsg);

                StringBuilder summary = new StringBuilder();
                boolean tainted = false;
                for (ToolCatalog.Call call : reply.calls) {
                    main.post(() -> { if (seq.get() == token) listener.onProgress("Выполняю…"); });
                    AgentTools.Result res = AgentTools.run(app, call);
                    if (res.untrusted) tainted = true;
                    if (summary.length() > 0) summary.append('\n');
                    summary.append(res.text);
                    Map<String, Object> toolMsg = new LinkedHashMap<>();
                    toolMsg.put("role", "tool");
                    toolMsg.put("tool_call_id", call.id);
                    toolMsg.put("content", res.text);
                    msgs.add(toolMsg);
                }
                lastText = summary.toString();
                if (tainted) allowTools = false; // Prompt-injection barrier: untrusted notification text cannot invoke tools
            }
            final String finalText = lastText.isEmpty() ? "Готово." : lastText;
            main.post(() -> {
                if (seq.get() != token) return;
                cloudActive = false;
                listener.onComplete(finalText, true);
            });
        } catch (Exception e) {
            main.post(() -> {
                if (seq.get() != token) return;
                cloudActive = false;
                // Graceful fallback to local Qwen when cloud fails (e.g., VPN off or bad key)
                if (DialogModel.installed(app)) {
                    listener.onProgress("Облако недоступно, думаю локально…");
                    startLocal(prior, input);
                } else {
                    listener.onComplete("Облако не ответило (" + e.getMessage() + "). Проверь VPN/ключ в Настройках → Рабочий стол glitchOS или подключи локальную модель.", false);
                }
            });
        }
    }

    private void startLocal(List<ConversationStore.Message> prior, String input) {
        if (!DialogModel.installed(app)) {
            listener.onComplete("Для свободного разговора задай API-ключ в Настройках → Рабочий стол glitchOS или выбери локальный файл модели (нажми на портрет).", false);
            return;
        }
        String restriction = DialogModel.powerRestriction(app);
        if (restriction != null) { listener.onComplete(restriction, false); return; }
        if (!DialogModel.memoryAvailable(app)) { listener.onComplete("Для локальной модели мало свободной памяти. Попробуй позже.", false); return; }
        listener.onProgress("Думаю…");
        local.start(DialogModel.file(app), DialogPrompt.buildWithTools(prior, input));
    }
}
