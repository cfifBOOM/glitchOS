package app.contouros.home;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Full-screen Ani-style Myata companion screen:
 * - Full-bleed edge-to-edge animated PresenceView filling the entire display.
 * - Floating translucent glass controls & lower-third dialogue overlay.
 * - Replaces the primary setup wizard after initial setup: offers inline 3-choice pills
 *   or launches ChoiceWizardActivity directly on request.
 */
public final class AssistantActivity extends Activity implements DialogSession.Observer {
    static final String SHOW_WELCOME = "show_welcome";
    static final String WELCOME_DONE = "welcome_done";
    private static long lastClose = -1;
    private static final int PICK_MODEL = 23;
    private static final int IMPORT_PROFILE = 398;
    private static final int EXPORT_PROFILE = 399;

    private SharedPreferences quietPrefs;
    private DialogSession session;
    private ConversationStore memory;
    private PersonalNotes.Entry sourceNote;
    private long noteShownAt;
    private boolean noteVisible;
    private boolean pendingNote;
    private String partial;
    private Button sendButton, stopButton;
    private TextView screenChip, aside;
    private AssistantCue.DraftRestarts drafts;
    private boolean mayShowAside;
    private boolean asideOffered;

    private String pendingScreen;
    private final PowerManager.OnThermalStatusChangedListener thermal = ignored -> checkPower();
    private PresenceView character;
    private GlitchOverlayView glitchOverlay;
    private LinearLayout chrome;
    private TextView speech;
    private TextView question;
    private LinearLayout choices;
    private LinearLayout configChipsRow;
    private HorizontalScrollView configChipsScroll;
    private Button yes, no, callBack;
    private PresenceMode displayedMode;
    private EditText input;
    private ScrollView conversation;
    private boolean history, resumed, typing, immersiveChromeDimmed;
    private String reply;
    private int pendingConfigCategory = -1;

    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (p, key) -> refresh();
    private final BroadcastReceiver powerChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (resumed) { AssistantPresence.observe(AssistantActivity.this); checkPower(); deliverBatteryCue(); refresh(); }
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarContrastEnforced(false);
        quietPrefs = getSharedPreferences(QuietTile.PREFERENCES, MODE_PRIVATE);
        session = DialogSession.get(this);
        memory = session.memory();

        List<ConversationStore.Message> messages = memory.read();
        boolean firstMeeting = state == null && !session.isActive()
                && AssistantPresence.openedChat(this, !messages.isEmpty());
        if (session.isActive()) {
            partial = session.currentPartial() != null ? session.currentPartial() : "Думаю…";
            reply = "Я здесь.";
        } else if (state != null) {
            reply = state.getString("reply", "Я здесь.");
            history = state.getBoolean("history");
            pendingConfigCategory = state.getInt("pending_cat", -1);
        } else if (messages.isEmpty()) {
            reply = firstMeeting ? AssistantCue.reply(AssistantPresence.stage(this)) : "Слушаю.";
            if (firstMeeting) memory.addReply(reply, false);
        } else if (AssistantPresence.read(this) == PresenceMode.HERE
                && lastClose >= 0 && SystemClock.elapsedRealtime() - lastClose < 6000) {
            reply = AssistantPresence.stage(this) < 6 ? "Что-то ещё?" : "Я ещё здесь.";
            memory.addReply(reply, false);
        } else {
            AssistantPresence.observe(this);
            String careHint = CareReceiver.consumeDialogHint(this);
            String batteryCue = careHint == null ? AssistantPresence.consumePendingBatterySpeech(this) : null;
            String missedGreeting = (careHint == null && batteryCue == null) ? AssistantPresence.consumeMissedGreeting(this) : null;
            mayShowAside = careHint == null && batteryCue == null && missedGreeting == null;
            if (careHint != null) {
                reply = careHint;
                memory.addReply(reply, false);
                AssistantPresence.recordInteraction(this);
            } else if (batteryCue != null) {
                reply = batteryCue;
                memory.addReply(reply, false);
                AssistantPresence.recordInteraction(this);
            } else if (missedGreeting != null) {
                reply = missedGreeting;
                presentingAside = AssistantCue.EVENING_REPLY.equals(reply);
                memory.addReply(reply, false);
            } else {
                ConversationStore.Message last = messages.get(messages.size() - 1);
                reply = last.owner ? "Ответ прерван. Можешь повторить вопрос." : resumeLine(last.text);
            }
        }
        render();
        if (state != null) input.setText(state.getString("draft", ""));
        handleScreenIntent(getIntent());
        WindowInsetsController ctrl = getWindow().getInsetsController();
        if (ctrl != null) ctrl.setSystemBarsAppearance(0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        syncKeepScreenOn();
    }

    @Override public void onSessionProgress(long requestId, String text) {
        partial = AgeProfile.filterOutput(this, text);
        if (!history && speech != null) speech.setText(partial);
        syncKeepScreenOn();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleScreenIntent(intent);
    }

    private void handleScreenIntent(Intent intent) {
        discardScreen();
        if (intent == null) return;
        String summary = ScreenContextCapture.consume(intent);
        if (summary == null || summary.trim().isEmpty()) return;
        clearAside();
        pendingScreen = summary;
        screenChip.setVisibility(View.VISIBLE);
        if (input.getText().toString().trim().isEmpty()) {
            input.setText("Что тут на экране?");
            input.setSelection(input.getText().length());
        }
    }

    private void discardScreen() {
        pendingScreen = null;
        if (screenChip != null) screenChip.setVisibility(View.GONE);
    }

    @Override public void onSessionComplete(long requestId, String text, boolean generated) {
        partial = null;
        if (pendingNote) {
            pendingNote = false;
            if (!generated) sourceNote = null;
            noteVisible = true;
        }
        reply = AgeProfile.filterOutput(this, text);
        updateSpeech();
        refresh();
        syncKeepScreenOn();
    }

    private void syncKeepScreenOn() {
        boolean busy = session != null && session.isActive();
        if (busy) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if (sendButton != null && stopButton != null) {
            sendButton.setVisibility(busy ? View.GONE : View.VISIBLE);
            stopButton.setVisibility(busy ? View.VISIBLE : View.GONE);
        }
        if (busy && immersiveChromeDimmed) toggleImmersiveChrome();
    }

    private void render() {
        FrameLayout host = new FrameLayout(this);
        host.setBackgroundColor(0xff090d12);

        // Layer 0: True Full-Screen Ani-style animated PresenceView (never shrinks when typing!)
        character = new PresenceView(this);
        character.setFullPortrait(true);
        character.setFullBleed(true);
        character.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        character.setContentDescription("Мята. Коснись для чистого вида или удерживай для настроек модели");
        character.setFocusable(true);
        character.setOnClickListener(v -> toggleImmersiveChrome());
        character.setOnLongClickListener(v -> { configureModel(); return true; });
        host.addView(character, new FrameLayout.LayoutParams(-1, -1));

        // Layer 1: Floating translucent glass chrome over full-screen character
        chrome = new LinearLayout(this);
        chrome.setOrientation(LinearLayout.VERTICAL);
        chrome.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsets.Type.ime());
            v.setPadding(dp(14) + safe.left, safe.top + dp(6), dp(14) + safe.right, Math.max(safe.bottom, keyboard.bottom) + dp(8));
            typing = insets.isVisible(WindowInsets.Type.ime());
            sizeConversation();
            return insets;
        });

        // Top floating translucent bar
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, dp(2), 0, dp(6));

        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        backLp.setMarginEnd(dp(8));
        Button back = glassButton("‹", this::finish);
        back.setContentDescription("Назад");
        top.addView(back, backLp);

        // Reserve both actions at their natural width. Only the model label can wrap.
        TextView namePill = label("Мята · " + (CloudBrain.configured(this) ? "ПК/Облако" : "Офлайн"), 13, 0xffbbf2cf);
        MintTypography.applyDotHeader(this, namePill);
        namePill.setGravity(Gravity.CENTER);
        namePill.setMaxLines(2);
        namePill.setEllipsize(android.text.TextUtils.TruncateAt.END);
        namePill.setMinHeight(dp(48));
        namePill.setPadding(dp(8), dp(6), dp(8), dp(6));
        namePill.setBackground(glassSurface(0x77101620, 20));
        namePill.setOnClickListener(v -> configureModel());
        LinearLayout.LayoutParams modeLp = new LinearLayout.LayoutParams(0, -2, 1f);
        modeLp.setMarginEnd(dp(8));
        top.addView(namePill, modeLp);

        Button historyButton = glassButton("История", () -> { history = !history; updateSpeech(); });
        historyButton.setSingleLine(true);
        historyButton.setLetterSpacing(0f);
        historyButton.setMinHeight(dp(48));
        top.addView(historyButton, new LinearLayout.LayoutParams(-2, -2));
        chrome.addView(top);

        // Open middle space letting full-screen Мята shine like Ani in Grok
        View spacer = new View(this);
        spacer.setOnClickListener(v -> toggleImmersiveChrome());
        spacer.setOnLongClickListener(v -> { configureModel(); return true; });
        chrome.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Floating translucent glass dialogue bubble in lower third
        conversation = new ScrollView(this);
        conversation.setFillViewport(false);
        conversation.setVerticalScrollBarEnabled(false);
        conversation.setBackground(glassSurface(0x9A101620, 20));
        conversation.setClipToOutline(true);

        LinearLayout dialogue = new LinearLayout(this);
        dialogue.setOrientation(LinearLayout.VERTICAL);

        speech = label("", 18, 0xffeff4f8);
        speech.setPadding(dp(16), dp(13), dp(16), dp(10));
        dialogue.addView(speech);

        // These observations stay out of transcripts, model prompts, exports and notifications.
        aside = label("", 15, 0xffbbf2cf);
        aside.setPadding(dp(16), dp(4), dp(16), dp(14));
        aside.setVisibility(View.GONE);
        aside.setSaveEnabled(false);
        aside.setOnClickListener(v -> clearAside());
        dialogue.addView(aside);

        question = label("", 15, 0xffefeafa);
        question.setPadding(dp(16), 0, dp(16), dp(6));
        dialogue.addView(question);

        choices = new LinearLayout(this);
        choices.setPadding(dp(12), 0, dp(12), dp(10));
        yes = glassButton("", () -> answerChoice(true));
        no = glassButton("", () -> answerChoice(false));
        callBack = glassButton("Позвать обратно", () -> sendText("Вернись"));
        choices.addView(yes, new LinearLayout.LayoutParams(0, dp(38), 1));
        LinearLayout.LayoutParams noLp = new LinearLayout.LayoutParams(0, dp(38), 1);
        noLp.leftMargin = dp(8);
        choices.addView(no, noLp);
        choices.addView(callBack, new LinearLayout.LayoutParams(-2, dp(38)));
        dialogue.addView(choices);

        // Inline 3-Choice configuration pills (replaces first-time wizard in conversation!)
        configChipsScroll = new HorizontalScrollView(this);
        configChipsScroll.setHorizontalScrollBarEnabled(false);
        configChipsRow = new LinearLayout(this);
        configChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        configChipsRow.setPadding(dp(12), 0, dp(12), dp(12));
        configChipsScroll.addView(configChipsRow);
        configChipsScroll.setVisibility(View.GONE);
        dialogue.addView(configChipsScroll);

        conversation.addView(dialogue, new ScrollView.LayoutParams(-1, -2));
        chrome.addView(conversation, new LinearLayout.LayoutParams(-1, -2));

        // Dismissible screen-share context chip above composer
        screenChip = label("Текст экрана · только на телефоне  ✕", 12, 0xffbbf2cf);
        screenChip.setPadding(dp(12), dp(6), dp(12), dp(6));
        screenChip.setBackground(glassSurface(0xAA142620, 14));
        screenChip.setVisibility(View.GONE);
        screenChip.setOnClickListener(v -> discardScreen());
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(-2, -2);
        scLp.topMargin = dp(6);
        chrome.addView(screenChip, scLp);

        // Floating glass composer capsule
        LinearLayout composer = new LinearLayout(this);
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setPadding(0, dp(10), 0, dp(2));

        input = new EditText(this);
        input.setSingleLine(true);
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable s) {
                if (drafts == null || !input.hasFocus() || !resumed || pendingScreen != null
                        || history || session.isActive() || pendingConfigCategory >= 0) return;
                if (drafts.edited(s.length()) && CareReceiver.personalAsidesAllowed(AssistantActivity.this)) {
                    showAside("Три раза с чистого листа. А зачем тебе идеальное начало? Давай с середины. Я подхвачу.");
                    asideOffered = true;
                    drafts = null;
                }
            }
        });
        input.setHint("Сказать Мяте…");
        input.setTextSize(16);
        input.setTextColor(0xffeff4f8);
        input.setHintTextColor(0xffa2b0bd);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setBackground(glassSurface(0xBC141C26, 25));
        input.setPadding(dp(18), 0, dp(14), 0);
        input.setOnEditorActionListener((v, action, event) -> { if (action == EditorInfo.IME_ACTION_SEND) { send(); return true; } return false; });
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0, dp(50), 1);
        inputLp.setMarginEnd(dp(8));
        composer.addView(input, inputLp);

        // One fixed slot: the same thumb target sends or cancels the current request.
        FrameLayout composerAction = new FrameLayout(this);
        sendButton = glassButton("↑", this::send);
        sendButton.setContentDescription("Отправить сообщение");
        sendButton.setTextColor(0xff090d12);
        sendButton.setTextSize(19);
        sendButton.setBackground(solidPill(0xffbbf2cf, 25));
        composerAction.addView(sendButton, new FrameLayout.LayoutParams(-1, -1));

        stopButton = glassButton("Стоп", this::cancelDialog);
        stopButton.setContentDescription("Остановить ответ");
        stopButton.setTextColor(0xff090d12);
        stopButton.setTextSize(14);
        stopButton.setPadding(0, 0, 0, 0);
        stopButton.setBackground(solidPill(0xffbbf2cf, 25));
        composerAction.addView(stopButton, new FrameLayout.LayoutParams(-1, -1));
        boolean busy = session != null && session.isActive();
        sendButton.setVisibility(busy ? View.GONE : View.VISIBLE);
        stopButton.setVisibility(busy ? View.VISIBLE : View.GONE);
        composer.addView(composerAction, new LinearLayout.LayoutParams(dp(68), dp(50)));
        chrome.addView(composer);

        host.addView(chrome, new FrameLayout.LayoutParams(-1, -1));

        glitchOverlay = new GlitchOverlayView(this);
        host.addView(glitchOverlay, new FrameLayout.LayoutParams(-1, -1));

        setContentView(host);
        chrome.requestApplyInsets();
        updateSpeech();
        refresh();
    }

    private void toggleImmersiveChrome() {
        if (!immersiveChromeDimmed && session != null && session.isActive()) return;
        immersiveChromeDimmed = !immersiveChromeDimmed;
        if (immersiveChromeDimmed) {
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null && input != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
        if (chrome != null) {
            chrome.animate().alpha(immersiveChromeDimmed ? 0.14f : 1.0f).setDuration(220L).start();
        }
    }

    private void send() {
        if (session != null && session.isActive()) return;
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        clearAside();  // An outgoing message is not a discarded draft.
        input.setText("");
        if (immersiveChromeDimmed) toggleImmersiveChrome();
        sendText(text);
    }

    private void clearAside() {
        if (drafts != null) drafts.reset();
        if (aside == null) return;
        aside.setVisibility(View.GONE);
        aside.setText("");
    }

    private void showAside(String line) {
        if (line.isEmpty()) return;
        aside.setText(line);
        aside.setVisibility(View.VISIBLE);
        aside.post(() -> {
            if (aside.isShown()) conversation.fullScroll(ScrollView.FOCUS_DOWN);
        });
    }

    private void sendText(String text) {
        clearAside();
        long elapsed = SystemClock.elapsedRealtime() - noteShownAt;
        PersonalNotes.Entry previous = noteVisible && elapsed >= 0 && elapsed < 600_000L ? sourceNote : null;
        sourceNote = null;
        pendingNote = noteVisible = false;
        String screen = pendingScreen;
        discardScreen();  // A local command, denial or STOP consumes the attachment too.
        session.cancelSilent();
        AssistantPresence.recordInteraction(this);
        boolean memoryRequest = PersonalNotes.explicitCommand(text);
        if (!memoryRequest && screen == null) AgeProfile.observeUserMessage(this, text);

        // Hard 18+ request guard for minors before even reaching model
        if (AgeProfile.age(this) < 18 && AgePolicy.isAdult18PlusTopic(text)) {
            if (memoryRequest || screen != null) {
                pendingConfigCategory = -1;
                history = false;
                partial = null;
                reply = "С этой темой не помогу из-за возрастных настроек.";
                noteVisible = true;
                updateSpeech();
                refresh();
                syncKeepScreenOn();
                return;
            }
            memory.addUser(text, false);
            pendingConfigCategory = -1;
            respond("Я не могу предлагать или обсуждать контент 18+ из-за возрастных настроек телефона.");
            return;
        }

        if (memoryRequest && (screen != null || !ChoiceProfile.isAiEnabled(this))) {
            noteVisible = true;
            pendingConfigCategory = -1;
            partial = null;
            history = false;
            reply = screen != null ? "Отправь просьбу о памяти отдельно от экрана." : "Мята выключена. Память не меняла.";
            updateSpeech();
            refresh();
            syncKeepScreenOn();
            return;
        }
        if (screen == null && ChoiceProfile.isAiEnabled(this)) {
            PersonalNotes.Decision decision;
            try {
                decision = new NoteStore(getNoBackupFilesDir()).process(text, previous, System.currentTimeMillis());
            } catch (IOException | RuntimeException e) {
                String exact = ConversationRules.answer(text);
                decision = exact != null ? PersonalNotes.Decision.answer(exact) : PersonalNotes.memoryCommand(text) ? PersonalNotes.Decision.answer(
                        "Не могу проверить личную память. Ничего не подтверждаю.") : null;
            }
            if (decision != null) {
                getSharedPreferences("assistant_command", MODE_PRIVATE).edit().remove("awaiting_time").apply();
                pendingConfigCategory = -1;
                partial = null;
                history = false;
                sourceNote = decision.hint;
                noteShownAt = SystemClock.elapsedRealtime();
                noteVisible = true;
                if (decision.reply != null) {
                    reply = AgeProfile.filterOutput(this, decision.reply);
                    updateSpeech();
                    refresh();
                } else {
                    pendingNote = true;
                    partial = "Думаю…";
                    updateSpeech();
                    session.askWithNote(text, decision.hint);
                }
                syncKeepScreenOn();
                return;
            }
        }

        DndCommand dnd = DndCommand.parse(text);
        if (dnd.action != DndCommand.Action.NONE) {
            pendingConfigCategory = -1;
            partial = null;
            memory.addUser(text, false);
            if (dnd.action == DndCommand.Action.STATUS) {
                respond(DndControl.status(this));
            } else if (!DndControl.start(this, dnd)) {
                respond("Открой режимы в настройках Android. " + DndControl.status(this));
            }
            return;
        }

        AssistantShortcuts.Screen shortcut = AssistantShortcuts.parse(text);
        if (shortcut != AssistantShortcuts.Screen.NONE) {
            pendingConfigCategory = -1;
            partial = null;
            syncKeepScreenOn();
            Class<?> target = shortcut == AssistantShortcuts.Screen.GAMES
                    ? MyataGamesActivity.class : ConsoleActivity.class;
            try {
                // Deliberately pass no extras: ConsoleActivity supports a separate initial command.
                startActivity(new Intent(this, target));
            } catch (android.content.ActivityNotFoundException | SecurityException e) {
                respond("Не удалось открыть экран.");
            }
            return;
        }

        List<ConversationStore.Message> prior = memory.read();
        boolean discussion = ConversationRules.discussion(text);
        OfflineCommand request = OfflineCommand.parse(text);

        // Conversational replacement for first-time setup wizard: detect category ask -> offer 3 inline choices!
        int askedCat = !discussion && request.kind == OfflineCommand.Kind.UNKNOWN ? BrainRouter.detectInteractiveSetupCategory(text) : -1;
        if (askedCat >= 0) {
            memory.addUser(text, false);
            pendingConfigCategory = askedCat;
            String[] opts = ChoiceProfile.displayLabels(askedCat);
            respond("Настройка «" + ChoiceProfile.categoryTitle(askedCat) + "» — выбери один из 3 вариантов ниже или открой экран первичной настройки:\n• "
                    + opts[0] + "\n• " + opts[1] + "\n• " + opts[2]);
            return;
        }
        pendingConfigCategory = -1;

        String quick = ConversationRules.canUseQuickAction(text) && request.kind == OfflineCommand.Kind.UNKNOWN ? BrainRouter.tryQuickAction(this, text) : null;
        if (quick != null) {
            memory.addUser(text, false);
            respond(quick);
            return;
        }
        String command = LocalAssistant.reply(this, text, request);
        if (command != null) {
            memory.addUser(text, request.kind == OfflineCommand.Kind.NEW_DIALOG);
            respond(command);
            return;
        }
        partial = "Думаю…";
        history = false;
        updateSpeech();
        session.ask(prior, text, request.kind == OfflineCommand.Kind.NEW_DIALOG, screen);
        syncKeepScreenOn();
    }

    private void rebuildConfigChips() {
        if (configChipsRow == null || configChipsScroll == null) return;
        configChipsRow.removeAllViews();
        if (history || pendingConfigCategory < 0 || pendingConfigCategory >= ChoiceProfile.CATEGORY_COUNT) {
            configChipsScroll.setVisibility(View.GONE);
            return;
        }
        final int cat = pendingConfigCategory;
        int cur = ChoiceProfile.get(this, cat);
        int[] order = ChoiceProfile.displayOrder();
        for (int i = 0; i < order.length; i++) {
            final int choice = order[i];
            Button chip = glassButton((cur == choice ? "✓ " : "") + ChoiceProfile.profileName(choice), () -> {
                ChoiceProfile.set(AssistantActivity.this, cat, choice);
                pendingConfigCategory = -1;
                String applied = ChoiceProfile.optionLabels(cat)[choice];
                ActionJournal.add(AssistantActivity.this, ChoiceProfile.categoryTitle(cat) + ": " + ChoiceProfile.profileName(choice), null, null);
                if (choice == ChoiceProfile.CUSTOM) {
                    startActivity(new Intent(AssistantActivity.this, ChoiceWizardActivity.class)
                            .putExtra(ChoiceWizardActivity.EXTRA_FOCUS_CATEGORY, cat));
                }
                respond("Готово! Применила для «" + ChoiceProfile.categoryTitle(cat) + "»: " + applied + ".");
            });
            if (cur == choice) {
                chip.setTextColor(0xff090d12);
                chip.setBackground(solidPill(0xffbbf2cf, 18));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
            if (i > 0) lp.leftMargin = dp(6);
            configChipsRow.addView(chip, lp);
        }
        Button openWiz = glassButton("Экран первичной настройки →", () -> {
            pendingConfigCategory = -1;
            updateChoices();
            startActivity(new Intent(AssistantActivity.this, ChoiceWizardActivity.class)
                    .putExtra(ChoiceWizardActivity.EXTRA_FOCUS_CATEGORY, cat));
        });
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-2, dp(36));
        wlp.leftMargin = dp(6);
        configChipsRow.addView(openWiz, wlp);
        configChipsScroll.setVisibility(View.VISIBLE);
    }

    private void cancelDialog() {
        discardScreen();
        String msg = session.cancelByUser();
        if (msg != null) {
            partial = null;
            noteVisible = pendingNote = false;
            sourceNote = null;
            reply = msg;
            updateSpeech();
        }
        syncKeepScreenOn();
    }

    private void checkPower() {
        if (!session.isActive()) return;
        String restriction = DialogModel.powerRestriction(this);
        if (restriction != null) { cancelDialog(); respond(restriction); }
    }

    private void configureModel() {
        ModelCatalog active = DialogModel.active(this);
        String description = active == null ? "Для разговора без сети выбери локальную модель."
                : "Без сети · Qwen3.5 " + active.label;
        if (DialogModel.importing()) description += "\nПроверяю и копирую файл.";
        if (CloudBrain.configured(this)) description += "\nДля обычного чата при доступной сети сначала используется настроенный сервер.";
        description += "\n\nВозраст и защита · " + AgeProfile.summary(this);
        new AlertDialog.Builder(this).setTitle("Мята · Модель и профиль").setMessage(description)
                .setPositiveButton("Модели", (d, w) -> showLocalModels())
                .setNeutralButton("Профиль", (d, w) -> showProfileMenu())
                .setNegativeButton("Закрыть", null).show();
    }

    private void showLocalModels() {
        ModelCatalog[] models = ModelCatalog.values();
        ModelCatalog active = DialogModel.active(this);
        String[] rows = new String[models.length + 1];
        for (int i = 0; i < models.length; i++) {
            ModelCatalog m = models[i];
            rows[i] = (m == active ? "✓ " : DialogModel.present(this, m) ? "" : "+ ")
                    + m.label + " · " + ModelCatalog.gb(m.bytes);
        }
        rows[models.length] = "Настройки Мяты";
        new AlertDialog.Builder(this).setTitle("Мята · Qwen3.5")
                .setItems(rows, (d, index) -> {
                    if (index == models.length) startActivity(HomeSettingsActivity.page(this, "ai"));
                    else showModelDetails(models[index]);
                }).setNegativeButton("Закрыть", null).show();
    }

    private void showModelDetails(ModelCatalog model) {
        if (DialogModel.importing()) { showModelMessage("Дождись завершения копирования."); return; }
        boolean present = DialogModel.present(this, model);
        boolean active = DialogModel.active(this) == model;
        String text = active ? "Сейчас выбрана для локальных ответов." : present
                ? "Копия уже на телефоне." : "Выбери GGUF на телефоне. Версию проверю по содержимому.";
        if (model != ModelCatalog.Q4) text += "\n\nЭкспериментальная 9B. На 6T скорость и расход памяти ещё проверяются.";
        String restriction = DialogModel.memoryRestriction(this, model);
        if (restriction != null) text += "\n\n" + restriction;
        text += "\n\n" + model.filename + "\n" + ModelCatalog.gb(model.bytes);
        AlertDialog.Builder box = new AlertDialog.Builder(this).setTitle("Qwen3.5 " + model.label)
                .setMessage(text).setNegativeButton("Назад", (d, w) -> showLocalModels());
        if (!present) {
            box.setPositiveButton("Выбрать GGUF", (d, w) -> {
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                        .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY, true);
                try { startActivityForResult(picker, PICK_MODEL); }
                catch (android.content.ActivityNotFoundException e) { showModelMessage("На телефоне не найден системный выбор файлов."); }
            });
        } else {
            if (!active) box.setPositiveButton("Выбрать", (d, w) -> {
                if (session.isActive()) { showModelMessage("Сначала дождись ответа или останови его."); return; }
                showModelMessage(DialogModel.select(this, model));
            });
            box.setNeutralButton("Удалить", (d, w) ->
                    new AlertDialog.Builder(this).setTitle("Удалить копию " + model.label + "?")
                            .setMessage("Исходный GGUF и история чата останутся."
                                    + (active ? " Для разговора без сети нужно будет выбрать модель заново." : ""))
                            .setNegativeButton("Отмена", null)
                            .setPositiveButton("Удалить", (confirm, which) -> {
                                if (session.isActive()) { showModelMessage("Сначала дождись ответа или останови его."); return; }
                                showModelMessage(DialogModel.remove(this, model));
                            }).show());
        }
        box.show();
    }



    private void showProfileMenu() {
        new AlertDialog.Builder(this).setTitle("Профиль Мяты (без ключей и паролей)")
                .setItems(new String[]{"Экспортировать историю (JSON)", "Импортировать профиль (JSON)", "Открыть экран первичной настройки"}, (d, which) -> {
                    if (which == 0) {
                        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json")
                                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "myata-profile.json");
                        try { startActivityForResult(i, EXPORT_PROFILE); }
                        catch (android.content.ActivityNotFoundException e) { showModelMessage("Выбор файлов недоступен."); }
                    } else if (which == 1) {
                        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY, true);
                        try { startActivityForResult(i, IMPORT_PROFILE); }
                        catch (android.content.ActivityNotFoundException e) { showModelMessage("Выбор файлов недоступен."); }
                    } else {
                        startActivity(new Intent(this, ChoiceWizardActivity.class));
                    }
                }).setNegativeButton("Отмена", null).show();
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == DndControl.REQUEST) {
            respond(DndControl.result(this, result, data));
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (code == IMPORT_PROFILE) { importProfile(data.getData()); return; }
        if (code == EXPORT_PROFILE) { exportProfile(data.getData()); return; }
        if (code != PICK_MODEL) return;
        android.widget.Toast.makeText(this, "Проверяю файл модели…", android.widget.Toast.LENGTH_LONG).show();
        DialogModel.importFile(this, data.getData(), this::showModelMessage);
    }

    private void exportProfile(Uri uri) {
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IOException();
            JSONArray rows = new JSONArray();
            for (ConversationStore.Message m : memory.read()) {
                JSONObject o = new JSONObject().put("owner", m.owner).put("text", m.text);
                if (m.generated) o.put("generated", true);
                if (m.startsNewDialog) o.put("new_dialog", true);
                rows.put(o);
            }
            JSONObject root = new JSONObject()
                    .put("version", 1)
                    .put("assistant", "Мята")
                    .put("quiet", quietPrefs.getBoolean(QuietTile.QUIET, false))
                    .put("assistant_glitches_v1", AssistantPresence.glitchesEnabled(this))
                    .put("messages", rows);
            out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            showModelMessage("Профиль экспортирован (сообщений: " + rows.length() + ", без ключей/паролей).");
        } catch (Exception e) {
            showModelMessage("Не удалось экспортировать профиль.");
        }
    }

    private void importProfile(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] block = new byte[8192];
            int n;
            while ((n = in.read(block)) != -1) {
                if (buf.size() + n > 1048576) throw new IOException();
                buf.write(block, 0, n);
            }
            JSONObject profile = new JSONObject(new String(buf.toByteArray(), StandardCharsets.UTF_8));
            if (profile.getInt("version") != 1) throw new IOException();
            JSONArray rows = profile.getJSONArray("messages");
            if (rows.length() > ConversationStore.LIMIT) throw new IOException();
            for (int j = 0; j < rows.length(); j++) {
                JSONObject row = rows.getJSONObject(j);
                row.getBoolean("owner"); row.getString("text");
            }
            cancelDialog();
            if (!getSharedPreferences("assistant_conversation_v1", MODE_PRIVATE).edit().putString("messages", rows.toString()).commit()) {
                throw new IOException();
            }
            SharedPreferences.Editor ed = quietPrefs.edit();
            if (profile.has("quiet")) ed.putBoolean(QuietTile.QUIET, profile.getBoolean("quiet"));
            if (profile.has("assistant_glitches_v1")) ed.putBoolean(AssistantPresence.KEY_GLITCHES, profile.getBoolean("assistant_glitches_v1"));
            ed.apply();
            history = true; updateSpeech(); refresh();
            showModelMessage("Загружено сообщений: " + rows.length());
        } catch (Exception e) {
            showModelMessage("Не удалось импортировать профиль Мяты.");
        }
    }

    private void showModelMessage(String message) {
        if (!isFinishing() && !isDestroyed()) android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
    }

    private void answerChoice(boolean confirmed) {
        if (displayedMode != AssistantPresence.read(this)) { refresh(); return; }
        sendText(confirmed ? "Да" : "Нет");
    }

    private boolean deliverBatteryCue() {
        if (session.isActive()) return false;
        String cue = AssistantPresence.consumePendingBatterySpeech(this);
        if (cue != null) respond(cue);
        return cue != null;
    }

    private void respond(String text) {
        noteVisible = pendingNote = false;
        sourceNote = null;
        String safe = AgeProfile.filterOutput(this, text);
        clearAside();
        reply = safe;
        memory.addReply(safe, false);
        history = false;
        updateSpeech();
        refresh();
    }

    private void updateSpeech() {
        if (history) {
            StringBuilder b = new StringBuilder();
            for (ConversationStore.Message m : memory.read()) {
                b.append(m.owner ? "Ты: " : "Мята: ").append(m.text).append("\n\n");
            }
            speech.setTextSize(15);
            speech.setText(b.toString());
            conversation.post(() -> conversation.fullScroll(ScrollView.FOCUS_DOWN));
        } else {
            speech.setTextSize(18);
            speech.setText(partial == null ? reply : partial);
            conversation.scrollTo(0, 0);
        }
        updateChoices();
    }

    private void updateChoices() {
        displayedMode = AssistantPresence.read(this);
        if (history || displayedMode != PresenceMode.HERE || quietPrefs.getBoolean(QuietTile.QUIET, false)
                || pendingConfigCategory >= 0 || session.isActive()) clearAside();
        boolean permission = displayedMode == PresenceMode.ASKING;
        boolean offer = displayedMode == PresenceMode.BATTERY_OFFER;
        boolean asking = permission || offer;
        String prompt = permission ? AssistantPresence.PERMISSION_QUESTION : AssistantPresence.BATTERY_QUESTION;
        question.setText(prompt);
        question.setVisibility(!history && asking && !prompt.equals(reply) ? View.VISIBLE : View.GONE);
        choices.setVisibility(!history && (asking || displayedMode.isAway()) ? View.VISIBLE : View.GONE);
        yes.setText(permission ? "Можно предлагать" : "Открыть настройки");
        no.setText(permission ? "Без подсказок" : "Не сейчас");
        yes.setVisibility(asking ? View.VISIBLE : View.GONE);
        no.setVisibility(asking ? View.VISIBLE : View.GONE);
        callBack.setVisibility(displayedMode.isAway() && !asking ? View.VISIBLE : View.GONE);
        rebuildConfigChips();
        sizeConversation();
    }

    private void sizeConversation() {
        if (conversation == null) return;
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) conversation.getLayoutParams();
        if (params == null) return;
        int maxH = history ? dp(typing ? 200 : 340) : dp(typing ? 140 : 230);
        int desired = history ? maxH : ViewGroup.LayoutParams.WRAP_CONTENT;
        if (params.height != desired) {
            params.height = desired;
            conversation.setLayoutParams(params);
        }
    }

    private void refresh() {
        if (character == null) return;
        PowerManager power = getSystemService(PowerManager.class);
        updateChoices();
        boolean glitches = ChoiceProfile.glitchesAllowed(this);
        boolean moving = resumed && ValueAnimator.areAnimatorsEnabled() && (power == null || !power.isPowerSaveMode())
                && !quietPrefs.getBoolean(QuietTile.QUIET, false);
        Intent batt = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int battPct = AssistantPresence.percent(batt);
        boolean isCharging = AssistantPresence.plugged(batt);
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        boolean freshReturn = lastClose >= 0 && (SystemClock.elapsedRealtime() - lastClose) < 15000L;
        int pose = CharacterMood.chooseFullPose(hour, battPct, isCharging, System.currentTimeMillis(), freshReturn);
        int stage = AssistantPresence.stage(this);
        if (partial == null && !history && AssistantCue.reply(stage).equals(reply)) {
            pose = CharacterMood.greetingPose(stage);
        } else if (partial == null && !history && AssistantCue.EVENING_REPLY.equals(reply)) {
            pose = CharacterMood.POSE_SLEEPY;
        }
        character.setPose(pose);
        character.setAway(displayedMode.isAway());
        character.setGlitchesEnabled(glitches);
        character.setMoving(moving);
        if (resumed) SystemGlitchService.sync(this);
        boolean useLocalGlitch = !SystemGlitchService.isActiveSystemWide(this) || !ChoiceProfile.glitchSystemWide(this);
        if (glitchOverlay != null) glitchOverlay.setActive(useLocalGlitch && moving && glitches && !displayedMode.isAway());
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (!noteVisible && !session.hasPrivateOutput()) {
            state.putString("reply", session.isActive() ? (partial != null ? partial : "Думаю…") : reply);
        }
        state.putBoolean("history", history);
        state.putInt("pending_cat", pendingConfigCategory);
        state.putString("draft", input.getText().toString());
    }

    private boolean presentingAside;
    private String resumeLine(String line) {
        if (!presentingAside && AssistantCue.EVENING_REPLY.equals(line)) return "Я здесь.";
        // Keep the transcript intact, but do not replay an old first meeting as a new greeting.
        if (AssistantCue.FIRST_REPLY.equals(line) && AssistantPresence.personal(this)) return "Я здесь.";
        return line;
    }

    @Override protected void onStart() {
        super.onStart();
        quietPrefs.registerOnSharedPreferenceChangeListener(changed);
        session.attach(this);
        if (session.isActive()) {
            partial = session.currentPartial() != null ? session.currentPartial() : "Думаю…";
        } else {
            partial = null;
            List<ConversationStore.Message> msgs = memory.read();
            if (!msgs.isEmpty() && !msgs.get(msgs.size() - 1).owner) {
                reply = resumeLine(msgs.get(msgs.size() - 1).text);
            }
        }
        updateSpeech();
        syncKeepScreenOn();
    }

    @Override protected void onStop() {
        presentingAside = false;
        if (noteVisible) {
            noteVisible = pendingNote = false;
            sourceNote = null;
            reply = "Слушаю.";
            if (session.hasPrivateOutput() && session.isActive()) session.cancelSilent();
            partial = null;
            updateSpeech();
        }
        discardScreen();
        session.detach(this);
        quietPrefs.unregisterOnSharedPreferenceChangeListener(changed);
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        SystemAlarms.migrateLegacy(this);
        resumed = true;
        getSystemService(PowerManager.class).addThermalStatusListener(thermal);
        IntentFilter power = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        power.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(powerChanged, power, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(powerChanged, power);
        AssistantPresence.observe(this);
        boolean batterySpoke = deliverBatteryCue();
        refresh();
        if (CareReceiver.personalAsidesAllowed(this)) {
            if (!asideOffered) drafts = new AssistantCue.DraftRestarts();
            if (mayShowAside && !batterySpoke && !history && !session.isActive()
                    && pendingScreen == null && pendingConfigCategory < 0 && input.length() == 0) {
                showAside(CareReceiver.personalAside(this));
            }
        }
        mayShowAside = false;
        syncKeepScreenOn();
    }

    @Override protected void onPause() {
        resumed = false;
        clearAside();
        drafts = null;
        getSystemService(PowerManager.class).removeThermalStatusListener(thermal);
        unregisterReceiver(powerChanged);
        character.setMoving(false);
        if (glitchOverlay != null) glitchOverlay.setActive(false);
        if (isFinishing()) lastClose = SystemClock.elapsedRealtime();
        super.onPause();
    }

    private TextView label(String value, int size, int color) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        return v;
    }

    private Button glassButton(String value, Runnable action) {
        Button b = new Button(this);
        b.setText(value);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setTextSize(13);
        b.setTextColor(0xffbbf2cf);
        b.setBackground(glassSurface(0x88141c26, 20));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private Drawable glassSurface(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        shape.setStroke(dp(1), 0x42cbc3f3);
        return new RippleDrawable(ColorStateList.valueOf(0x33bbf2cf), shape, null);
    }

    private Drawable solidPill(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return new RippleDrawable(ColorStateList.valueOf(0x33090d12), shape, null);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
