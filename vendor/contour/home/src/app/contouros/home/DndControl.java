package app.contouros.home;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;

/** Only the foreground composer and the focus widget can ask Settings for a change. */
final class DndControl {
    static final int REQUEST = 4182;
    private static final String TARGET = "com.android.settings.notification.modes.MintDndActivity";
    private DndControl() {}

    static String status(Context context) {
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null) {
                switch (nm.getCurrentInterruptionFilter()) {
                    case NotificationManager.INTERRUPTION_FILTER_ALL: return "«Не беспокоить» выключен.";
                    case NotificationManager.INTERRUPTION_FILTER_PRIORITY: return "«Не беспокоить» включён.";
                    case NotificationManager.INTERRUPTION_FILTER_ALARMS: return "«Не беспокоить» включён. Разрешены только будильники.";
                    case NotificationManager.INTERRUPTION_FILTER_NONE: return "«Не беспокоить» включён. Действует полная тишина.";
                    default: break;
                }
            }
        } catch (RuntimeException ignored) { }
        return "Не удалось проверить режим «Не беспокоить» в Android.";
    }

    static boolean start(Activity owner, DndCommand cmd) {
        if (cmd.action != DndCommand.Action.ON && cmd.action != DndCommand.Action.OFF) return false;
        try {
            Intent intent = new Intent().setClassName("com.android.settings", TARGET)
                    .putExtra("operation", cmd.action.name()).putExtra("minutes", cmd.minutes)
                    .putExtra("untilMinute", cmd.untilMinute);
            owner.startActivityForResult(intent, REQUEST);
            return true;
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    static String result(Context context, int resultCode, Intent data) {
        String current = status(context);
        if (data == null || resultCode != Activity.RESULT_OK) {
            return "Изменение не подтверждено. " + current;
        }
        String outcome = data.getStringExtra("outcome");
        if ("another".equals(outcome)) return "Продолжает действовать другое правило Android. " + current;
        if ("custom".equals(outcome)) return "Старое правило Мяты требует ручной проверки. Проверь его в настройках режимов Android. " + current;
        if ("existing".equals(outcome)) return "Сохранила текущий срок действия режима. " + current;
        if ("duration".equals(outcome)) return "Укажи срок, например «Включи ДНД на 30 минут». " + current;
        if ("expired".equals(outcome)) return "Это время уже наступило. Укажи другое. " + current;
        if ("done".equals(outcome)) return current;
        return "Не удалось подтвердить изменение. " + current;
    }
}
