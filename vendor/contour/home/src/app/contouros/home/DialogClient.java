package app.contouros.home;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.RemoteException;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A reply owns its isolated service binding and wake lock until completion or explicit cancel; emits whole paragraphs. */
final class DialogClient {
    interface Listener {
        void progress(String text);
        void complete(String text, boolean generated);
    }

    private static final String FAILED = "Не получилось закончить ответ. Можешь попробовать ещё раз.";
    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Request current;

    DialogClient(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    boolean active() { return current != null; }

    void start(File model, String prompt) {
        cancel();
        Request request = new Request(model, prompt);
        current = request;
        request.acquireWakeLock();
        try {
            request.bound = context.bindIsolatedService(new Intent(context, DialogService.class),
                    Context.BIND_AUTO_CREATE, "reply_" + UUID.randomUUID().toString().replace("-", ""),
                    context.getMainExecutor(), request);
            if (!request.bound) request.finish(FAILED, false);
        } catch (RuntimeException failure) {
            request.finish(FAILED, false);
        }
    }

    void cancel() {
        Request request = current;
        if (request == null) return;
        current = null;
        request.releaseWakeLock();
        if (request.bound) {
            request.bound = false;
            try { context.unbindService(request); } catch (IllegalArgumentException ignored) { }
        }
    }

    private final class Request implements ServiceConnection {
        final File model;
        final byte[] prompt;
        boolean bound, succeeded;
        String fullText;
        PowerManager.WakeLock wakeLock;

        final Messenger result = new Messenger(new Handler(Looper.getMainLooper(), new Handler.Callback() {
            @Override public boolean handleMessage(Message message) {
                if (message.what != DialogService.DONE || current != Request.this) return true;
                if (message.arg1 == DialogService.OK) {
                    succeeded = true;
                    finishIfReady();
                } else {
                    finish(message.arg1 == DialogService.INPUT_TOO_LONG
                            ? "Вопрос слишком длинный для локальной модели. Напиши его короче." : FAILED, false);
                }
                return true;
            }
        }));

        Request(File model, String prompt) {
            this.model = model;
            this.prompt = prompt.getBytes(StandardCharsets.UTF_8);
        }

        void acquireWakeLock() {
            try {
                PowerManager pm = context.getSystemService(PowerManager.class);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "glitchos:myata_reply");
                    wakeLock.setReferenceCounted(false);
                    wakeLock.acquire();
                }
            } catch (RuntimeException ignored) {
                wakeLock = null;
            }
        }

        void releaseWakeLock() {
            PowerManager.WakeLock wl = wakeLock;
            wakeLock = null;
            if (wl != null) {
                try { if (wl.isHeld()) wl.release(); } catch (RuntimeException ignored) { }
            }
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (current != this) return;
            try (ParcelFileDescriptor input = ParcelFileDescriptor.open(model, ParcelFileDescriptor.MODE_READ_ONLY)) {
                ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
                try (ParcelFileDescriptor writer = pipe[1]) {
                    Bundle body = new Bundle();
                    body.putParcelable("model", input);
                    body.putParcelable("output", writer);
                    body.putByteArray("prompt", prompt);
                    Message message = Message.obtain(null, DialogService.GENERATE);
                    message.setData(body);
                    message.replyTo = result;
                    new Messenger(binder).send(message);
                } catch (RemoteException | IOException | RuntimeException e) {
                    pipe[0].close();
                    throw e;
                }
                new Thread(new Runnable() {
                    @Override public void run() { read(pipe[0]); }
                }, "glitchos-dialog-reader").start();
            } catch (IOException | RemoteException | RuntimeException e) { finish(FAILED, false); }
        }

        private void read(ParcelFileDescriptor pipe) {
            try (InputStreamReader stream = new InputStreamReader(
                    new ParcelFileDescriptor.AutoCloseInputStream(pipe), StandardCharsets.UTF_8)) {
                char[] buffer = new char[256];
                StringBuilder answer = new StringBuilder();
                String publishedParagraph = "";
                int count;
                while ((count = stream.read(buffer)) != -1) {
                    answer.append(buffer, 0, count);
                    if (answer.length() > 32768) throw new IOException("response_too_long");
                    String completed = ReplyParagraphs.completed(answer);
                    if (!completed.isEmpty() && !completed.equals(publishedParagraph)) {
                        publishedParagraph = completed;
                        final String out = completed;
                        main.post(new Runnable() {
                            @Override public void run() { if (current == Request.this) listener.progress(out); }
                        });
                    }
                }
                final String text = answer.toString().trim();
                main.post(new Runnable() {
                    @Override public void run() { fullText = text; finishIfReady(); }
                });
            } catch (IOException e) {
                main.post(new Runnable() {
                    @Override public void run() { finish(FAILED, false); }
                });
            }
        }

        private void finishIfReady() {
            if (succeeded && fullText != null) finish(fullText.isEmpty() ? FAILED : fullText, !fullText.isEmpty());
        }

        void finish(String text, boolean generated) {
            if (current != this) return;
            cancel();
            listener.complete(text, generated);
        }

        @Override public void onServiceDisconnected(ComponentName name) { finish(FAILED, false); }
        @Override public void onBindingDied(ComponentName name) { finish(FAILED, false); }
        @Override public void onNullBinding(ComponentName name) { finish(FAILED, false); }
    }
}
