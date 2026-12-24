package app.contouros.home;

import android.app.ActivityManager.RunningAppProcessInfo;
import android.content.pm.ApplicationInfo;
import app.contouros.home.CacheTrimProvider.Target;
import app.contouros.home.ModelCatalog.TaskState;
import java.util.Collections;
import java.util.Set;

public final class CacheTrimProviderTest {
    private static int checks;
    private static final int CACHED = RunningAppProcessInfo.IMPORTANCE_CACHED;
    private static final String APP = "org.example.notes";
    private static final Target ROW = new Target(APP, 10601, 502);
    private static final Set<String> NONE = Collections.emptySet();
    private static final Set<Integer> IDLE = Collections.emptySet();

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("CacheTrimProvider check " + (checks + 1));
        checks++;
    }

    public static void main(String[] args) {
        check(CacheTrimProvider.classify(ROW, CACHED, 0, true, NONE, NONE, IDLE) == TaskState.ORDINARY_CACHED);
        check(CacheTrimProvider.classify(new Target(APP, 1000, 502), CACHED, 0, true,
                NONE, NONE, IDLE) == TaskState.PROTECTED);
        check(CacheTrimProvider.classify(new Target(APP, ROW.uid, 0), CACHED, 0, true,
                NONE, NONE, IDLE) == TaskState.UNKNOWN);
        for (String name : new String[]{"android", "com.termux", "com.termux.boot", "com.termux.api", "app.contouros.home"}) {
            check(CacheTrimProvider.classify(new Target(name, 10601, 502), CACHED, 0, true,
                    NONE, NONE, IDLE) == TaskState.PROTECTED);
        }
        for (int flag : new int[]{ApplicationInfo.FLAG_SYSTEM, ApplicationInfo.FLAG_UPDATED_SYSTEM_APP,
                ApplicationInfo.FLAG_PERSISTENT, ApplicationInfo.FLAG_SUSPENDED, ApplicationInfo.FLAG_STOPPED}) {
            check(CacheTrimProvider.classify(ROW, CACHED, flag, true, NONE, NONE, IDLE) == TaskState.PROTECTED);
        }
        check(CacheTrimProvider.classify(ROW, CACHED, 0, true, Collections.singleton(APP), NONE, IDLE)
                == TaskState.PROTECTED);
        check(CacheTrimProvider.classify(ROW, CACHED, 0, true, NONE, Collections.singleton(APP), IDLE)
                == TaskState.PINNED);
        check(CacheTrimProvider.classify(ROW, CACHED, 0, true, NONE, NONE, Collections.singleton(ROW.uid))
                == TaskState.SERVICE);
        for (int level : new int[]{RunningAppProcessInfo.IMPORTANCE_SERVICE,
                RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE, RunningAppProcessInfo.IMPORTANCE_VISIBLE,
                RunningAppProcessInfo.IMPORTANCE_FOREGROUND, RunningAppProcessInfo.IMPORTANCE_GONE, CACHED+1})
            check(CacheTrimProvider.classify(ROW, level, 0, true, NONE, NONE, IDLE) != TaskState.ORDINARY_CACHED);
        check(CacheTrimProvider.classify(ROW, CACHED, 0, false, NONE, NONE, IDLE) == TaskState.UNKNOWN);
        check(CacheTrimProvider.classify(ROW, CACHED, 0, true, null, NONE, IDLE) == TaskState.UNKNOWN);
        check(CacheTrimProvider.classify(ROW, CACHED, 0, true, NONE, null, IDLE) == TaskState.UNKNOWN);
        check(CacheTrimProvider.classify(ROW, CACHED, 0, true, NONE, NONE, null) == TaskState.UNKNOWN);
        check(ROW.sameProcess(new Target(APP, ROW.uid, ROW.pid)));
        check(!ROW.sameProcess(null));
        check(!ROW.sameProcess(new Target(APP, ROW.uid, ROW.pid+1)));
        check(!ROW.sameProcess(new Target(APP, ROW.uid+1, ROW.pid)));
        check(!ROW.sameProcess(new Target("org.example.other", ROW.uid, ROW.pid)));
        Target original = new Target(APP, ROW.uid, ROW.pid, 71L);
        check(original.sameProcess(new Target(APP, ROW.uid, ROW.pid, 71L)));
        check(!original.sameProcess(new Target(APP, ROW.uid, ROW.pid, 72L)));
        check(!original.sameProcess(ROW));
        String owner = "com.android.launcher3";
        String type = "com.android.quickstep.util.MintCacheGuardProvider";
        String permission = "android.permission.WRITE_SECURE_SETTINGS";
        int system = ApplicationInfo.FLAG_SYSTEM;
        check(CacheTrimProvider.trustedOwner(owner, type, system, true, true, false, permission, permission));
        for (int i = 0; i < 8; i++) {
            check(!CacheTrimProvider.trustedOwner(i == 0 ? "other" : owner,
                    i == 1 ? "other" : type, i == 2 ? 0 : system, i != 3,
                    i != 4, i == 5, i == 6 ? null : permission, i == 7 ? null : permission));
        }
        System.out.println("PASS: " + checks + " CacheTrimProvider checks, synthetic protection lists, service UIDs, Termux, pinned tasks and identity changes");
    }
}
