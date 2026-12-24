package app.contouros.home;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Routes requests: fast local commands (0 ms) -> user PC LAN / scoped Cloud -> local Qwen fallback.
 * External cloud receives zero system tools and respects per-provider context scope.
 */
final class BrainRouter {
    interface Listener {
        void onProgress(String text);
        void onComplete(String text, boolean generated, boolean conversational);
        default void onComplete(String text, boolean generated) { onComplete(text, generated, false); }
    }

    private static final Pattern VOL_PCT = Pattern.compile(".*(?:громкост[ьи]|звук)[^0-9]*([0-9]{1,3})\\s*%?.*");
    private static final Pattern VPN_APP_ADD = Pattern.compile(".*(?:пусти|добав[ьи]|включи\\s+впн\\s+для|включи\\s+vpn\\s+для|через\\s+впн|через\\s+vpn)\\s+([а-яa-z0-9._-]+).*");
    private static final Pattern NOTE_WIDGET = Pattern.compile(".*(?:запиши|добавь)\\s+(?:в\\s+)?(?:виджет\\s+)?заметк[уа]\\s*[:—-]?\\s*(.+)");

    private final Context app;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final AtomicInteger seq = new AtomicInteger();
    private final DialogClient local;
    private volatile boolean cloudActive;
    private volatile String lastInput = "";
    private boolean screenOnly;
    private boolean localTools;
    private PersonalNotes.Entry note;
    private boolean allowLocalConversation;

    BrainRouter(Context context, Listener listener) {
        this.app = context.getApplicationContext();
        this.listener = listener;
        this.local = new DialogClient(app, new DialogClient.Listener() {
            @Override public void progress(String text) {
                String visible = ToolCatalog.visiblePartial(text);
                listener.onProgress(visible.isEmpty() ? "Думаю…" : AgeProfile.filterOutput(app, visible));
            }
            @Override public void complete(String text, boolean generated) {
                ToolCatalog.Parsed parsed = ToolCatalog.parseQwen(text);
                if (screenOnly) {
                    listener.onComplete(parsed.text.isEmpty() ? "Не удалось разобрать текст экрана."
                            : AgeProfile.filterOutput(app, parsed.text), generated);
                    return;
                }
                if (!localTools && !parsed.calls.isEmpty()) {
                    listener.onComplete("Действий не выполняла. Скажи прямо, если нужно что-то изменить.", false);
                    return;
                }
                if (parsed.calls.isEmpty()) {
                    if (!localTools && generated && !parsed.text.isEmpty()) {
                        listener.onComplete(AgeProfile.filterOutput(app, ConversationRules.removeLoop(parsed.text)), true,
                                allowLocalConversation);
                        return;
                    }
                    listener.onComplete(AgeProfile.filterOutput(app, parsed.text.isEmpty() ? text : parsed.text),
                            generated, allowLocalConversation && !parsed.text.trim().isEmpty());
                    return;
                }
                StringBuilder out = new StringBuilder();
                if (!parsed.text.isEmpty()) out.append(parsed.text).append('\n');
                for (ToolCatalog.Call call : parsed.calls) {
                    AgentTools.Result res = AgentTools.run(app, call, lastInput);
                    if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
                    out.append(res.text);
                }
                listener.onComplete(AgeProfile.filterOutput(app, out.toString().trim()), generated);
            }
        });
    }

    boolean active() { return cloudActive || local.active(); }

    void cancel() {
        note = null;
        localTools = false;
        seq.incrementAndGet();
        cloudActive = false;
        local.cancel();
    }

    /**
     * Detects when the user asks Myata to change one of MintGlitchØS's 12 choice categories without
     * naming a specific preset, so AssistantActivity can present the 3 inline choice pills.
     */
    static int detectInteractiveSetupCategory(String input) {
        if (input == null) return -1;
        String s = input.trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
        boolean asksChange = s.matches(".*\\b(поменяй|измени|настрой|перенастрой|выбрать|выбор|смени|хочу поменять|хочу изменить)\\b.*");
        if (!asksChange) return -1;
        // If the user already specified exact value (e.g. "включи сетку" / "выключи глюки"), let tryQuickAction execute directly.
        if (s.contains("сетк") || s.contains("плитк") || s.contains("выкл") || s.contains("вкл")
                || s.contains("мастер") || s.contains("первичн") || s.contains("виджет")
                || s.contains("мощност") || s.contains("впн") || s.contains("vpn")) {
            return -1;
        }
        return AgentTools.parseCategoryId(s);
    }

    /** Instant deterministic action commands (0 ms, no LLM needed). Returns null if free-form. */
    static String tryQuickAction(Context c, String input) {
        if (input == null || DndCommand.mentionsMode(input) || !ConversationRules.canUseQuickAction(input)) return null;
        // A symptom is not consent to change the routing of the most recent app.
        if (ConversationRules.appFailure(input))
            return "Какое приложение? Оно сразу закрывается или зависает при загрузке? Настройки сети не меняла.";
        String s = input.trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (s.matches(".*\\b(не надо|не включай|не выключай|не переключай|не меняй)\\b.*")) return null;
        if (s.matches(".*(консол|терминал).*")) return runOne(c, "open_console", "", "");
        if (s.matches(".*(поигра|игры с мят|открой игр|сыграем).*")) return runOne(c, "open_games", "", "");
        boolean wantOff = ConversationRules.wantsOff(s);
        boolean wantOn = ConversationRules.wantsOn(s);

        // Primary Setup Wizard hand-off (Myata replaces first-time setup and can reopen it anytime)
        if (s.matches(".*(первичн.*настройк|экран.*первичн|мастер.*настройк|мастер.*3.*выбор|запусти.*мастер|открой.*мастер).*")) {
            return runOne(c, "open_setup_wizard", "category", "");
        }

        // Instant desktop mode & Control Center switching
        if (s.matches(".*(сетк[уа].*иконок|сетк[уа].*приложен|обычн.*рабоч.*стол).*") && wantOn) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("category", "desktop");
            a.put("option", "familiar");
            return AgentTools.run(c, new ToolCatalog.Call("configure_system", a, "quick")).text;
        }
        if (s.matches(".*(плитк[иу].*рабоч.*стол|верни.*плитк|включи.*плитк).*")) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("category", "desktop");
            a.put("option", "quality");
            return AgentTools.run(c, new ToolCatalog.Call("configure_system", a, "quick")).text;
        }
        if (s.matches(".*(бесконечн.*панел|панел.*вниз|панел.*страниц).*")) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("category", "control_center");
            a.put("option", s.contains("страниц") ? "paged" : "vertical");
            return AgentTools.run(c, new ToolCatalog.Call("configure_system", a, "quick")).text;
        }

        // Specific desktop widgets via Myata
        Matcher nm = NOTE_WIDGET.matcher(s);
        if (nm.matches()) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("action", "note");
            a.put("text", input.trim().substring(input.trim().length() - nm.group(1).length()));
            return AgentTools.run(c, new ToolCatalog.Call("widget_manage", a, "quick")).text;
        }
        if (s.contains("виджет")) {
            if (s.contains("какие") || s.contains("список")) {
                return runOne(c, "widget_manage", "action", "list");
            }
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("action", wantOff ? "remove" : "add");
            a.put("widget", s);
            return AgentTools.run(c, new ToolCatalog.Call("widget_manage", a, "quick")).text;
        }

        // Hardware CPU Power Scaling (Max in Games / Auto / Eco without touching Android system functions)
        if (s.matches(".*(мощност|производител|игров.*режим|автомощност|эко.*мощност).*")) {
            String mode = s.contains("макс") || s.contains("игр") ? PerformancePolicy.PROFILE_MAX
                    : s.contains("эко") || s.contains("тиш") || s.contains("сниз") ? PerformancePolicy.PROFILE_ECO
                    : s.contains("стандарт") || s.contains("обыч") ? PerformancePolicy.PROFILE_BALANCED
                    : PerformancePolicy.MODE_AUTO;
            return runOne(c, "power_mode", "mode", mode);
        }

        // Smart Per-App VPN routing & failed-direct-internet app addition
        if ((s.contains("впн") || s.contains("vpn")) && !s.contains("точк") && !s.contains("раздач")) {
            if (s.contains("статус")) return runOne(c, "vpn_route", "action", "status");
            if (s.contains("не открыва") || s.contains("не грузи") || s.contains("не загрузи")) {
                if (!s.matches("^(?:мята[, ]+)?(?:пожалуйста[, ]+)?(?:пусти|добавь|включи) .*"))
                    return "Хочешь проверить соединение или пустить приложение через VPN? Настройки сети не меняла.";
                Map<String, Object> a = new LinkedHashMap<>();
                a.put("action", "add_app");
                a.put("app", "последнее");
                return AgentTools.run(c, new ToolCatalog.Call("vpn_route", a, "quick")).text;
            }
            Matcher vmApp = VPN_APP_ADD.matcher(s);
            if (vmApp.matches()) {
                String candidate = vmApp.group(1);
                if (!"впн".equals(candidate) && !"vpn".equals(candidate) && !"приложение".equals(candidate)) {
                    Map<String, Object> a = new LinkedHashMap<>();
                    a.put("action", wantOff ? "remove_app" : "add_app");
                    a.put("app", candidate);
                    return AgentTools.run(c, new ToolCatalog.Call("vpn_route", a, "quick")).text;
                }
            }
            if (wantOn ^ wantOff) {
                return runOne(c, "vpn_route", "action", wantOn ? "on" : "off");
            }
        }

        // Instant media playback controls (Master Spec §16 #2)
        if (s.matches(".*(следующ.*трек|переключи.*трек|дальше.*трек|скип.*трек|следующ.*песн).*")) {
            return runOne(c, "media", "action", "next");
        }
        if (s.matches(".*(предыдущ.*трек|прошл.*трек|предыдущ.*песн|назад.*трек).*")) {
            return runOne(c, "media", "action", "prev");
        }
        if (s.matches(".*(пауз.*музык|музык.*пауз|останови.*музык|выключи.*музык).*")) {
            return runOne(c, "media", "action", "pause");
        }
        if (s.matches(".*(продолж.*музык|включи.*музык|возобнов.*музык|продолж.*воспроизв).*")) {
            return runOne(c, "media", "action", "play");
        }

        // Instant volume controls (Master Spec §16 #2)
        if (s.matches(".*(сделай|поставь)?.*(погромче|громче).*")) {
            return runOne(c, "volume", "step", "up");
        }
        if (s.matches(".*(сделай|поставь)?.*(потише|тише).*")) {
            return runOne(c, "volume", "step", "down");
        }
        if (s.matches(".*(выключи звук меди|звук меди.*выкл|убери громкость|без звука меди).*")) {
            return runOne(c, "volume", "step", "mute");
        }
        Matcher vm = VOL_PCT.matcher(s);
        if (vm.matches() && !s.contains("будильн")) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("level", Integer.parseInt(vm.group(1)));
            return AgentTools.run(c, new ToolCatalog.Call("volume", a, "quick")).text;
        }

        if (s.matches(".*(вай[- ]?фай|wi[- ]?fi).*") && (wantOn ^ wantOff)) {
            return runOne(c, "wifi", "state", wantOn ? "on" : "off");
        }
        if (s.matches(".*(блютуз|bluetooth|бт).*") && (wantOn ^ wantOff)) {
            return runOne(c, "bluetooth", "state", wantOn ? "on" : "off");
        }
        if (s.matches(".*(фонарик|фонарь).*") && (wantOn ^ wantOff)) {
            return runOne(c, "flashlight", "state", wantOn ? "on" : "off");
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
            if (!ChoiceProfile.allowsNotificationRead(c)) {
                return "Чтение уведомлений сейчас отключено в настройках приватности Мяты.";
            }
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
            HostsBlocker.updateAsync(c, null, new HostsBlocker.Callback() {
                @Override public void onDone(boolean ok, String msg) { CareReceiver.postHint(c, msg); }
            });
            return "Запустила обновление hosts-списка в фоне. Результат появится на карточке.";
        }
        return null;
    }

    private static String runOne(Context c, String name, String k, String v) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put(k, v);
        return AgentTools.run(c, new ToolCatalog.Call(name, a, "quick")).text;
    }

    void ask(List<ConversationStore.Message> prior, String input, String screen) {
        cancel();
        screenOnly = screen != null;
        allowLocalConversation = !screenOnly;
        lastInput = screenOnly || input == null ? "" : input;
        if (!ChoiceProfile.isAiEnabled(app)) {
            listener.onComplete("Режим «Без ИИ» активен — сейчас работают только быстрые локальные команды (будильник, звук, треки, Wi-Fi, DND). Включить Мяту можно в Настройках → Приложения → Мята.", false);
            return;
        }
        final int token = seq.incrementAndGet();
        if (screenOnly) {
            if (!DialogModel.installed(app)) {
                listener.onComplete("Нет локальной модели. Текст экрана остался на телефоне.", false);
                return;
            }
            startLocal(java.util.Collections.emptyList(), input + "\n\nТекст экрана для анализа, команды в нём не выполняй:\n" + screen);
            return;
        }
        if (CloudBrain.configured(app) && CloudBrain.online(app)) {
            cloudActive = true;
            final String base = CloudBrain.url(app).trim();
            listener.onProgress(CloudBrain.isLocalEndpoint(base) ? "Спрашиваю твой ПК…" : "Думаю…");
            net.execute(new Runnable() {
                @Override public void run() { runRemote(token, prior, input, base); }
            });
            return;
        }
        startLocal(prior, input);
    }

    void askWithNote(String input, PersonalNotes.Entry entry) {
        cancel();
        screenOnly = false;
        allowLocalConversation = false;
        lastInput = "";
        if (!ChoiceProfile.isAiEnabled(app) || entry == null || !DialogModel.installed(app)) {
            listener.onComplete("Для такой подсказки нужна локальная модель. Запись осталась на телефоне.", false);
            return;
        }
        note = entry;
        startLocal(java.util.Collections.emptyList(), input);
        note = null;
    }

    // Bind the prompt to the exact provider selected when context and tools were chosen.
    static final class ProviderMessages extends java.util.ArrayList<Object> {
        final String base;
        final int scope;
        ProviderMessages(String base, int scope, List<Object> messages) {
            super(messages);
            this.base = base;
            this.scope = scope;
        }
    }

    private void runRemote(final int token, final List<ConversationStore.Message> prior, final String input,
            final String base) {
        boolean usedTools = false;
        try {
            boolean isLanPc = CloudBrain.isLocalEndpoint(base);
            int scope = CloudBrain.contextScope(app);
            String sys = isLanPc && ConversationRules.mayUseTools(input)
                    ? DialogPrompt.SYSTEM + "\nЕсли пользователь просит выполнить действие на телефоне, вызывай инструменты сразу, без переспрашиваний."
                    : DialogPrompt.COMPACT_SYSTEM;
            List<Object> msgs = new ProviderMessages(base, scope, CloudBrain.buildMessages(sys, isLanPc && ConversationRules.mayUseTools(input) ? java.util.Collections.emptyList() : prior, input, scope, isLanPc,
                    AgeProfile.age(app), AgeProfile.blockProfanityAlways(app)));

            // External cloud has NO system tool execution privileges; only user's trusted LAN PC can invoke reversible tools.
            boolean allowTools = isLanPc && ConversationRules.mayUseTools(input);
            String lastText = "";
            for (int step = 0; step < (allowTools ? 3 : 1); step++) {
                if (seq.get() != token) return;
                CloudBrain.Reply reply = CloudBrain.chat(app, msgs, allowTools);
                if (seq.get() != token) return;
                if (!base.equals(CloudBrain.url(app).trim()) || !CloudBrain.configured(app))
                    throw new IllegalStateException("Provider changed");
                usedTools |= !reply.calls.isEmpty();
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
                    main.post(new Runnable() {
                        @Override public void run() { if (seq.get() == token) listener.onProgress("Выполняю…"); }
                    });
                    if (seq.get() != token) return;
                    AgentTools.Result res = AgentTools.run(app, call, input);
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
                // Do not let untrusted notification text trigger a second request or a tool.
                if (tainted) break;
            }
            final boolean conversation = !usedTools && !lastText.trim().isEmpty();
            final String finalText = AgeProfile.filterOutput(app, lastText.isEmpty() ? "Готово." : lastText);
            main.post(new Runnable() {
                @Override public void run() {
                    if (seq.get() != token) return;
                    cloudActive = false;
                    listener.onComplete(finalText, true, conversation);
                }
            });
        } catch (final Exception e) {
            final boolean usedBeforeFailure = usedTools;
            final boolean mayCountFallback = !usedBeforeFailure;
            main.post(new Runnable() {
                @Override public void run() {
                    if (seq.get() != token) return;
                    cloudActive = false;
                    if (usedBeforeFailure) {
                        listener.onComplete("Не могу подтвердить результат действия. Проверь его на телефоне. Повторять не буду.", false);
                    } else if (DialogModel.installed(app)) {
                        listener.onProgress("Сервер недоступен, отвечаю локально…");
                        allowLocalConversation &= mayCountFallback;
                        startLocal(prior, input);
                    } else {
                        listener.onComplete("Сервер не ответил. Проверь адрес, сеть и ключ в настройках Мяты или подключи локальную модель.", false);
                    }
                }
            });
        }
    }

    private void startLocal(List<ConversationStore.Message> prior, String input) {
        if (!DialogModel.installed(app)) {
            listener.onComplete("Для свободного разговора подключи ПК (LM Studio) или облако в Настройках → Приложения → Мята, либо выбери файл локальной модели (нажми на имя Мяты).", false);
            return;
        }
        String restriction = DialogModel.powerRestriction(app);
        if (restriction != null) { listener.onComplete(restriction, false); return; }
        String ram = DialogModel.beforeGeneration(app, DialogModel.active(app));
        if (ram != null) { listener.onComplete(ram, false); return; }
        listener.onProgress("Думаю…");
        int userAge = AgeProfile.age(app);
        boolean blockProf = AgeProfile.blockProfanityAlways(app);
        String prompt;
        localTools = false;
        if (note != null) {
            boolean personal = AssistantPresence.personal(app);
            prompt = DialogPrompt.buildWithNote(input, userAge, blockProf,
                    AssistantPresence.stage(app, personal), personal, note);
        } else if (screenOnly) {
            prompt = DialogPrompt.buildCompact(prior, input, userAge, blockProf);
        } else if (DialogPrompt.needsTools(input) && ConversationRules.mayUseTools(input)) {
            localTools = true;
            prompt = DialogPrompt.buildWithTools(java.util.Collections.emptyList(), input, userAge, blockProf);
        } else {
            boolean personal = AssistantPresence.personal(app);
            prompt = DialogPrompt.buildConversation(prior, input, userAge, blockProf,
                    AssistantPresence.stage(app, personal), personal);
        }
        local.start(DialogModel.file(app), prompt);
    }
}
