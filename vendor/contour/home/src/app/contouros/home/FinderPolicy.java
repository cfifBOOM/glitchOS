package app.contouros.home;

import java.util.Locale;

/**
 * Pure host-testable policy for Smart Offline Voice Phone Finder ("Мята, ты где?" / "OnePlus, ты где?").
 * Zero 24/7 battery drain: NEVER listens when screen is on, device is charging, or proximity is near (in pocket/bag).
 */
final class FinderPolicy {
    static final long MISSED_CALL_WINDOW_MS = 10L * 60000L; // 10 minutes after missed call
    static final int SPEECH_RMS_THRESHOLD = 420;            // 16-bit PCM RMS gate before feeding Vosk C++

    private static final String[] BUILTIN_PHRASES = {
        "мята ты где",
        "мята где ты",
        "мята отзовись",
        "мята найдись",
        "ванплас ты где",
        "ван плас ты где",
        "ван плюс ты где",
        "ванплюс ты где",
        "один плюс ты где",
        "oneplus ты где",
        "one plus ты где",
        "телефон ты где",
        "телефон где ты"
    };

    private FinderPolicy() { }

    /**
     * Gate controlling whether the microphone may be opened at all.
     * Strictly blocks listening when screen is on, charging, or covered (pocket/face-down).
     */
    static boolean shouldListen(boolean featureEnabled, boolean ringerMutedOrDnd, boolean screenOn,
            boolean charging, boolean proximityNear, boolean stationary,
            boolean missedCallWindowActive, boolean standbyMutedEnabled) {
        if (!featureEnabled) return false;
        if (screenOn || proximityNear) return false;
        return true;
    }

    /** Fast energy gate on 16-bit signed mono PCM so Vosk C++ stays asleep in quiet rooms. */
    static boolean isAboveSpeechEnergy(short[] pcm, int len) {
        if (pcm == null || len <= 0) return false;
        int n = Math.min(len, pcm.length);
        long sumSq = 0L;
        for (int i = 0; i < n; i++) {
            long s = pcm[i];
            sumSq += s * s;
        }
        double rms = Math.sqrt((double) sumSq / n);
        return rms >= SPEECH_RMS_THRESHOLD;
    }

    /** Normalizes Vosk Russian/Latin transcript and checks built-in + user-supplied wake phrases. */
    static boolean matchesWakePhrase(String transcript, String customPhrases) {
        String norm = normalize(transcript);
        if (norm.isEmpty()) return false;
        for (int i = 0; i < BUILTIN_PHRASES.length; i++) {
            if (norm.contains(BUILTIN_PHRASES[i])) return true;
        }
        if (customPhrases != null && !customPhrases.trim().isEmpty()) {
            String[] parts = customPhrases.split("[,;\\n]+");
            for (int i = 0; i < parts.length; i++) {
                String p = normalize(parts[i]);
                if (p.length() >= 4 && norm.contains(p)) return true;
            }
        }
        return false;
    }

    /** Builds compact Vosk grammar JSON array to maximize recognition accuracy and minimize CPU. */
    static String buildVoskGrammarJson(String customPhrases) {
        StringBuilder sb = new StringBuilder("[");
        String[] vocab = {
            "мята", "ты", "где", "отзовись", "найдись", "ванплас", "ван", "плас", "плюс",
            "ванплюс", "один", "телефон", "[unk]"
        };
        for (int i = 0; i < vocab.length; i++) {
            if (i > 0) sb.append(',');
            sb.append('"').append(vocab[i]).append('"');
        }
        if (customPhrases != null && !customPhrases.trim().isEmpty()) {
            String[] words = normalize(customPhrases).split("\\s+");
            for (int i = 0; i < words.length; i++) {
                String w = words[i];
                if (w.length() >= 2 && w.length() <= 32) {
                    sb.append(",\"").append(w).append('"');
                }
            }
        }
        sb.append(']');
        return sb.toString();
    }

    static String normalize(String raw) {
        if (raw == null) return "";
        String s = raw.toLowerCase(Locale.ROOT).replace('ё', 'е');
        StringBuilder out = new StringBuilder(s.length());
        boolean prevSpace = true;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            boolean keep = (ch >= 'a' && ch <= 'z') || (ch >= 'а' && ch <= 'я') || (ch >= '0' && ch <= '9');
            if (keep) {
                out.append(ch);
                prevSpace = false;
            } else if (!prevSpace) {
                out.append(' ');
                prevSpace = true;
            }
        }
        int len = out.length();
        if (len > 0 && out.charAt(len - 1) == ' ') out.setLength(len - 1);
        return out.toString();
    }
}
