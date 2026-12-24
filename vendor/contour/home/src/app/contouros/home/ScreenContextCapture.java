package app.contouros.home;

import android.content.Context;
import android.content.Intent;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.nio.file.Paths;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Requests a text-only UI hierarchy via glitchos_perfd after Control Center collapses,
 * then opens Myata with a one-use text attachment after checking freshness.
 */
final class ScreenContextCapture {
    // Only the opaque, single-use ticket crosses Binder. The system may retain an Intent.
    private static final String TICKET = "mintglitch_screen_ticket";
    private static String pendingTicket;
    private static String pendingSummary;
    private static long expires;

    static String consume(Intent intent) {
        String ticket = intent.getStringExtra(TICKET);
        intent.removeExtra(TICKET);
        if (ticket == null || !ticket.equals(pendingTicket)) return null;
        String text = android.os.SystemClock.elapsedRealtime() < expires ? pendingSummary : null;
        pendingTicket = null;
        pendingSummary = null;
        return text;
    }
    private static final String PERFD_SOCK = "/data/misc/glitchos/perfd.sock";
    private static final java.util.concurrent.atomic.AtomicBoolean busy = new java.util.concurrent.atomic.AtomicBoolean();

    private ScreenContextCapture() { }

    private static boolean allowed(Context c) {
        android.app.KeyguardManager lock = c.getSystemService(android.app.KeyguardManager.class);
        android.os.PowerManager power = c.getSystemService(android.os.PowerManager.class);
        return lock != null && !lock.isDeviceLocked() && power != null && power.isInteractive()
                && ChoiceProfile.isAiEnabled(c) && DialogModel.installed(c);
    }

    private static String freshSummary(Context app) {
        if (!allowed(app)) return "";
        try {
            return ScreenCaptureFiles.capture(Paths.get("/data/misc/glitchos"),
                    ScreenContextCapture::sendPerfdCommand, 4500L);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return "";
        } catch (IOException unavailable) {
            return "";
        }
    }

    static void captureAndOpenMyata(final Context context) {
        final Context app = context.getApplicationContext();
        if (!busy.compareAndSet(false, true)) return;
        Handler main = new Handler(Looper.getMainLooper());
        main.postDelayed(() -> new Thread(() -> {
            String result;
            try { result = freshSummary(app); } catch (RuntimeException e) { result = ""; }
            final String summary = result;
            main.post(() -> {
                busy.set(false);
                if (!allowed(app)) return;
                if (summary.isEmpty()) {
                    android.widget.Toast.makeText(app, "Не удалось прочитать свежий текст экрана.",
                            android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                Intent open = new Intent(app, AssistantActivity.class);
                open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                String ticket = java.util.UUID.randomUUID().toString();
                pendingTicket = ticket;
                pendingSummary = summary;
                expires = android.os.SystemClock.elapsedRealtime() + 15000L;
                open.putExtra(TICKET, ticket);
                main.postDelayed(() -> {
                    if (ticket.equals(pendingTicket)) {
                        pendingTicket = null;
                        pendingSummary = null;
                    }
                }, 15000L);
                try {
                    app.startActivity(open);
                } catch (RuntimeException e) {
                    pendingTicket = null;
                    pendingSummary = null;
                    android.widget.Toast.makeText(app, "Не удалось открыть Мяту.",
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            });
        }, "mintglitch-screencap").start(), 340L);
    }

    static boolean sendPerfdCommand(String cmd) {
        LocalSocket sock = new LocalSocket(LocalSocket.SOCKET_DGRAM);
        try {
            sock.connect(new LocalSocketAddress(PERFD_SOCK, LocalSocketAddress.Namespace.FILESYSTEM));
            OutputStream os = sock.getOutputStream();
            os.write(cmd.getBytes(StandardCharsets.UTF_8));
            os.flush();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            try { sock.close(); } catch (Throwable ignored) { }
        }
    }
}
