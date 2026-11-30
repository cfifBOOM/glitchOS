package app.contouros.home;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

public final class AssistantActivity extends Activity {
    static final String SHOW_WELCOME = "show_welcome";
    static final String WELCOME_DONE = "welcome_done";
    private static long lastClose = -1;
    private SharedPreferences quietPrefs;
    private ConversationStore memory;
    private BrainRouter dialog;
    private String partial;
    private static final int PICK_MODEL = 23;
    private final PowerManager.OnThermalStatusChangedListener thermal = ignored -> checkPower();
    private PresenceView character;
    private GlitchOverlayView glitchOverlay;
    private TextView speech;
    private TextView question;
    private LinearLayout choices;
    private Button yes, no, callBack;
    private PresenceMode displayedMode;
    private EditText input;
    private ScrollView conversation;
    private boolean history, resumed, typing;
    private String reply;
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (p,key) -> refresh();
    private final BroadcastReceiver powerChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (resumed) { AssistantPresence.observe(AssistantActivity.this); checkPower(); deliverBatteryCue(); refresh(); }
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setDecorFitsSystemWindows(false);
        quietPrefs = getSharedPreferences(QuietTile.PREFERENCES, MODE_PRIVATE);
        memory = new ConversationStore(this);
        dialog = new BrainRouter(this, new BrainRouter.Listener() {
            @Override public void onProgress(String text) {
                partial = text;
                if (!history) speech.setText(text);
            }
            @Override public void onComplete(String text, boolean generated) {
                partial = null;
                reply = memory.completeModelReply(text, generated) ? text : "Разговор продолжился в другой карточке.";
                updateSpeech();
                refresh();
            }
        });
        List<ConversationStore.Message> messages = memory.read();
        if (state != null) { reply = state.getString("reply", "Я здесь."); history = state.getBoolean("history"); }
        else if (messages.isEmpty()) {
            reply = "О. Ты уже здесь? Привет.\nЯ пока осваиваюсь. Давай начнём с чего-нибудь простого.";
            memory.addReply(reply, false);
        } else if (AssistantPresence.read(this) == PresenceMode.HERE
                && lastClose >= 0 && SystemClock.elapsedRealtime()-lastClose < 6000) {
            reply = "Уже вернулся? Я ещё здесь."; memory.addReply(reply, false);
        } else {
            AssistantPresence.observe(this);
            String careHint = CareReceiver.consumeDialogHint(this);
            String batteryCue = careHint == null ? AssistantPresence.consumePendingBatterySpeech(this) : null;
            String missedGreeting = (careHint == null && batteryCue == null) ? AssistantPresence.consumeMissedGreeting(this) : null;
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
                memory.addReply(reply, false);
            } else {
                ConversationStore.Message last = messages.get(messages.size()-1);
                reply = last.owner ? "Ответ прерван. Можешь повторить вопрос." : last.text;
            }
        }
        render();
        if (state != null) input.setText(state.getString("draft", ""));
    }
    private void render() {
        LinearLayout page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xff090d12);
        page.setOnApplyWindowInsetsListener((v,insets) -> {
            Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            Insets keyboard=insets.getInsets(WindowInsets.Type.ime());
            v.setPadding(dp(16)+safe.left,safe.top,dp(16)+safe.right,Math.max(safe.bottom,keyboard.bottom));
            typing=insets.isVisible(WindowInsets.Type.ime());
            if(character!=null && conversation!=null){
                character.setFullPortrait(!typing);
                character.setCompact(typing);
                character.setLayoutParams(typing ? new LinearLayout.LayoutParams(-1,dp(112)) : new LinearLayout.LayoutParams(-1,0,1));
                sizeConversation();
            }
            return insets;
        });
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); top.setPadding(0, dp(6), 0, dp(8));
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(44), dp(40)); backLp.setMarginEnd(dp(10));
        top.addView(button("‹",this::finish), backLp);
        TextView name=label("glitchOS",16,0xffbbf2cf); name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        top.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams histLp = new LinearLayout.LayoutParams(-2, dp(38)); histLp.setMarginEnd(dp(8));
        top.addView(button("История",() -> { history=!history; updateSpeech(); }), histLp);
        top.addView(button("Стоп",() -> { cancelDialog(); respond(LocalAssistant.stop(this)); }),new LinearLayout.LayoutParams(-2,dp(38)));
        page.addView(top);
        character=new PresenceView(this); character.setFullPortrait(true);
        character.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        character.setContentDescription("Помощница. Настройки модели диалога");
        character.setFocusable(true);
        character.setOnClickListener(v -> configureModel());
        page.addView(character,new LinearLayout.LayoutParams(-1,0,1));
        conversation=new ScrollView(this); conversation.setFillViewport(false);
        conversation.setBackground(surface(0xff131a23, 18)); conversation.setClipToOutline(true);
        speech=label("",18,0xffeff4f8); speech.setPadding(dp(14),dp(12),dp(14),dp(12));
        LinearLayout dialogue = new LinearLayout(this);
        dialogue.setOrientation(LinearLayout.VERTICAL);
        dialogue.addView(speech);
        question = label("", 16, 0xffefeafa);
        question.setPadding(dp(8), 0, dp(8), dp(6));
        dialogue.addView(question);
        choices = new LinearLayout(this);
        yes = button("", () -> answerChoice(true));
        no = button("", () -> answerChoice(false));
        callBack = button("Позвать обратно", () -> sendText("Вернись"));
        choices.addView(yes, new LinearLayout.LayoutParams(0, -2, 1));
        choices.addView(no, new LinearLayout.LayoutParams(0, -2, 1));
        choices.addView(callBack, new LinearLayout.LayoutParams(-2, -2));
        dialogue.addView(choices);
        conversation.addView(dialogue,new ScrollView.LayoutParams(-1,-2));
        page.addView(conversation,new LinearLayout.LayoutParams(-1,dp(124)));
        LinearLayout composer=new LinearLayout(this); composer.setGravity(Gravity.CENTER_VERTICAL); composer.setPadding(0, dp(10), 0, dp(8));
        input=new EditText(this); input.setSingleLine(true); input.setHint("Написать…"); input.setTextSize(16);
        input.setTextColor(0xffeff4f8); input.setHintTextColor(0xff8e9cab); input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setBackground(surface(0xff161d26, 22)); input.setPadding(dp(16),0,dp(14),0);
        input.setOnEditorActionListener((v,action,event) -> { if(action==EditorInfo.IME_ACTION_SEND){send();return true;} return false; });
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0, dp(50), 1); inputLp.setMarginEnd(dp(8));
        composer.addView(input, inputLp);
        Button send=button("↑",this::send); send.setContentDescription("Отправить сообщение");
        send.setTextColor(0xff090d12); send.setTextSize(18); send.setBackground(surface(0xffbbf2cf, 22));
        composer.addView(send,new LinearLayout.LayoutParams(dp(50),dp(50))); page.addView(composer);
        android.widget.FrameLayout host = new android.widget.FrameLayout(this);
        host.addView(page, new android.widget.FrameLayout.LayoutParams(-1, -1));
        glitchOverlay = new GlitchOverlayView(this);
        host.addView(glitchOverlay, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(host); page.requestApplyInsets(); updateSpeech(); refresh();
    }
    private void send() {
        String text=input.getText().toString().trim(); if(text.isEmpty())return;
        input.setText(""); sendText(text);
    }
    private void sendText(String text) {
        cancelDialog();
        AssistantPresence.recordInteraction(this);
        List<ConversationStore.Message> prior = memory.read();
        OfflineCommand request = OfflineCommand.parse(text);
        memory.addUser(text, request.kind == OfflineCommand.Kind.NEW_DIALOG);
        String quick = request.kind == OfflineCommand.Kind.UNKNOWN ? BrainRouter.tryQuickAction(this, text) : null;
        if (quick != null) { respond(quick); return; }
        String command = LocalAssistant.reply(this, text, request);
        if (command != null) { respond(command); return; }
        partial = "Думаю…";
        history = false;
        updateSpeech();
        dialog.ask(prior, text);
    }
    private void cancelDialog() {
        if (!dialog.active()) return;
        dialog.cancel();
        partial = null;
        reply = "Ответ прерван. Можешь повторить вопрос.";
        updateSpeech();
    }
    private void checkPower() {
        if (!dialog.active()) return;
        String restriction = DialogModel.powerRestriction(this);
        if (restriction != null) { cancelDialog(); respond(restriction); }
    }

    private void configureModel() {
        boolean installed = DialogModel.installed(this);
        String description = DialogModel.importing() ? "Проверяю и копирую модель."
                : installed ? "Qwen3.5 4B готова к разговору без интернета."
                : "Выбери на телефоне " + DialogModel.NAME + ". Помощница проверит файл и сохранит копию (3,03 ГБ).";
        AlertDialog.Builder box = new AlertDialog.Builder(this).setTitle("Модель диалога").setMessage(description)
                .setNegativeButton("Закрыть", null);
        if (!DialogModel.importing() && !installed) box.setPositiveButton("Выбрать файл", (d, w) -> {
            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY, true);
            try { startActivityForResult(picker, PICK_MODEL); }
            catch (android.content.ActivityNotFoundException e) { showModelMessage("На телефоне не найден системный выбор файлов."); }
        });
        if (installed) box.setNeutralButton("Удалить копию", (d, w) -> {
            cancelDialog();
            showModelMessage(DialogModel.file(this).delete() ? "Копия модели удалена." : "Не удалось удалить копию.");
        });
        box.show();
    }
    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != PICK_MODEL || result != RESULT_OK || data == null || data.getData() == null) return;
        android.widget.Toast.makeText(this, "Проверяю файл модели…", android.widget.Toast.LENGTH_SHORT).show();
        DialogModel.importFile(this, data.getData(), this::showModelMessage);
    }
    private void showModelMessage(String message) {
        if (!isFinishing() && !isDestroyed()) android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
    }
    private void answerChoice(boolean confirmed) {
        if (displayedMode != AssistantPresence.read(this)) { refresh(); return; }
        sendText(confirmed ? "Да" : "Нет");
    }
    private void deliverBatteryCue() {
        if (dialog.active()) return;
        String cue = AssistantPresence.consumePendingBatterySpeech(this);
        if (cue != null) respond(cue);
    }
    private void respond(String text) { reply=text; memory.addReply(text, false); history=false; updateSpeech(); refresh(); }
    private void updateSpeech() {
        if(history) {
            StringBuilder b=new StringBuilder();
            for(ConversationStore.Message m:memory.read())b.append(m.owner?"Ты: ":"Она: ").append(m.text).append("\n\n");
            speech.setTextSize(15); speech.setText(b.toString());
            conversation.post(() -> conversation.fullScroll(ScrollView.FOCUS_DOWN));
        } else { speech.setTextSize(20); speech.setText(partial == null ? reply : partial); conversation.scrollTo(0,0); }
        updateChoices();
    }
    private void updateChoices() {
        displayedMode = AssistantPresence.read(this);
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
        sizeConversation();
    }
    private void sizeConversation() {
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) conversation.getLayoutParams();
        if (params == null) return;
        int height = typing ? 0 : dp(choices.getVisibility() == View.VISIBLE ? 184 : 124);
        float weight = typing ? 1 : 0;
        if (params.height != height || params.weight != weight) {
            params.height = height;
            params.weight = weight;
            conversation.setLayoutParams(params);
        }
    }
    private void refresh() {
        if(character==null)return;
        PowerManager power=getSystemService(PowerManager.class);
        updateChoices();
        boolean glitches = AssistantPresence.glitchesEnabled(this);
        boolean moving = resumed && ValueAnimator.areAnimatorsEnabled() && (power==null||!power.isPowerSaveMode())
                && !quietPrefs.getBoolean(QuietTile.QUIET,false);
        Intent batt = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int battPct = AssistantPresence.percent(batt);
        boolean isCharging = AssistantPresence.plugged(batt);
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        boolean freshReturn = lastClose >= 0 && (SystemClock.elapsedRealtime() - lastClose) < 15000L;
        character.setPose(CharacterMood.chooseFullPose(hour, battPct, isCharging, System.currentTimeMillis(), freshReturn));
        character.setAway(displayedMode.isAway());
        character.setGlitchesEnabled(glitches);
        character.setMoving(moving);
        if (resumed) SystemGlitchService.sync(this);
        boolean useLocalGlitch = !SystemGlitchService.isActiveSystemWide(this);
        if (glitchOverlay != null) glitchOverlay.setActive(useLocalGlitch && moving && glitches && !displayedMode.isAway());
    }
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putString("reply",dialog.active() ? "Ответ прерван. Можешь повторить вопрос." : reply);state.putBoolean("history",history);state.putString("draft",input.getText().toString());}
    @Override protected void onStart(){super.onStart();quietPrefs.registerOnSharedPreferenceChangeListener(changed);}
    @Override protected void onStop(){cancelDialog();quietPrefs.unregisterOnSharedPreferenceChangeListener(changed);super.onStop();}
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
        deliverBatteryCue();
        refresh();
    }
    @Override protected void onPause() {
        resumed = false;
        getSystemService(PowerManager.class).removeThermalStatusListener(thermal);
        unregisterReceiver(powerChanged);
        character.setMoving(false);
        if (glitchOverlay != null) glitchOverlay.setActive(false);
        if (isFinishing()) lastClose = SystemClock.elapsedRealtime();
        super.onPause();
    }
    private TextView label(String value,int size,int color){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(color);return v;}
    private Button button(String value,Runnable action){Button b=new Button(this);b.setText(value);b.setAllCaps(false);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(12),0,dp(12),0);b.setTextSize(13);b.setTextColor(0xffbbf2cf);b.setBackground(surface(0xff161d26,18));b.setOnClickListener(v->action.run());return b;}
    private android.graphics.drawable.Drawable surface(int color,int radius){
        android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(radius));
        if (color != 0xffbbf2cf) shape.setStroke(dp(1), 0x33cbc3f3);
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33bbf2cf),shape,null);
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
