package app.contouros.home;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ProviderInfo;
import android.os.Bundle;
import android.os.UserManager;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.UserHandle;
import java.util.HashSet;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import app.contouros.home.ModelCatalog.TaskState;

/** A single candidate for one Q3 generation attempt. No process list survives the attempt. */
final class CacheTrimProvider implements ModelCatalog.CacheTrim {
    // A complete answer must come from the owners of these states. Trebuchet's
    // glitchos_locked_tasks/locked_packages_v1 is private to its own UID.
    // ActivityManager.getRunningServices() can be filtered to the caller's UID.
    // Neither an empty local preference nor an empty filtered result proves safety.
    interface SystemGuard {
        Set<String> lockedPackages();
        Set<Integer> serviceUids();
        // Recheck identity, all protections and cache state atomically before a cooperative trim.
        boolean trimIfStillOrdinaryCached(String pkg, int uid, int pid);
    }

    private final Context app;
    private final SystemGuard guard;
    private Target selected;

    CacheTrimProvider(Context app) {
        this.app = app;
        // A real Application wraps its system context. Tests may also inject a complete guard.
        guard = app instanceof SystemGuard ? (SystemGuard) app
                : app instanceof ContextWrapper ? new RecentsGuard(app) : null;
    }

    static final class Target {
        final String pkg;
        final int uid, pid;
        final long start;
        Target(String pkg, int uid, int pid) { this(pkg, uid, pid, 0); }
        Target(String pkg, int uid, int pid, long start) {
            this.start = start;
            this.pkg = pkg;
            this.uid = uid;
            this.pid = pid;
        }
        boolean sameProcess(Target next) {
            return next != null && uid == next.uid && pid == next.pid && start == next.start
                    && pkg.equals(next.pkg);
        }
    }

    static TaskState classify(Target row, int importance, int flags, boolean singleOwner,
            Set<String> keep, Set<String> locked, Set<Integer> services) {
        if (row == null || row.pid <= 0 || row.uid <= 0 || row.pkg == null || row.pkg.isEmpty())
            return TaskState.UNKNOWN;
        String pkg = row.pkg;
        if (row.uid < Process.FIRST_APPLICATION_UID || pkg.equals("android")
                || pkg.equals("com.termux") || pkg.startsWith("com.termux.") || pkg.equals("app.contouros.home")
                || (flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
                | ApplicationInfo.FLAG_PERSISTENT | ApplicationInfo.FLAG_SUSPENDED
                | ApplicationInfo.FLAG_STOPPED)) != 0 || (keep != null && keep.contains(pkg)))
            return TaskState.PROTECTED;
        if (locked != null && locked.contains(pkg)) return TaskState.PINNED;
        if (importance == RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
                || importance == RunningAppProcessInfo.IMPORTANCE_SERVICE
                || (services != null && services.contains(row.uid))) return TaskState.SERVICE;
        if (importance != RunningAppProcessInfo.IMPORTANCE_CACHED) return TaskState.ACTIVE;
        if (!singleOwner || keep == null || locked == null || services == null) return TaskState.UNKNOWN;
        return TaskState.ORDINARY_CACHED;
    }

    static boolean trustedOwner(String pkg, String type, int flags, boolean sameUser,
            boolean enabled, boolean grantsUris, String readPermission, String writePermission) {
        String permission = "android.permission.WRITE_SECURE_SETTINGS";
        return "com.android.launcher3".equals(pkg)
                && "com.android.quickstep.util.MintCacheGuardProvider".equals(type)
                && (flags & ApplicationInfo.FLAG_SYSTEM) != 0 && enabled && sameUser && !grantsUris
                && permission.equals(readPermission) && permission.equals(writePermission);
    }

    /** The Recents UID can see other UIDs' cached processes and services. Home cannot.
     * Request a single candidate directly from its same-user provider on every pass.
     * Never treat an absent, incomplete or obsolete snapshot as an empty protection set. */
    private static final class RecentsGuard implements SystemGuard {
        private static final String AUTHORITY = "com.android.launcher3.glitchos.cache_guard";
        private final Context app;
        private Target current;
        private Set<String> pins;
        private Set<Integer> services;
        RecentsGuard(Context app) { this.app = app; }

        private Bundle call(String method, Bundle args) {
            UserManager users = app.getSystemService(UserManager.class);
            if (users == null || !users.isUserUnlocked()) return null;
            ProviderInfo p = app.getPackageManager().resolveContentProvider(AUTHORITY, 0);
            if (p == null || !p.exported || p.directBootAware || !AUTHORITY.equals(p.authority)
                    || p.applicationInfo == null || !p.packageName.equals(p.applicationInfo.packageName)
                    || !trustedOwner(p.packageName, p.name, p.applicationInfo.flags,
                    Process.myUserHandle().equals(UserHandle.getUserHandleForUid(p.applicationInfo.uid)),
                    p.enabled && p.applicationInfo.enabled, p.grantUriPermissions,
                    p.readPermission, p.writePermission)) return null;
            return app.getContentResolver().call(AUTHORITY, method, null, args);
        }

        private Bundle request(Set<String> keep) {
            Bundle args = new Bundle();
            args.putStringArray("keep", keep.toArray(new String[0]));
            return args;
        }

        Target select(Set<String> keep) {
            current = null;
            pins = null;
            services = null;
            if (keep == null || keep.size() > 1024) return null;
            Bundle b = call("snapshot", request(keep));
            if (b == null || b.getBoolean("trimmed", true)) return null;
            String[] locked = b.getStringArray("locked");
            int[] busy = b.getIntArray("busy");
            if (locked == null || locked.length > 1024 || busy == null || busy.length > 1024) return null;
            Set<String> names = new HashSet<>();
            for (String pkg : locked) {
                if (pkg == null || pkg.isEmpty() || !names.add(pkg)) return null;
            }
            Set<Integer> ids = new HashSet<>();
            for (int id : busy) {
                if (id < 0 || !Process.myUserHandle().equals(UserHandle.getUserHandleForUid(id))) return null;
                ids.add(id);
            }
            pins = Collections.unmodifiableSet(names);
            services = Collections.unmodifiableSet(ids);
            String pkg = b.getString("pkg");
            int uid = b.getInt("uid", -1), pid = b.getInt("pid", -1);
            long start = b.getLong("start", 0L);
            if (pkg == null || pkg.isEmpty() || start <= 0 || pid <= 0 || uid == Process.myUid()
                    || !Process.isApplicationUid(uid)
                    || !Process.myUserHandle().equals(UserHandle.getUserHandleForUid(uid))) return null;
            Target target = new Target(pkg, uid, pid, start);
            int flags = b.getInt("flags", ApplicationInfo.FLAG_SYSTEM);
            if (classify(target, RunningAppProcessInfo.IMPORTANCE_CACHED, flags,
                    b.getBoolean("single", false), keep, lockedPackages(), serviceUids())
                    != TaskState.ORDINARY_CACHED) return null;
            current = target;
            return current;
        }

        @Override public Set<String> lockedPackages() { return pins; }
        @Override public Set<Integer> serviceUids() { return services; }

        @Override public boolean trimIfStillOrdinaryCached(String pkg, int uid, int pid) {
            Target previous = current;
            current = null;
            if (previous == null || !previous.pkg.equals(pkg) || previous.uid != uid
                    || previous.pid != pid || pins.contains(pkg) || services.contains(uid)) return false;
            Set<String> keep = DialogModel.protectedPackages(app);
            if (keep == null || keep.contains(pkg) || keep.size() > 1024) return false;
            Bundle args = request(keep);
            args.putString("pkg", pkg);
            args.putInt("uid", uid);
            args.putInt("pid", pid);
            args.putLong("start", previous.start);
            Bundle result = call("trim", args);
            return result != null && result.getBoolean("trimmed", false);
        }
    }

    private Target find() {
        if (guard instanceof RecentsGuard) {
            return ((RecentsGuard) guard).select(DialogModel.protectedPackages(app));
        }
        ActivityManager manager = app.getSystemService(ActivityManager.class);
        if (manager == null || manager.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE)
            return null;
        List<RunningAppProcessInfo> running = manager.getRunningAppProcesses();
        if (running == null || running.isEmpty()) return null;
        Set<String> keep = DialogModel.protectedPackages(app);
        Set<String> locked = guard == null ? null : guard.lockedPackages();
        Set<Integer> services = guard == null ? null : guard.serviceUids();
        if (keep == null || locked == null || services == null) return null;
        Set<Integer> seen = new HashSet<>(), multiple = new HashSet<>();
        for (RunningAppProcessInfo p : running) {
            if (p == null) return null;
            if (!seen.add(p.uid)) multiple.add(p.uid);
        }
        PackageManager pm = app.getPackageManager();
        for (RunningAppProcessInfo p : running) {
            if (p.uid == Process.myUid() || !Process.isApplicationUid(p.uid)
                    || !Process.myUserHandle().equals(UserHandle.getUserHandleForUid(p.uid))
                    || multiple.contains(p.uid) || p.pkgList == null || p.pkgList.length != 1
                    || p.processName == null || !p.processName.equals(p.pkgList[0])
                    || p.importance != RunningAppProcessInfo.IMPORTANCE_CACHED
                    || p.importanceReasonCode != RunningAppProcessInfo.REASON_UNKNOWN
                    || p.importanceReasonPid != 0 || p.importanceReasonComponent != null) continue;
            Target row = new Target(p.processName, p.uid, p.pid);
            try {
                PackageInfo info = pm.getPackageInfo(row.pkg, 0);
                ApplicationInfo a = info.applicationInfo;
                if (a == null || !a.enabled || a.uid != row.uid || !row.pkg.equals(a.packageName)) continue;
                String[] owners = pm.getPackagesForUid(row.uid);
                boolean single = info.sharedUserId == null && owners != null && owners.length == 1
                        && row.pkg.equals(owners[0]);
                if (classify(row, p.importance, a.flags, single, keep, locked, services)
                        == TaskState.ORDINARY_CACHED) return row;
            } catch (PackageManager.NameNotFoundException ignored) {
                // Package is no longer installed or its identity is not visible to this caller.
            }
        }
        return null;
    }

    @Override public TaskState state() {
        selected = null;
        try { selected = find(); }
        catch (RuntimeException unavailable) { return TaskState.UNKNOWN; }
        return selected == null ? TaskState.UNKNOWN : TaskState.ORDINARY_CACHED;
    }

    @Override public boolean requestIfStillOrdinaryCached() {
        Target previous = selected;
        selected = null;
        if (previous == null || guard == null) return false;
        try {
            return previous.sameProcess(find())
                    && guard.trimIfStillOrdinaryCached(previous.pkg, previous.uid, previous.pid);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
