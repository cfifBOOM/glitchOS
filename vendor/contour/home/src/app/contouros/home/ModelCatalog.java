package app.contouros.home;

import java.security.MessageDigest;
import java.util.Locale;

/** Local copies supported by this build. A provider-supplied filename is never trusted. */
enum ModelCatalog {
    Q4("4B · Q4_K_M", "Qwen3.5-4B-Q4_K_M.gguf", 3032091584L,
            "217002fa8008ef4fc6d548353a3aebef055a96e6ff8e0e2c0953ef8254a89c14"),
    IQ3("9B · IQ3_S", "Qwen3.5-9B-IQ3_S-3.15bpw.gguf", 3533246304L,
            "5742572d2900848f632e93764f9e6a56779263287e3fca93df5cbfdbc2876bf7"),
    Q3("9B · Q3_K_M", "Qwen3.5-9B-Q3_K_M.gguf", 4673643680L,
            "186f5a8ea7a113615b9f7c2cffbe229239ee499caa3f28f2e874ab46cfd33c29");

    final String label;
    final String filename;
    final long bytes;
    private final byte[] digest = new byte[32];

    ModelCatalog(String label, String filename, long bytes, String sha) {
        this.label = label;
        this.filename = filename;
        this.bytes = bytes;
        if (sha.length() != 64) throw new IllegalArgumentException("Invalid digest");
        for (int i = 0; i < digest.length; i++) {
            digest[i] = (byte) Integer.parseInt(sha.substring(i * 2, i * 2 + 2), 16);
        }
    }

    static ModelCatalog named(String filename) {
        for (ModelCatalog entry : values()) if (entry.filename.equals(filename)) return entry;
        return null;
    }

    static ModelCatalog identify(long size, byte[] sha) {
        if (sha == null) return null;
        for (ModelCatalog entry : values()) {
            if (size == entry.bytes && MessageDigest.isEqual(entry.digest, sha)) return entry;
        }
        return null;
    }

    static long maxBytes() {
        long max = 0;
        for (ModelCatalog entry : values()) max = Math.max(max, entry.bytes);
        return max;
    }

    private static final long WORKSPACE = 512L << 20;

    // Admission estimate, not a peak RSS guarantee. Budget one full copy of the
    // file-backed Q3 weights (not a second copy for the page cache), plus a
    // tentative native workspace for ctx 1536 / batch 128 and Android's reserve.
    // Keep the existing 4B and IQ3 policies unchanged.
    long requiredRam(long threshold) {
        long reserve = Math.max(0L, threshold);
        long fixed = bytes;
        if (this == Q4) reserve = Math.max(reserve, WORKSPACE);
        else fixed += this == Q3 ? WORKSPACE : (1536L << 20);
        return reserve > Long.MAX_VALUE - fixed ? Long.MAX_VALUE : fixed + reserve;
    }

    boolean canStart(long available, long threshold, boolean lowMemory) {
        return !lowMemory && threshold >= 0 && available > requiredRam(threshold);
    }

    // Only the OS can classify a task and recheck its identity, state and
    // protection atomically when requesting a cooperative cache trim.
    enum TaskState { UNKNOWN, ACTIVE, SERVICE, PINNED, PROTECTED, ORDINARY_CACHED }
    interface CacheTrim {
        TaskState state();
        boolean requestIfStillOrdinaryCached();
    }

    boolean requestTrim(long available, long threshold, boolean lowMemory, CacheTrim task) {
        if (this != Q3 || task == null || lowMemory || threshold < 0 || available <= threshold
                || canStart(available, threshold, false) || requiredRam(threshold) - available > WORKSPACE)
            return false;
        return task.state() == TaskState.ORDINARY_CACHED && task.requestIfStillOrdinaryCached();
    }

    static String gb(long bytes) {
        return String.format(Locale.forLanguageTag("ru"), "%.2f ГБ", bytes / 1_000_000_000.0);
    }
}
