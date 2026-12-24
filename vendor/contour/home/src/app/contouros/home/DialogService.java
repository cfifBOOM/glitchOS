package app.contouros.home;

import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import java.io.IOException;

/** One isolated Android service instance per reply. Only the supplied descriptors cross the boundary. */
public final class DialogService extends Service {
    static final int GENERATE = 1, DONE = 2;
    static final int OK = 0, MODEL_ERROR = 1, INPUT_TOO_LONG = 2;
    private boolean started;
    private final Messenger requests = new Messenger(new Handler(Looper.getMainLooper(), this::receive));

    private boolean receive(Message message) {
        if (message.what != GENERATE || started) return true;
        started = true;
        ParcelFileDescriptor model = message.getData().getParcelable("model");
        ParcelFileDescriptor output = message.getData().getParcelable("output");
        byte[] prompt = message.getData().getByteArray("prompt");
        Messenger caller = message.replyTo;
        new Thread(() -> {
            int result = MODEL_ERROR;
            try (ParcelFileDescriptor input = model; ParcelFileDescriptor writer = output) {
                if (input != null && writer != null) {
                    System.loadLibrary("glitchos_dialog");
                    result = generate(input.getFd(), prompt, writer.getFd());
                }
            } catch (RuntimeException | IOException | LinkageError failure) { result = MODEL_ERROR; }
            if (caller != null) {
                try { caller.send(Message.obtain(null, DONE, result, 0)); }
                catch (RemoteException ignored) { }
            }
        }, "glitchos-dialog").start();
        return true;
    }

    @Override public IBinder onBind(Intent intent) { return requests.getBinder(); }

    @Override public boolean onUnbind(Intent intent) {
        // Includes cancellation during model loading and prompt evaluation.
        Process.killProcess(Process.myPid());
        return false;
    }

    private static native int generate(int modelFd, byte[] prompt, int outputFd);
}
