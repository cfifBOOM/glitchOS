package app.contouros.home;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import java.io.File;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Smart Offline Voice Phone Finder ("Мята, ты где?" / "OnePlus, ты где?").
 * Zero 24/7 drain: microphone opens ONLY when FinderPolicy allows (after missed call or optional
 * muted-idle window, NEVER when screen on, charging, or covered in pocket).
 */
public final class PhoneFinderService extends Service implements SensorEventListener {
    private static final String PREFS = "voice_phone_finder";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_STANDBY_MUTED = "standby_muted";
    private static final String KEY_CUSTOM_PHRASES = "custom_phrases";

    static final String ACTION_MISSED_CALL = "app.contouros.home.FINDER_MISSED_CALL";
    static final String ACTION_SYNC_STANDBY = "app.contouros.home.FINDER_SYNC_STANDBY";
    static final String ACTION_TEST_BEACON = "app.contouros.home.FINDER_TEST_BEACON";
    static final String ACTION_STOP_BEACON = "app.contouros.home.FINDER_STOP_BEACON";

    private static final String CHANNEL_ID = "glitchos_finder";
    private static final int NOTIF_ID = 4102;
    private static final int SAMPLE_RATE = 16000;
    private static final long BEACON_TIMEOUT_MS = 45000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean beaconActive = new AtomicBoolean(false);

    private SensorManager sensors;
    private Sensor proximitySensor;
    private Sensor accelSensor;
    private volatile boolean proximityNear;
    private volatile boolean stationary = true;
    private volatile long lastMotionMs;
    private volatile long missedCallUntilMs;
    private boolean stateReceiverRegistered;

    private Thread listenThread;
    private Thread beaconThread;
    private int savedAlarmVolume = -1;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            evaluateListening();
        }
    };

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ENABLED, on).apply();
        syncStandby(c);
    }

    static boolean isStandbyMutedEnabled(Context c) {
        return prefs(c).getBoolean(KEY_STANDBY_MUTED, false);
    }

    static void setStandbyMutedEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_STANDBY_MUTED, on).apply();
        syncStandby(c);
    }

    static String customPhrases(Context c) {
        return prefs(c).getString(KEY_CUSTOM_PHRASES, "");
    }

    static void setCustomPhrases(Context c, String phrases) {
        prefs(c).edit().putString(KEY_CUSTOM_PHRASES, phrases == null ? "" : phrases.trim()).apply();
    }

    static void onMissedCall(Context c) {
        if (!isEnabled(c)) return;
        startAction(c, ACTION_MISSED_CALL, true);
    }

    static void syncStandby(Context c) {
        if (!isEnabled(c)) {
            try { c.stopService(new Intent(c, PhoneFinderService.class)); } catch (RuntimeException ignored) { }
            return;
        }
        startAction(c, ACTION_SYNC_STANDBY, true);
    }

    static void triggerTestBeacon(Context c) {
        startAction(c, ACTION_TEST_BEACON, false);
    }

    private static void startAction(Context c, String action, boolean asForeground) {
        Intent i = new Intent(c, PhoneFinderService.class).setAction(action);
        try {
            if (asForeground && Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (RuntimeException ignored) { }
    }

    @Override public void onCreate() {
        super.onCreate();
        sensors = getSystemService(SensorManager.class);
        if (sensors != null) {
            proximitySensor = sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY);
            accelSensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (proximitySensor != null) sensors.registerListener(this, proximitySensor, SensorManager.SENSOR_DELAY_NORMAL);
            if (accelSensor != null) sensors.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_NORMAL);
        }
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        f.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(stateReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(stateReceiver, f);
        stateReceiverRegistered = true;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_SYNC_STANDBY : intent.getAction();
        if (ACTION_STOP_BEACON.equals(action)) {
            stopBeacon();
            if (!isEnabled(this)) {
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        if (ACTION_TEST_BEACON.equals(action)) {
            startBeacon("Тестовый сигнал");
            return START_NOT_STICKY;
        }
        if (!isEnabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_MISSED_CALL.equals(action)) {
            missedCallUntilMs = System.currentTimeMillis() + FinderPolicy.MISSED_CALL_WINDOW_MS;
        }
        enterForegroundSafe();
        evaluateListening();
        return START_STICKY;
    }

    private void enterForegroundSafe() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Поиск телефона голосом", NotificationManager.IMPORTANCE_MIN);
            nm.createNotificationChannel(ch);
        }
        PendingIntent stopPi = PendingIntent.getService(this, 41,
                new Intent(this, PhoneFinderService.class).setAction(ACTION_STOP_BEACON),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_contour)
                .setContentTitle("Мята · Поиск телефона")
                .setContentText("Офлайн-отклик «Мята, ты где?» / «OnePlus, ты где?»")
                .setOngoing(true)
                .setContentIntent(stopPi)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 30 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (RuntimeException e) {
            try { startForeground(NOTIF_ID, n); } catch (RuntimeException ignored) { }
        }
    }

    private boolean isScreenOn() {
        PowerManager pm = getSystemService(PowerManager.class);
        return pm != null && pm.isInteractive();
    }

    private boolean isCharging() {
        Intent batt = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return batt != null && batt.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    private boolean isMutedOrDnd() {
        AudioManager am = getSystemService(AudioManager.class);
        boolean silent = am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL;
        NotificationManager nm = getSystemService(NotificationManager.class);
        boolean dnd = nm != null && nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL;
        return silent || dnd;
    }

    private boolean canListenNow() {
        long now = System.currentTimeMillis();
        boolean missedActive = now < missedCallUntilMs;
        boolean still = stationary || (now - lastMotionMs) > 60000L;
        return FinderPolicy.shouldListen(isEnabled(this), isMutedOrDnd(), isScreenOn(),
                isCharging(), proximityNear, still, missedActive, isStandbyMutedEnabled(this));
    }

    private synchronized void evaluateListening() {
        if (beaconActive.get()) return;
        boolean want = canListenNow()
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (want && !running.get()) {
            running.set(true);
            listenThread = new Thread(new Runnable() {
                @Override public void run() { runListenLoop(); }
            }, "glitchos-vosk-finder");
            listenThread.setDaemon(true);
            listenThread.start();
        } else if (!want && running.get()) {
            running.set(false);
        }
        if (!isEnabled(this)) {
            stopSelf();
        }
    }

    private void runListenLoop() {
        File modelDir = new File(getFilesDir(), "vosk-ru");
        if (!new File(modelDir, "am/final.mdl").isFile()) {
            AppChoiceInstaller.unpackVoskModel(new File(AppChoiceInstaller.ZIP_VOSK_RU), modelDir);
        }
        if (!new File(modelDir, "am/final.mdl").isFile() || !VoskBridge.ensureLoaded()) {
            running.set(false);
            return;
        }
        long modelPtr = VoskBridge.nativeCreateModel(modelDir.getAbsolutePath());
        if (modelPtr == 0) {
            running.set(false);
            return;
        }
        String custom = customPhrases(this);
        long recPtr = VoskBridge.nativeCreateRecognizer(modelPtr, (float) SAMPLE_RATE, FinderPolicy.buildVoskGrammarJson(custom));
        if (recPtr == 0) {
            VoskBridge.nativeFreeModel(modelPtr);
            running.set(false);
            return;
        }
        AudioRecord recorder = null;
        try {
            int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufBytes = Math.max(minBuf * 2, SAMPLE_RATE * 2 / 2);
            recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufBytes);
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                running.set(false);
                return;
            }
            recorder.startRecording();
            short[] pcm = new short[3200]; // 200ms chunks
            long activeUntil = 0L;
            while (running.get() && canListenNow() && !beaconActive.get()) {
                int n = recorder.read(pcm, 0, pcm.length);
                if (n <= 0) continue;
                long now = System.currentTimeMillis();
                if (FinderPolicy.isAboveSpeechEnergy(pcm, n)) {
                    activeUntil = now + 2400L;
                }
                if (now > activeUntil) continue;
                int fin = VoskBridge.nativeAcceptWaveform(recPtr, pcm, n);
                String json = fin != 0 ? VoskBridge.nativeResult(recPtr) : VoskBridge.nativePartialResult(recPtr);
                String text = extractVoskText(json);
                if (FinderPolicy.matchesWakePhrase(text, custom)) {
                    VoskBridge.nativeReset(recPtr);
                    running.set(false);
                    final String matched = text;
                    main.post(new Runnable() {
                        @Override public void run() { startBeacon(matched); }
                    });
                    break;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            running.set(false);
            if (recorder != null) {
                try { recorder.stop(); } catch (Throwable ignored) { }
                try { recorder.release(); } catch (Throwable ignored) { }
            }
            VoskBridge.nativeFreeRecognizer(recPtr);
            VoskBridge.nativeFreeModel(modelPtr);
        }
    }

    private static String extractVoskText(String json) {
        if (json == null || json.isEmpty()) return "";
        try {
            Map<String, Object> m = MiniJson.obj(MiniJson.parse(json));
            String t = MiniJson.str(m, "text");
            if (t != null && !t.isEmpty()) return t;
            String p = MiniJson.str(m, "partial");
            return p == null ? "" : p;
        } catch (RuntimeException e) {
            return "";
        }
    }

    private synchronized void startBeacon(String phrase) {
        if (beaconActive.getAndSet(true)) return;
        running.set(false);

        // USAGE_ALARM respects the owner's Android policy. Never rewrite DND or ringer mode.
        AudioManager am = getSystemService(AudioManager.class);
        if (am != null) {
            try {
                savedAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM);
                am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            } catch (SecurityException ignored) { }
        }

        // Launch full-screen lockscreen-visible STOP screen.
        try {
            Intent ui = new Intent(this, FinderAlertActivity.class)
                    .putExtra(FinderAlertActivity.EXTRA_PHRASE, phrase)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(ui);
        } catch (RuntimeException ignored) { }

        // Start vibration + synthesized pulsing alarm tone via AudioTrack (USAGE_ALARM).
        beaconThread = new Thread(new Runnable() {
            @Override public void run() { runBeaconLoop(); }
        }, "glitchos-finder-beacon");
        beaconThread.setDaemon(true);
        beaconThread.start();
    }

    private void runBeaconLoop() {
        Vibrator vib = getSystemService(Vibrator.class);
        FinderToneGenerator tone = new FinderToneGenerator();
        try {
            if (vib != null && vib.hasVibrator()) {
                long[] pattern = { 0L, 500L, 250L, 500L, 450L };
                vib.vibrate(VibrationEffect.createWaveform(pattern, 0));
            }
            tone.start(this, FinderToneGenerator.selectedPreset(this));
            long deadline = System.currentTimeMillis() + BEACON_TIMEOUT_MS;
            while (beaconActive.get() && System.currentTimeMillis() < deadline) {
                try { Thread.sleep(200L); } catch (InterruptedException ignored) { break; }
            }
        } catch (Throwable ignored) {
        } finally {
            tone.stop(this);
            if (vib != null) {
                try { vib.cancel(); } catch (Throwable ignored) { }
            }
            main.post(new Runnable() {
                @Override public void run() { stopBeacon(); }
            });
        }
    }

    private synchronized void stopBeacon() {
        if (!beaconActive.getAndSet(false)) return;
        Vibrator vib = getSystemService(Vibrator.class);
        if (vib != null) { try { vib.cancel(); } catch (RuntimeException ignored) { } }
        AudioManager am = getSystemService(AudioManager.class);
        if (am != null) {
            try {
                if (savedAlarmVolume >= 0) am.setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolume, 0);
            } catch (SecurityException ignored) { }
        }
        savedAlarmVolume = -1;
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (event == null || event.sensor == null) return;
        if (event.sensor.getType() == Sensor.TYPE_PROXIMITY) {
            boolean near = event.values[0] < Math.min(3f, event.sensor.getMaximumRange());
            if (near != proximityNear) {
                proximityNear = near;
                evaluateListening();
            }
        } else if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            float g = (float) Math.sqrt(event.values[0] * event.values[0]
                    + event.values[1] * event.values[1]
                    + event.values[2] * event.values[2]);
            if (Math.abs(g - SensorManager.GRAVITY_EARTH) > 1.4f) {
                lastMotionMs = System.currentTimeMillis();
                stationary = false;
            } else if ((System.currentTimeMillis() - lastMotionMs) > 60000L) {
                stationary = true;
            }
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    @Override public void onDestroy() {
        running.set(false);
        stopBeacon();
        if (sensors != null) sensors.unregisterListener(this);
        if (stateReceiverRegistered) {
            try { unregisterReceiver(stateReceiver); } catch (RuntimeException ignored) { }
            stateReceiverRegistered = false;
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
