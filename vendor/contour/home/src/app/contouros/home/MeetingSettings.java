package app.contouros.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** One explicitly authorised route per Android user. Never include these prefs in profile export. */
final class MeetingSettings {
    private static final String PREFS = "myata_meeting_route_v1";
    private static final String[] MODES = {"mixed", "walking", "transit", "driving"};
    private static final String[] LABELS = {"Общественный транспорт и пешком", "Пешком",
            "Общественный транспорт", "На машине"};

    final String key, origin, destination, place, mode;
    final int ready, reserve, manual;
    final long changed;
    final boolean online;

    private MeetingSettings(String key, String origin, String destination, String place,
            String mode, int ready, int reserve, int manual, long changed, boolean online) {
        this.key = online ? key : "";
        this.origin = online ? origin : "";
        this.destination = online ? destination : "";
        this.place = place;
        this.mode = mode;
        this.ready = ready;
        this.reserve = reserve;
        this.manual = manual;
        this.changed = changed;
        this.online = online;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static boolean validMode(String value) {
        for (String m : MODES) if (m.equals(value)) return true;
        return false;
    }

    private static boolean validPlace(String value) {
        return value.codePointCount(0, value.length()) >= 5 && value.length() <= 180
                && value.equals(value.trim()) && !value.matches("(?s).*\\p{Cntrl}.*")
                && value.matches("(?s).*\\p{L}.*")
                && value.replaceAll("[\\s\\p{Z}]+", " ").trim().length() >= 5;
    }

    private static boolean validKey(String value) {
        return value.matches("[A-Za-z0-9_-]{5,256}");
    }

    static MeetingSettings read(Context c) {
        try {
            SharedPreferences p = prefs(c);
            long changed = p.getLong("changed", 0L);
            if (changed > 0) {
                String place = p.getString("place", "");
                String mode = p.getString("mode", "");
                int ready = p.getInt("ready", -1);
                int reserve = p.getInt("reserve", -1);
                int manual = p.getInt("manual", -1);
                boolean online = p.getBoolean("online", false);
                String key = online ? p.getString("key", "") : "";
                String from = online ? RouteEstimate.point(p.getString("origin", "")) : "";
                String to = online ? RouteEstimate.point(p.getString("destination", "")) : "";
                if (validPlace(place) && validMode(mode) && ready >= 0 && ready <= 480
                        && reserve >= 0 && reserve <= 480
                        && ((manual >= 1 && manual <= 480) || manual == -1)
                        && (!online || (validKey(key) && !from.isEmpty() && !to.isEmpty()))) {
                    return new MeetingSettings(key, from, to, place, mode, ready, reserve, manual,
                            changed, online);
                }
            }
        } catch (RuntimeException invalid) {
            // A partial or malformed route cannot grant permission.
        }
        return new MeetingSettings("", "", "", "", AssistantPresence.personal(c) ? "mixed" : "",
                30, 0, -1, 0L, false);
    }

    static void show(Activity a, Runnable afterSave) {
        if (!a.isFinishing() && !a.isDestroyed()) new Form(a, afterSave).show();
    }

    private static final class Form {
        final Activity a;
        final Runnable afterSave;
        final MeetingSettings saved;
        final LinearLayout body, details;
        final EditText place, ready, reserve, manual, origin, destination, key;
        final RadioGroup modes;
        final CheckBox online;
        final AlertDialog dialog;

        Form(Activity activity, Runnable callback) {
            a = activity;
            afterSave = callback;
            saved = read(a);
            ScrollView scroll = new ScrollView(a);
            scroll.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            scroll.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
            body = column();
            body.setPadding(dp(20), dp(12), dp(20), dp(18));
            body.setBackgroundColor(MintTypography.BG_OLED);
            scroll.addView(body);
            TextView title = label(body, "Успеть на встречу", 23, MintTypography.MINT);
            MintTypography.applyDotHeader(a, title);
            note(body, "Сохрани один маршрут. Мята сможет поставить будильник, только если в уведомлении из разрешённого источника место совпадёт с твоей записью целиком.");
            place = field(body, "Место как в уведомлении", saved.place, "Не меньше 5 знаков", InputType.TYPE_CLASS_TEXT);
            note(body, "Название останется на телефоне. Новый маршрут заменит предыдущий.");
            heading(body, "Как добираешься");
            modes = new RadioGroup(a);
            modes.setOrientation(LinearLayout.VERTICAL);
            body.addView(modes);
            for (int i = 0; i < MODES.length; i++) {
                RadioButton item = new RadioButton(a);
                item.setId(View.generateViewId());
                item.setTag(MODES[i]);
                item.setText(LABELS[i]);
                item.setMinHeight(dp(46));
                item.setTextColor(MintTypography.TEXT_PRIMARY);
                item.setButtonTintList(ColorStateList.valueOf(MintTypography.MINT));
                modes.addView(item);
                if (MODES[i].equals(saved.mode)) modes.check(item.getId());
            }
            ready = minutes("На сборы, мин", saved.ready);
            reserve = minutes("Дополнительный запас, мин", saved.reserve);
            manual = minutes("На дорогу, мин", saved.manual);
            note(body, "Для автоматического подъёма Мяте нужно время в пути. Оставь поле пустым, если пока не знаешь. При включённом Яндексе для подъёма нужен успешный расчёт.");
            online = new CheckBox(a);
            online.setText("Разрешаю расчёт через Яндекс");
            online.setTextColor(MintTypography.MINT);
            online.setButtonTintList(ColorStateList.valueOf(MintTypography.MINT));
            online.setMinHeight(dp(56));
            online.setChecked(saved.online);
            body.addView(online);
            note(body, "Яндекс получит две точки маршрута, способ поездки, время и API-ключ. Возможна плата по тарифу Яндекса. Чтобы удалить точки и ключ, отключи расчёт и сохрани изменения.");
            details = column();
            body.addView(details);
            details.setVisibility(saved.online ? View.VISIBLE : View.GONE);
            online.setOnCheckedChangeListener((v, on) -> details.setVisibility(on ? View.VISIBLE : View.GONE));
            origin = field(details, "Откуда", saved.origin, "Широта, долгота", InputType.TYPE_CLASS_TEXT);
            destination = field(details, "Куда", saved.destination, "Широта, долгота", InputType.TYPE_CLASS_TEXT);
            key = field(details, "API-ключ Яндекс Матрицы", "",
                    saved.key.isEmpty() ? "Введи свой ключ" : "Пусто — оставить прежний ключ",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            if (prefs(a).contains("changed")) {
                Button remove = new Button(a);
                remove.setText("Удалить маршрут, точки и ключ");
                remove.setTextColor(0xffffb4ad);
                remove.setAllCaps(false);
                remove.setBackgroundColor(MintTypography.SURFACE_ELEVATED);
                remove.setOnClickListener(v -> confirmDelete());
                body.addView(remove);
            }
            dialog = new AlertDialog.Builder(a).setView(scroll).setPositiveButton("Сохранить", null)
                    .setNegativeButton("Отмена", null).create();
            secure(dialog);
            dialog.setCanceledOnTouchOutside(false);
            dialog.setOnDismissListener(d -> key.getText().clear());
        }

        void show() {
            dialog.show();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> save());
        }

        private void save() {
            String name = value(place);
            if (!validPlace(name)) { error(place, "Нужно от 5 до 180 знаков и хотя бы одна буква"); return; }
            RadioButton chosen = modes.findViewById(modes.getCheckedRadioButtonId());
            if (chosen == null) {
                modes.requestChildFocus(modes.getChildAt(0), modes.getChildAt(0));
                Toast.makeText(a, "Выбери способ поездки", Toast.LENGTH_SHORT).show();
                return;
            }
            int prep = minutesValue(ready), extra = minutesValue(reserve), trip = minutesValue(manual);
            if (prep < 0) { error(ready, "От 0 до 480 минут"); return; }
            if (extra < 0) { error(reserve, "От 0 до 480 минут"); return; }
            boolean on = online.isChecked();
            if (trip < 1 && !value(manual).isEmpty()) {
                error(manual, "От 1 до 480 минут или оставь пустым");
                return;
            }
            String from = "", to = "", secret = "";
            if (on) {
                from = RouteEstimate.point(value(origin));
                to = RouteEstimate.point(value(destination));
                if (from.isEmpty()) { error(origin, "Проверь широту и долготу"); return; }
                if (to.isEmpty()) { error(destination, "Проверь широту и долготу"); return; }
                secret = value(key);
                if (secret.isEmpty()) secret = saved.key;
                if (!validKey(secret)) { error(key, "Проверь API-ключ Яндекса"); return; }
            }
            SharedPreferences.Editor edit = prefs(a).edit().clear()
                    .putString("place", name).putString("mode", (String) chosen.getTag())
                    .putInt("ready", prep).putInt("reserve", extra).putInt("manual", trip)
                    .putLong("changed", System.currentTimeMillis()).putBoolean("online", on);
            if (on) edit.putString("origin", from).putString("destination", to).putString("key", secret);
            finish(edit);
        }

        private void confirmDelete() {
            AlertDialog question = new AlertDialog.Builder(a).setTitle("Удалить маршрут?")
                    .setMessage("Мята забудет место, время в пути, координаты и API-ключ.")
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Удалить", (d, w) -> finish(prefs(a).edit().clear())).create();
            secure(question);
            question.show();
        }

        private void finish(SharedPreferences.Editor editor) {
            if (!editor.commit()) {
                Toast.makeText(a, "Не удалось записать изменения", Toast.LENGTH_LONG).show();
                return;
            }
            dialog.dismiss();
            if (afterSave != null) afterSave.run();
        }

        private void secure(AlertDialog d) {
            Window w = d.getWindow();
            if (w == null) throw new IllegalStateException("Missing secure dialog window");
            w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        }

        private int dp(int value) {
            return Math.round(value * a.getResources().getDisplayMetrics().density);
        }

        private LinearLayout column() {
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            return col;
        }

        private TextView label(LinearLayout parent, String text, int size, int color) {
            TextView t = new TextView(a);
            t.setText(text);
            t.setTextColor(color);
            t.setTextSize(size);
            t.setPadding(0, dp(10), 0, dp(6));
            parent.addView(t);
            return t;
        }

        private void note(LinearLayout parent, String text) {
            label(parent, text, 14, MintTypography.TEXT_MUTED);
        }

        private TextView heading(LinearLayout parent, String text) {
            return label(parent, text, 16, MintTypography.MINT);
        }

        private EditText minutes(String label, int value) {
            return field(body, label, value < 0 ? "" : Integer.toString(value),
                    value < 0 ? "Если известно, от 1 до 480" : "Минуты", InputType.TYPE_CLASS_NUMBER);
        }

        private EditText field(LinearLayout parent, String text, String initial, String hint, int type) {
            TextView caption = heading(parent, text);
            EditText input = new EditText(a);
            input.setId(View.generateViewId());
            caption.setLabelFor(input.getId());
            input.setSingleLine(true);
            input.setInputType(type == InputType.TYPE_CLASS_NUMBER ? type : type | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                    | EditorInfo.IME_ACTION_DONE);
            input.setSaveEnabled(false);
            input.setTextColor(MintTypography.TEXT_PRIMARY);
            input.setHintTextColor(MintTypography.TEXT_MUTED);
            input.setTextSize(16);
            input.setHint(hint);
            input.setText(initial);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(MintTypography.SURFACE_ELEVATED);
            bg.setCornerRadius(dp(10));
            input.setBackground(bg);
            input.setPadding(dp(13), dp(8), dp(13), dp(8));
            input.setMinHeight(dp(48));
            parent.addView(input);
            return input;
        }

        private static String value(EditText input) { return input.getText().toString().trim(); }

        private static int minutesValue(EditText input) {
            String s = value(input);
            if (!s.matches("[0-9]{1,3}")) return -1;
            int minutes = Integer.parseInt(s);
            return minutes <= 480 ? minutes : -1;
        }

        private static void error(EditText input, String text) {
            input.requestFocus();
            input.setError(text);
        }
    }
}
