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
import android.os.RemoteException;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A reply owns its binding. Delayed callbacks from cancelled replies cannot reach the card. */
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
        try {
            request.bound = context.bindIsolatedService(new Intent(context, DialogService.class),
                    Context.BIND_AUTO_CREATE, "reply_" + UUID.randomUUID().toString().replace("-", ""),
                    context.getMainExecutor(), request);
            if (request.bound) main.postDelayed(request.timeout, 240000);
            else request.finish(FAILED, false);
        } catch (RuntimeException failure) { request.finish(FAILED, false); }
    }

    void cancel() {
        Request request = current;
        if (request == null) return;
        current = null;
        main.removeCallbacks(request.timeout);
        if (request.bound) context.unbindService(request);
    }

    private final class Request implements ServiceConnection {
        final File model;
        final byte[] prompt;
        final Runnable timeout = () -> finish("Ответ занял слишком много времени. Попробуй задать вопрос короче.", false);
        boolean bound, succeeded;
        String fullText;
        final Messenger result = new Messenger(new Handler(Looper.getMainLooper(), message -> {
            if (message.what != DialogService.DONE || current != this) return true;
            if (message.arg1 == DialogService.OK) {
                succeeded = true;
                finishIfReady();
            } else {
                finish(message.arg1 == DialogService.INPUT_TOO_LONG
                        ? "Вопрос слишком длинный для локальной модели. Напиши его короче." : FAILED, false);
            }
            return true;
        }));
        Request(File model, String prompt) {
            this.model = model;
            this.prompt = prompt.getBytes(StandardCharsets.UTF_8);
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
                new Thread(() -> read(pipe[0]), "glitchos-dialog-reader").start();
            } catch (IOException | RemoteException | RuntimeException e) { finish(FAILED, false); }
        }

        private void read(ParcelFileDescriptor pipe) {
            try (InputStreamReader stream = new InputStreamReader(
                    new ParcelFileDescriptor.AutoCloseInputStream(pipe), StandardCharsets.UTF_8)) {
                char[] buffer = new char[256];
                StringBuilder answer = new StringBuilder();
                long last = 0;
                int count;
                while ((count = stream.read(buffer)) != -1) {
                    answer.append(buffer, 0, count);
                    if (answer.length() > 8192) throw new IOException("response_too_long");
                    long now = SystemClock.elapsedRealtime();
                    if (now - last >= 100) {
                        String text = answer.toString();
                        main.post(() -> { if (current == this) listener.progress(text); });
                        last = now;
                    }
                }
                String text = answer.toString().trim();
                main.post(() -> { fullText = text; finishIfReady(); });
            } catch (IOException e) {
                main.post(() -> finish(FAILED, false));
            }
        }

        // EOF can arrive before the Binder completion message or after it.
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
