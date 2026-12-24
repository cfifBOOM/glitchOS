package app.contouros.home;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.PowerManager;

/** Exercises the receiver entry points using isolated preferences and no live system services. */
final class CareConsentChecks extends ContextWrapper {
    private int alarmRequests;
    private int notificationRequests;

    private CareConsentChecks(Context scratch) { super(scratch); }

    @Override public SharedPreferences getSharedPreferences(String name, int mode) {
        return super.getSharedPreferences("care_consent_test_" + name, mode);
    }

    @Override public String getSystemServiceName(Class<?> type) { return type.getName(); }

    @Override public Object getSystemService(String name) {
        if (PowerManager.class.getName().equals(name)) throw new ForegroundReached();
        if (AlarmManager.class.getName().equals(name)) alarmRequests++;
        if (NotificationManager.class.getName().equals(name)) notificationRequests++;
        return null;
    }

    private static final class ForegroundReached extends RuntimeException { }

    private boolean entersForegroundCare() {
        try {
            CareReceiver.evaluateForeground(this, 10, false);
            return false;
        } catch (ForegroundReached expected) {
            return true;
        }
    }

    static void run(Context scratch) {
        CareConsentChecks c = new CareConsentChecks(scratch);
        CareReceiver receiver = new CareReceiver();
        SharedPreferences presence = c.getSharedPreferences(QuietTile.PREFERENCES, MODE_PRIVATE);
        SharedPreferences care = CareReceiver.prefs(c);
        presence.edit().clear().commit();
        care.edit().clear().commit();
        try {
            for (PresenceMode mode : PresenceMode.values()) {
                presence.edit().putString(AssistantPresence.KEY, mode.name()).apply();
                boolean automatic = mode == PresenceMode.HERE;
                require(c.entersForegroundCare() == automatic, "foreground care in " + mode);

                c.alarmRequests = 0;
                receiver.onReceive(c, new Intent(CareReceiver.ACTION_CARE_TICK));
                // The tick always reschedules itself. Only active care consults the next alarm.
                require(c.alarmRequests == (automatic ? 2 : 1), "background care in " + mode);

                // A cached hint without an origin comes from an older installation.
                care.edit().putString(CareReceiver.KEY_HINT, "cached")
                        .putLong(CareReceiver.KEY_HINT_AT, System.currentTimeMillis()).apply();
                require("cached".equals(CareReceiver.consumeDialogHint(c)) == automatic,
                        "cached hint in " + mode);
                c.notificationRequests = 0;
                receiver.onReceive(c, new Intent(CareReceiver.ACTION_REMINDER).putExtra("text", "test"));
                require(c.notificationRequests == 1 && "Напоминаю: test".equals(CareReceiver.consumeDialogHint(c)),
                        "scheduled reminder in " + mode);
                // An old alarm can still arrive after an in-place update. Never mutate Android DND.
                receiver.onReceive(c, new Intent("app.contouros.home.ACTION_DND_OFF"));
                require(c.notificationRequests == 1, "stale DND timer touched notifications in " + mode);
            }
            presence.edit().putString(AssistantPresence.KEY, PresenceMode.HERE.name()).apply();
            CareReceiver.setEnabled(c, false);
            require(!c.entersForegroundCare(), "disabled care");
            c.alarmRequests = 0;
            receiver.onReceive(c, new Intent(CareReceiver.ACTION_CARE_TICK));
            require(c.alarmRequests == 1, "disabled background care");
        } finally {
            presence.edit().clear().commit();
            care.edit().clear().commit();
        }
    }

    private static void require(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
