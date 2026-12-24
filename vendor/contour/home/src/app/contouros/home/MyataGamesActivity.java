package app.contouros.home;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Random;

/**
 * Interactive "Игры с Мятой" hub: Cipher Crack, Gomoku 9x9, and Truth or Glitch.
 */
public final class MyataGamesActivity extends Activity {
    private static final int TAB_CIPHER = 0;
    private static final int TAB_GOMOKU = 1;
    private static final int TAB_RIDDLE = 2;

    private final Random rng = new Random();
    private int currentTab = TAB_CIPHER;
    private TextView myataSpeech;
    private LinearLayout gameContainer;

    // Cipher state
    private String cipherSecret;
    private final StringBuilder cipherLog = new StringBuilder();
    private int cipherTries;

    // Gomoku state
    private final int[][] board = new int[MyataGamesEngine.BOARD_N][MyataGamesEngine.BOARD_N];
    private boolean gomokuOver;

    // Riddle state
    private int riddleIdx;
    private int riddleScore;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(MintTypography.BG_OLED);
        getWindow().setNavigationBarColor(MintTypography.BG_OLED);
        resetCipher();
        resetGomoku();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(MintTypography.BG_OLED);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            v.setPadding(dp(14) + safe.left, safe.top + dp(8), dp(14) + safe.right, safe.bottom + dp(10));
            return insets;
        });

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = pill("←", MintTypography.SURFACE, MintTypography.TEXT_PRIMARY);
        back.setOnClickListener(v -> finish());
        top.addView(back);

        TextView head = new TextView(this);
        head.setText("ИГРЫ С МЯТОЙ");
        head.setTextSize(15f);
        head.setTextColor(MintTypography.MINT);
        head.setPadding(dp(12), 0, 0, 0);
        MintTypography.applyDotHeader(this, head);
        top.addView(head, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(top);

        // Tab switcher
        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(0, dp(10), 0, dp(8));
        String[] names = {"Шифр", "Гомоку 9×9", "Викторина"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView tb = pill(names[i], MintTypography.SURFACE, MintTypography.TEXT_PRIMARY);
            tb.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) lp.leftMargin = dp(6);
            tb.setOnClickListener(v -> { currentTab = idx; renderGame(); });
            GlitchButtonEffect.attach(tb, false);
            tabs.addView(tb, lp);
        }
        root.addView(tabs);

        // Myata commentary card (Yae Miko + Mizuki voice)
        LinearLayout speechCard = new LinearLayout(this);
        speechCard.setOrientation(LinearLayout.VERTICAL);
        speechCard.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable scBg = new GradientDrawable();
        scBg.setCornerRadius(dp(16));
        scBg.setColor(MintTypography.SURFACE);
        scBg.setStroke(dp(1), MintTypography.BORDER_MINT);
        speechCard.setBackground(scBg);

        TextView who = new TextView(this);
        who.setText("● МЯТА");
        who.setTextSize(11f);
        who.setTextColor(MintTypography.LAVENDER);
        MintTypography.applyDotHeader(this, who);
        speechCard.addView(who);

        myataSpeech = new TextView(this);
        myataSpeech.setTextSize(13.5f);
        myataSpeech.setTextColor(MintTypography.TEXT_PRIMARY);
        myataSpeech.setPadding(0, dp(4), 0, 0);
        MintTypography.applyBody(myataSpeech);
        speechCard.addView(myataSpeech);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = dp(10);
        root.addView(speechCard, clp);

        ScrollView scroll = new ScrollView(this);
        gameContainer = new LinearLayout(this);
        gameContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(gameContainer);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        renderGame();
    }

    private void resetCipher() {
        cipherSecret = MyataGamesEngine.generateSecretCode(rng);
        cipherLog.setLength(0);
        cipherTries = 0;
    }

    private void resetGomoku() {
        for (int r = 0; r < MyataGamesEngine.BOARD_N; r++) {
            for (int c = 0; c < MyataGamesEngine.BOARD_N; c++) board[r][c] = MyataGamesEngine.EMPTY;
        }
        gomokuOver = false;
    }

    private void renderGame() {
        gameContainer.removeAllViews();
        if (currentTab == TAB_CIPHER) renderCipher();
        else if (currentTab == TAB_GOMOKU) renderGomoku();
        else renderRiddle();
    }

    private void renderCipher() {
        if (cipherTries == 0) {
            myataSpeech.setText("Я загадала 4 разные цифры. Посмотрим, за сколько попыток раскроешь мой шифр~ Не спеши, я никуда не ухожу.");
        }
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = new EditText(this);
        input.setHint("4 цифры (напр. 1479)");
        input.setHintTextColor(MintTypography.TEXT_MUTED);
        input.setTextColor(MintTypography.TEXT_PRIMARY);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable ibg = new GradientDrawable();
        ibg.setCornerRadius(dp(14));
        ibg.setColor(MintTypography.SURFACE_ELEVATED);
        input.setBackground(ibg);
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView go = pill("Проверить", 0xff19382C, MintTypography.MINT);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
        glp.leftMargin = dp(8);
        go.setOnClickListener(v -> {
            String g = input.getText().toString().trim();
            MyataGamesEngine.CipherResult res = MyataGamesEngine.evaluateGuess(cipherSecret, g);
            if (g.length() == 4) {
                cipherTries++;
                cipherLog.insert(0, "#" + cipherTries + "  " + g + "  →  точно: " + res.exact + " · сдвиг: " + res.misplaced + "\n");
            }
            myataSpeech.setText(res.reaction);
            if (res.won) resetCipher();
            renderCipher();
        });
        GlitchButtonEffect.attach(go, true);
        row.addView(go, glp);
        gameContainer.addView(row);

        TextView reset = pill("Загадать заново", MintTypography.SURFACE, MintTypography.LAVENDER);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
        rlp.topMargin = dp(8);
        reset.setOnClickListener(v -> { resetCipher(); myataSpeech.setText("Новый шифр готов~ Пробуй!"); renderCipher(); });
        gameContainer.addView(reset, rlp);

        TextView hist = new TextView(this);
        hist.setText(cipherLog.length() == 0 ? "История попыток появится здесь." : cipherLog.toString());
        hist.setTextColor(MintTypography.TEXT_MUTED);
        hist.setTextSize(13f);
        hist.setPadding(dp(6), dp(12), dp(6), dp(8));
        gameContainer.addView(hist);
    }

    private void renderGomoku() {
        if (!gomokuOver && myataSpeech.getText().length() == 0) {
            myataSpeech.setText("Пять точек в ряд на поле 9×9. Ты ходишь мятными ● — покажи, на что способен~");
        }
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(MyataGamesEngine.BOARD_N);
        grid.setRowCount(MyataGamesEngine.BOARD_N);
        int cellPx = dp(34);
        for (int r = 0; r < MyataGamesEngine.BOARD_N; r++) {
            for (int c = 0; c < MyataGamesEngine.BOARD_N; c++) {
                final int fr = r, fc = c;
                TextView cell = new TextView(this);
                cell.setGravity(Gravity.CENTER);
                cell.setTextSize(15f);
                int val = board[r][c];
                cell.setText(val == MyataGamesEngine.PLAYER ? "●" : (val == MyataGamesEngine.MYATA ? "◆" : "·"));
                cell.setTextColor(val == MyataGamesEngine.PLAYER ? MintTypography.MINT
                        : (val == MyataGamesEngine.MYATA ? MintTypography.LAVENDER : 0xff3E4759));
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(6));
                bg.setColor(MintTypography.SURFACE);
                bg.setStroke(1, 0x26A8F0C6);
                cell.setBackground(bg);
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                lp.width = cellPx;
                lp.height = cellPx;
                lp.setMargins(dp(2), dp(2), dp(2), dp(2));
                cell.setOnClickListener(v -> onGomokuTap(fr, fc));
                grid.addView(cell, lp);
            }
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        wrap.addView(grid);
        gameContainer.addView(wrap);

        TextView restart = pill("Новая партия", MintTypography.SURFACE_ELEVATED, MintTypography.MINT);
        restart.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = dp(10);
        restart.setOnClickListener(v -> {
            resetGomoku();
            myataSpeech.setText("Чистая доска~ Начинай первым, а я присмотрюсь к твоей тактике.");
            renderGomoku();
        });
        gameContainer.addView(restart, rlp);
    }

    private void onGomokuTap(int r, int c) {
        if (gomokuOver || board[r][c] != MyataGamesEngine.EMPTY) return;
        board[r][c] = MyataGamesEngine.PLAYER;
        if (MyataGamesEngine.checkGomokuWinner(board) == MyataGamesEngine.PLAYER) {
            gomokuOver = true;
            myataSpeech.setText("Пять в ряд! Хи-хи, ты меня поймал~ Заслуженная победа, молодец.");
            renderGomoku();
            return;
        }
        if (MyataGamesEngine.isBoardFull(board)) {
            gomokuOver = true;
            myataSpeech.setText("Ничья~ Мы с тобой думаем на одной волне.");
            renderGomoku();
            return;
        }
        int ai = MyataGamesEngine.chooseMyataMove(board);
        if (ai >= 0) {
            board[ai / MyataGamesEngine.BOARD_N][ai % MyataGamesEngine.BOARD_N] = MyataGamesEngine.MYATA;
        }
        if (MyataGamesEngine.checkGomokuWinner(board) == MyataGamesEngine.MYATA) {
            gomokuOver = true;
            myataSpeech.setText("Шах и мат, дорогой~ Ну не хмурься, сыграем ещё разок — в следующий раз я поддамся чуть меньше.");
        } else {
            myataSpeech.setText("Любопытный ход~ Я ответила. Твоя очередь!");
        }
        renderGomoku();
    }

    private void renderRiddle() {
        final MyataGamesEngine.Riddle rd = MyataGamesEngine.RIDDLES[riddleIdx % MyataGamesEngine.RIDDLES.length];
        myataSpeech.setText("Счёт: " + riddleScore + " · " + rd.prompt);
        for (int i = 0; i < rd.options.length; i++) {
            final int optIdx = i;
            TextView btn = pill(rd.options[i], MintTypography.SURFACE_ELEVATED, MintTypography.TEXT_PRIMARY);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(8);
            btn.setOnClickListener(v -> {
                if (optIdx == rd.answerIdx) {
                    riddleScore++;
                    myataSpeech.setText(rd.winReply);
                } else {
                    myataSpeech.setText(rd.loseReply);
                }
                riddleIdx = (riddleIdx + 1) % MyataGamesEngine.RIDDLES.length;
                btn.postDelayed(this::renderRiddle, 1400L);
            });
            GlitchButtonEffect.attach(btn, false);
            gameContainer.addView(btn, lp);
        }
    }

    private TextView pill(String text, int fill, int fg) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setTextColor(fg);
        tv.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(fill);
        g.setStroke(dp(1), MintTypography.BORDER_SUBTLE);
        tv.setBackground(g);
        return tv;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
