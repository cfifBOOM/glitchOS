package app.contouros.home;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import java.io.IOException;
import java.util.Set;

/**
 * Built-in per-app split-tunnel VPN service for glitchOS.
 * Routes ONLY apps in SmartVpnManager.allowedApps (when per-app mode is active) through
 * the configured SOCKS5 or HTTP-CONNECT upstream proxy via native libglitchos_vpn_jni.
 * Note: Android ConnectivityService binds active VpnService instances at foreground priority
 * automatically, so no startForeground() call is needed (clean on targetSdkVersion 35).
 */
public final class GlitchVpnService extends VpnService {
    static final String ACTION_START = "app.contouros.home.VPN_START";
    static final String ACTION_STOP = "app.contouros.home.VPN_STOP";
    static final String ACTION_RELOAD = "app.contouros.home.VPN_RELOAD";

    private static volatile boolean nativeLoaded;
    private static volatile boolean running;
    private static final Object LOCK = new Object();

    private ParcelFileDescriptor tunInterface;
    private Thread relayThread;

    static {
        try {
            System.loadLibrary("glitchos_vpn_jni");
            nativeLoaded = true;
        } catch (UnsatisfiedLinkError e) {
            nativeLoaded = false;
        }
    }

    static boolean isRunning() { return running; }

    /** Called back from native libglitchos_vpn_jni for every upstream proxy socket. */
    public boolean protectSocket(int fd) {
        return protect(fd);
    }

    private native int nativeStartTunnel(int tunFd, String proxyHost, int proxyPort,
            boolean isHttp, String username, String password);
    private native void nativeStopTunnel();

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopTunnel();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_RELOAD.equals(action) || ACTION_START.equals(action)) {
            startOrReloadTunnel();
        }
        return START_STICKY;
    }

    @Override public void onRevoke() {
        SmartVpnManager.prefs(this).edit().putBoolean("vpn_enabled", false).apply();
        stopTunnel();
        stopSelf();
        super.onRevoke();
    }

    @Override public void onDestroy() {
        stopTunnel();
        super.onDestroy();
    }

    private void startOrReloadTunnel() {
        stopTunnel();
        final VpnPolicy.Profile prof = SmartVpnManager.activeProfile(this);
        if (prof == null || !prof.isValid()) {
            SmartVpnManager.prefs(this).edit().putBoolean("vpn_enabled", false).apply();
            stopSelf();
            return;
        }
        if (VpnService.prepare(this) != null) {
            SmartVpnManager.prefs(this).edit().putBoolean("vpn_enabled", false).apply();
            stopSelf();
            return;
        }

        Builder builder = new Builder();
        builder.setSession("MintGlitchØS VPN · " + prof.name);
        builder.setMtu(1400);
        builder.addAddress("10.111.222.1", 30);
        builder.addDnsServer("10.111.222.2");
        builder.addRoute("0.0.0.0", 0);

        boolean perApp = SmartVpnManager.isPerAppOnly(this);
        Set<String> allowed = SmartVpnManager.allowedApps(this);
        int addedCount = 0;
        if (perApp && !allowed.isEmpty()) {
            for (String pkg : allowed) {
                if (getPackageName().equals(pkg)) continue;
                try {
                    builder.addAllowedApplication(pkg);
                    addedCount++;
                } catch (PackageManager.NameNotFoundException ignored) { }
            }
        }
        if (!perApp || addedCount == 0) {
            try {
                builder.addDisallowedApplication(getPackageName());
            } catch (PackageManager.NameNotFoundException ignored) { }
        }

        final ParcelFileDescriptor pfd;
        try {
            pfd = builder.establish();
        } catch (RuntimeException e) {
            stopSelf();
            return;
        }
        if (pfd == null) {
            stopSelf();
            return;
        }

        synchronized (LOCK) {
            tunInterface = pfd;
            running = true;
        }

        final boolean isHttp = VpnPolicy.PROTO_HTTP.equals(prof.protocol);
        relayThread = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    if (nativeLoaded) {
                        nativeStartTunnel(pfd.getFd(), prof.host, prof.port, isHttp,
                                prof.username, prof.password);
                    }
                } finally {
                    synchronized (LOCK) {
                        running = false;
                    }
                }
            }
        }, "GlitchVpnRelay");
        relayThread.start();
    }

    private void stopTunnel() {
        Thread t;
        ParcelFileDescriptor pfd;
        synchronized (LOCK) {
            running = false;
            t = relayThread;
            relayThread = null;
            pfd = tunInterface;
            tunInterface = null;
        }
        if (nativeLoaded) {
            try { nativeStopTunnel(); } catch (Throwable ignored) { }
        }
        if (pfd != null) {
            try { pfd.close(); } catch (IOException ignored) { }
        }
        if (t != null && t != Thread.currentThread()) {
            try { t.join(600L); } catch (InterruptedException ignored) { }
        }
    }
}
