package app.contouros.home;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/**
 * Generates loud yet crystal-clear, pleasant multi-harmonic discovery melodies on USAGE_ALARM
 * so the user can locate the phone across rooms without harsh grating siren tones.
 */
final class FinderToneGenerator {
    static final String[] PRESET_NAMES = {
        "Мятный Кристалл (перезвон)",
        "Неоновый Маяк (тёплый синт)",
        "Созвездие (яркий аккорд)"
    };
    private static final String PREFS = "mintglitch_finder_tone_v1";
    private static final String KEY_PRESET = "tone_preset";
    private static final int SAMPLE_RATE = 44100;

    private volatile boolean playing;
    private Thread thread;
    private int savedAlarmVol = -1;

    static int selectedPreset(Context c) {
        int v = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_PRESET, 0);
        return v < 0 || v >= PRESET_NAMES.length ? 0 : v;
    }

    static void setSelectedPreset(Context c, int idx) {
        int safe = idx < 0 || idx >= PRESET_NAMES.length ? 0 : idx;
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_PRESET, safe).apply();
    }

    synchronized void start(final Context c, final int preset) {
        stop(c);
        playing = true;
        final AudioManager am = c.getSystemService(AudioManager.class);
        if (am != null) {
            try {
                savedAlarmVol = am.getStreamVolume(AudioManager.STREAM_ALARM);
                int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                am.setStreamVolume(AudioManager.STREAM_ALARM, Math.max(1, (int) Math.round(max * 0.94)), 0);
            } catch (RuntimeException ignored) { }
        }
        final short[] pcm = buildLoopPcm(preset);
        thread = new Thread(() -> {
            AudioTrack track = null;
            try {
                int minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(SAMPLE_RATE)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build())
                        .setBufferSizeInBytes(Math.max(minBuf * 2, 16384))
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build();
                track.play();
                while (playing) {
                    int off = 0;
                    while (playing && off < pcm.length) {
                        int chunk = Math.min(4096, pcm.length - off);
                        int w = track.write(pcm, off, chunk);
                        if (w <= 0) break;
                        off += w;
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (track != null) {
                    try { track.stop(); } catch (RuntimeException ignored) { }
                    try { track.release(); } catch (RuntimeException ignored) { }
                }
            }
        }, "mintglitch-finder-tone");
        thread.start();
    }

    synchronized void stop(Context c) {
        playing = false;
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
        if (savedAlarmVol >= 0 && c != null) {
            try {
                AudioManager am = c.getSystemService(AudioManager.class);
                if (am != null) am.setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVol, 0);
            } catch (RuntimeException ignored) { }
            savedAlarmVol = -1;
        }
    }

    static short[] buildLoopPcm(int preset) {
        // 2.4 second musical phrase that carries loudly & pleasantly
        int total = (int) (SAMPLE_RATE * 2.4);
        double[] buf = new double[total];
        double[][] notes;
        if (preset == 1) {
            // Neon Beacon: warm octave synth chime
            notes = new double[][] {
                {523.25, 0.00, 0.42}, {783.99, 0.16, 0.45}, {1046.50, 0.34, 0.65},
                {880.00, 0.85, 0.40}, {1046.50, 1.05, 0.55}, {1318.51, 1.28, 0.80}
            };
        } else if (preset == 2) {
            // Constellation: bright acoustic harmonic pulse
            notes = new double[][] {
                {587.33, 0.00, 0.36}, {880.00, 0.14, 0.38}, {1174.66, 0.28, 0.44}, {1479.98, 0.44, 0.65},
                {1174.66, 1.05, 0.38}, {1479.98, 1.22, 0.78}
            };
        } else {
            // Mint Crystal: Cmaj9 crystalline bell arpeggio (loud, clear, unmistakable)
            notes = new double[][] {
                {523.25, 0.00, 0.50}, {659.25, 0.14, 0.50}, {783.99, 0.28, 0.52},
                {987.77, 0.42, 0.58}, {1174.66, 0.58, 0.85},
                {1046.50, 1.25, 0.52}, {1318.51, 1.42, 0.78}
            };
        }
        for (int n = 0; n < notes.length; n++) {
            double f0 = notes[n][0];
            int start = (int) (notes[n][1] * SAMPLE_RATE);
            int len = (int) (notes[n][2] * SAMPLE_RATE);
            for (int i = 0; i < len && start + i < total; i++) {
                double t = i / (double) SAMPLE_RATE;
                double attack = Math.min(1.0, t / 0.012);
                double decay = Math.exp(-t * 4.2);
                double env = attack * decay;
                double s = 0.62 * Math.sin(2.0 * Math.PI * f0 * t)
                        + 0.24 * Math.sin(2.0 * Math.PI * f0 * 2.0 * t)
                        + 0.10 * Math.sin(2.0 * Math.PI * f0 * 3.0 * t)
                        + 0.04 * Math.sin(2.0 * Math.PI * f0 * 4.0 * t);
                buf[start + i] += s * env;
            }
        }
        double peak = 0.01;
        for (int i = 0; i < total; i++) peak = Math.max(peak, Math.abs(buf[i]));
        short[] out = new short[total];
        double gain = 29500.0 / peak;
        for (int i = 0; i < total; i++) {
            int v = (int) Math.round(buf[i] * gain);
            if (v > 32767) v = 32767;
            if (v < -32768) v = -32768;
            out[i] = (short) v;
        }
        return out;
    }
}
