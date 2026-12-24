package app.contouros.home;

/** Values are the ChoiceProfile root choices. Unknown or stale replies never arm a reboot. */
final class MintRootTransition {
    private static final String[] COMMAND = { "root ksu", "root none", "root magisk" };
    private static final String[] ASK = { "ASK_RESTORE_K", "ASK_RESTORE_N", "ASK_INSTALL_M" };
    private static final String[] DONE = { "OK_KSU_ACTIVE", "OK_NONE_ACTIVE", "OK_MAGISK_ACTIVE" };

    static String command(int target) {
        return target >= 0 && target < COMMAND.length ? COMMAND[target] : null;
    }

    static boolean asks(int target, String result) {
        return command(target) != null && ASK[target].equals(result);
    }

    static int active(String result) {
        for (int i = 0; i < DONE.length; i++) if (DONE[i].equals(result)) return i;
        return -1;
    }

    static boolean accepts(int target, String result) {
        return command(target) != null && result != null &&
                (result.startsWith("ERR_") || active(result) == target || asks(target, result));
    }

    private MintRootTransition() {}
}
