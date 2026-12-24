package app.contouros.home;

public final class MintRootTransitionTest {
    private static void check(boolean yes) {
        if (!yes) throw new AssertionError();
    }

    public static void main(String[] args) {
        String[] ask = { "ASK_RESTORE_K", "ASK_RESTORE_N", "ASK_INSTALL_M" };
        String[] done = { "OK_KSU_ACTIVE", "OK_NONE_ACTIVE", "OK_MAGISK_ACTIVE" };
        for (int from = 0; from < 3; from++) {
            for (int to = 0; to < 3; to++) {
                boolean reboot = (from == 2) != (to == 2);
                String reply = reboot ? ask[to] : done[to];
                check(MintRootTransition.accepts(to, reply));
                check(MintRootTransition.asks(to, reply) == reboot);
                check(MintRootTransition.active(reply) == (reboot ? -1 : to));
                check(!MintRootTransition.accepts((to + 1) % 3, reply));
                check(!MintRootTransition.accepts(to, reply + "_REBOOT"));
                check(!MintRootTransition.asks(to, "ERR_RECOVERY_FAILED"));
            }
        }
        check(!MintRootTransition.accepts(-1, "ASK_RESTORE_K"));
        check(!MintRootTransition.accepts(3, null));
        System.out.println("PASS MintRootTransition 9 pairs, wrong target, errors and stale replies");
    }
}
