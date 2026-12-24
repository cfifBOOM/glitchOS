package app.contouros.home;

/**
 * Minimal JNI bridge to embedded libvosk.so via libglitchos_vosk_jni.so.
 * Loaded lazily ONLY when PhoneFinderService actually starts listening.
 */
final class VoskBridge {
    private static volatile boolean loaded;
    private static volatile boolean loadAttempted;

    private VoskBridge() { }

    static synchronized boolean ensureLoaded() {
        if (loadAttempted) return loaded;
        loadAttempted = true;
        try {
            System.loadLibrary("vosk");
        } catch (Throwable ignored) { }
        try {
            System.loadLibrary("glitchos_vosk_jni");
            loaded = nativeInit();
        } catch (Throwable e) {
            loaded = false;
        }
        return loaded;
    }

    static native boolean nativeInit();
    static native long nativeCreateModel(String modelDirPath);
    static native void nativeFreeModel(long modelPtr);
    static native long nativeCreateRecognizer(long modelPtr, float sampleRate, String grammarJson);
    static native int nativeAcceptWaveform(long recPtr, short[] pcm, int length);
    static native String nativeResult(long recPtr);
    static native String nativePartialResult(long recPtr);
    static native void nativeReset(long recPtr);
    static native void nativeFreeRecognizer(long recPtr);
}
