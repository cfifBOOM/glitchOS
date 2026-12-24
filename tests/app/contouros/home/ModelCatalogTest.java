package app.contouros.home;

public final class ModelCatalogTest {
    private static int checks;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("ModelCatalog check " + (checks + 1));
        checks++;
    }

    private static void verify(ModelCatalog expected, String name, long size, String hash) {
        byte[] digest = new byte[32];
        for (int i = 0; i < digest.length; i++) {
            digest[i] = (byte) Integer.parseInt(hash.substring(2 * i, 2 * i + 2), 16);
        }
        check(expected.filename.equals(name));
        check(expected.bytes == size);
        check(ModelCatalog.named(name) == expected);
        check(ModelCatalog.named("../" + name) == null);
        check(ModelCatalog.named(name + ".part") == null);
        check(ModelCatalog.identify(size, digest) == expected);
        check(ModelCatalog.identify(size - 1, digest) == null);
        check(ModelCatalog.identify(size + 1, digest) == null);
        check(ModelCatalog.identify(size, null) == null);
        check(ModelCatalog.identify(size, new byte[31]) == null);
        for (ModelCatalog other : ModelCatalog.values()) {
            if (other != expected) check(ModelCatalog.identify(other.bytes, digest) == null);
        }
        for (int i = 0; i < digest.length; i++) {
            digest[i] ^= 1;
            check(ModelCatalog.identify(size, digest) == null);
            digest[i] ^= 1;
        }
        for (long threshold : new long[]{0L, 384L << 20, 1L << 30}) {
            long required = size + (expected == ModelCatalog.Q4
                    ? Math.max(threshold, 512L << 20) : threshold + ((expected == ModelCatalog.Q3 ? 512L : 1536L) << 20));
            check(expected.requiredRam(threshold) == required);
            check(!expected.canStart(required - 1, threshold, false));
            check(!expected.canStart(required, threshold, false));
            check(expected.canStart(required + 1, threshold, false));
            check(!expected.canStart(required + 1, threshold, true));
        }
    }

    private static void fajita() {
        long total = 9864236L * 1024, available = 5544268L * 1024, threshold = 322560L * 1024;
        ModelCatalog model = ModelCatalog.Q3;
        long need = model.requiredRam(threshold);
        check(total > available && available == 5677330432L && threshold == 330301440L);
        check(need == 5540816032L && need > model.bytes + threshold);
        check(model.canStart(available, threshold, false));
        check(!model.canStart(available, threshold, true));
        check(!model.canStart(4L << 30, threshold, false));
        check(!model.canStart(available, -1, false));
        check(!model.canStart(Long.MAX_VALUE, Long.MAX_VALUE, false));
        check(!model.requestTrim(need-1, threshold, false, null));
        class Candidate implements ModelCatalog.CacheTrim {
            ModelCatalog.TaskState state;
            boolean stillEligible = true;
            int attempts;
            public ModelCatalog.TaskState state() { return state; }
            public boolean requestIfStillOrdinaryCached() { attempts++; return stillEligible; }
        }
        Candidate task = new Candidate();
        for (ModelCatalog.TaskState state : ModelCatalog.TaskState.values()) {
            task.state = state;
            boolean allowed = state == ModelCatalog.TaskState.ORDINARY_CACHED;
            int calls = task.attempts;
            check(model.requestTrim(need-1, threshold, false, task) == allowed);
            check(task.attempts == calls + (allowed ? 1 : 0));
        }
        task.state = ModelCatalog.TaskState.ORDINARY_CACHED;
        check(!model.requestTrim(available, threshold, false, task));
        check(!model.requestTrim(need-1, threshold, true, task));
        check(!model.requestTrim(4L << 30, threshold, false, task));
        check(!ModelCatalog.Q4.requestTrim(ModelCatalog.Q4.requiredRam(threshold)-1, threshold, false, task));
        check(task.attempts == 1);
        task.stillEligible = false;
        check(!model.requestTrim(need-1, threshold, false, task));
        check(!model.canStart(need-1, threshold, false));
        System.out.println("PASS: fajita Q3_K_M avail=" + available + " threshold=" + threshold
                + " required=" + need + " margin=" + (available-need)
                + " admit=true lowMemory=false; deficit and protected trim rejected");
    }

    public static void main(String[] args) {
        fajita();
        check(ModelCatalog.values().length == 3);
        check(ModelCatalog.named(null) == null);
        check(ModelCatalog.named("") == null);
        check(ModelCatalog.named("unknown.gguf") == null);
        check(ModelCatalog.maxBytes() == 4673643680L);
        check(ModelCatalog.maxBytes() > 0xffffffffL);
        verify(ModelCatalog.Q4, "Qwen3.5-4B-Q4_K_M.gguf", 3032091584L,
                "217002fa8008ef4fc6d548353a3aebef055a96e6ff8e0e2c0953ef8254a89c14");
        verify(ModelCatalog.IQ3, "Qwen3.5-9B-IQ3_S-3.15bpw.gguf", 3533246304L,
                "5742572d2900848f632e93764f9e6a56779263287e3fca93df5cbfdbc2876bf7");
        verify(ModelCatalog.Q3, "Qwen3.5-9B-Q3_K_M.gguf", 4673643680L,
                "186f5a8ea7a113615b9f7c2cffbe229239ee499caa3f28f2e874ab46cfd33c29");
        System.out.println("PASS: " + checks + " checks, model identities, size bounds and RAM gates");
    }
}
