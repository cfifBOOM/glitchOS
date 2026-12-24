package app.contouros.home;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.graphics.Insets;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Built-in MintGlitchØS Terminal Console (opened directly by Myata on "открой консоль" instead of Termux).
 */
public final class ConsoleActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView outputView;
    private ScrollView scrollView;
    private EditText cmdInput;
    private TextView stopBtn;
    private TextView suToggle;
    private boolean useRoot;
    private File cwd = new File("/sdcard");
    private volatile Process activeProc;
    private final StringBuilder logBuf = new StringBuilder();

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(MintTypography.BG_OLED);
        getWindow().setNavigationBarColor(MintTypography.BG_OLED);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(MintTypography.BG_OLED);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            v.setPadding(dp(12) + safe.left, safe.top + dp(8), dp(12) + safe.right, safe.bottom + dp(8));
            return insets;
        });

        // Header bar
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = pill("←", MintTypography.SURFACE, MintTypography.TEXT_PRIMARY);
        back.setOnClickListener(v -> finish());
        top.addView(back);

        TextView title = new TextView(this);
        title.setText("MINTGLITCHØS // КОНСОЛЬ");
        title.setTextSize(13f);
        title.setTextColor(MintTypography.MINT);
        title.setPadding(dp(10), 0, dp(8), 0);
        MintTypography.applyDotHeader(this, title);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        suToggle = pill("sh", MintTypography.SURFACE, MintTypography.LAVENDER);
        suToggle.setOnClickListener(v -> {
            useRoot = !useRoot;
            suToggle.setText(useRoot ? "su #" : "sh");
            suToggle.setTextColor(useRoot ? MintTypography.MINT : MintTypography.LAVENDER);
            appendLine(useRoot ? "[режим root: su активирован]" : "[обычный режим: /system/bin/sh]");
        });
        top.addView(suToggle);

        TextView copyBtn = pill("Копир.", MintTypography.SURFACE, MintTypography.TEXT_MUTED);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = dp(6);
        copyBtn.setOnClickListener(v -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("console", logBuf.toString()));
            Toast.makeText(this, "Вывод скопирован", Toast.LENGTH_SHORT).show();
        });
        top.addView(copyBtn, clp);
        root.addView(top);

        // Quick command chips
        HorizontalScrollView chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setPadding(0, dp(8), 0, dp(6));
        String[] quick = {"uname -a", "getprop ro.glitchos.home.version", "df -h /data", "ip -br a", "ls -la", "clear"};
        for (final String q : quick) {
            TextView ch = pill(q, MintTypography.SURFACE_ELEVATED, MintTypography.TEXT_PRIMARY);
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-2, -2);
            qlp.rightMargin = dp(6);
            ch.setOnClickListener(v -> runCommand(q));
            chipsRow.addView(ch, qlp);
        }
        chipsScroll.addView(chipsRow);
        root.addView(chipsScroll);

        // Terminal output scroll
        scrollView = new ScrollView(this);
        GradientDrawable termBg = new GradientDrawable();
        termBg.setCornerRadius(dp(16));
        termBg.setColor(0xff06080C);
        termBg.setStroke(dp(1), MintTypography.BORDER_SUBTLE);
        scrollView.setBackground(termBg);

        outputView = new TextView(this);
        outputView.setTypeface(Typeface.MONOSPACE);
        outputView.setTextSize(12.5f);
        outputView.setTextColor(0xffD8F8E5);
        outputView.setTextIsSelectable(true);
        outputView.setPadding(dp(12), dp(12), dp(12), dp(12));
        scrollView.addView(outputView);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 0, 1f);
        slp.bottomMargin = dp(8);
        root.addView(scrollView, slp);

        // Stop active process bar
        stopBtn = pill("■ Остановить процесс", 0xff361820, 0xffFF9AA2);
        stopBtn.setGravity(Gravity.CENTER);
        stopBtn.setVisibility(View.GONE);
        stopBtn.setOnClickListener(v -> stopProcess());
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-1, -2);
        stlp.bottomMargin = dp(6);
        root.addView(stopBtn, stlp);

        // Command input bar
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setCornerRadius(dp(20));
        barBg.setColor(MintTypography.SURFACE);
        barBg.setStroke(dp(1), MintTypography.BORDER_MINT);
        bar.setBackground(barBg);
        bar.setPadding(dp(12), dp(4), dp(6), dp(4));

        TextView prompt = new TextView(this);
        prompt.setText("$ ");
        prompt.setTypeface(Typeface.MONOSPACE);
        prompt.setTextColor(MintTypography.MINT);
        bar.addView(prompt);

        cmdInput = new EditText(this);
        cmdInput.setHint("Введи команду…");
        cmdInput.setHintTextColor(MintTypography.TEXT_MUTED);
        cmdInput.setTextColor(MintTypography.TEXT_PRIMARY);
        cmdInput.setTypeface(Typeface.MONOSPACE);
        cmdInput.setTextSize(13.5f);
        cmdInput.setBackground(null);
        cmdInput.setSingleLine(true);
        cmdInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        cmdInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                submitInput();
                return true;
            }
            return false;
        });
        bar.addView(cmdInput, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView runBtn = pill("▶", 0xff19382C, MintTypography.MINT);
        runBtn.setOnClickListener(v -> submitInput());
        GlitchButtonEffect.attach(runBtn, true);
        bar.addView(runBtn);
        root.addView(bar);

        setContentView(root);
        appendLine("MintGlitchØS 2.0.0 · Встроенная консоль (вместо Termux)");
        appendLine("Текущая папка: " + cwd.getAbsolutePath());

        String initialCmd = getIntent() != null ? getIntent().getStringExtra("cmd") : null;
        if (initialCmd != null && !initialCmd.trim().isEmpty()) {
            runCommand(initialCmd.trim());
        }
    }

    @Override protected void onDestroy() {
        stopProcess();
        super.onDestroy();
    }

    private void submitInput() {
        String cmd = cmdInput.getText().toString().trim();
        if (cmd.isEmpty()) return;
        cmdInput.setText("");
        runCommand(cmd);
    }

    private void stopProcess() {
        Process p = activeProc;
        activeProc = null;
        if (p != null) {
            try { p.destroyForcibly(); } catch (RuntimeException ignored) { }
            appendLine("[процесс остановлен]");
        }
        main.post(() -> stopBtn.setVisibility(View.GONE));
    }

    private void runCommand(final String cmd) {
        if ("clear".equals(cmd)) {
            logBuf.setLength(0);
            outputView.setText("");
            return;
        }
        if (cmd.startsWith("cd ")) {
            String target = cmd.substring(3).trim();
            File next = target.startsWith("/") ? new File(target) : new File(cwd, target);
            if (next.isDirectory()) {
                cwd = next;
                appendLine("$ " + cmd + "\n" + cwd.getAbsolutePath());
            } else {
                appendLine("$ " + cmd + "\ncd: нет такой папки: " + target);
            }
            return;
        }
        appendLine((useRoot ? "# " : "$ ") + cmd);
        stopProcess();
        stopBtn.setVisibility(View.VISIBLE);
        final boolean asRoot = useRoot;
        final File workDir = cwd;
        new Thread(() -> {
            try {
                String[] argv = asRoot
                        ? new String[] {"/system/bin/su", "-c", cmd}
                        : new String[] {"/system/bin/sh", "-c", cmd};
                ProcessBuilder pb = new ProcessBuilder(argv);
                if (workDir.isDirectory()) pb.directory(workDir);
                pb.redirectErrorStream(true);
                Process proc = pb.start();
                activeProc = proc;
                try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        appendLine(line);
                    }
                }
                int rc = proc.waitFor();
                if (rc != 0) appendLine("[код выхода: " + rc + "]");
            } catch (Throwable e) {
                appendLine("Ошибка: " + e.getMessage());
            } finally {
                activeProc = null;
                main.post(() -> stopBtn.setVisibility(View.GONE));
            }
        }, "mintglitch-console").start();
    }

    private void appendLine(final String line) {
        main.post(() -> {
            if (logBuf.length() > 16000) logBuf.delete(0, 4000);
            if (logBuf.length() > 0) logBuf.append('\n');
            logBuf.append(line);
            outputView.setText(logBuf.toString());
            scrollView.post(() -> scrollView.fullScroll(View.FOCUS_DOWN));
        });
    }

    private TextView pill(String text, int fill, int fg) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12.5f);
        tv.setTextColor(fg);
        tv.setPadding(dp(11), dp(7), dp(11), dp(7));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(fill);
        g.setStroke(dp(1), MintTypography.BORDER_SUBTLE);
        tv.setBackground(g);
        return tv;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
