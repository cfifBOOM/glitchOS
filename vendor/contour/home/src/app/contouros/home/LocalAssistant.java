package app.contouros.home;

import android.content.Context;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.provider.Settings;

/** Typed, local executor. Screen content and model text never reach this entry point automatically. */
final class LocalAssistant {
    // null means the user entered free text while the assistant is present.
    static String reply(Context c, String input, OfflineCommand command) {
        android.content.SharedPreferences state = c.getSharedPreferences("assistant_command", Context.MODE_PRIVATE);
        long pending = state.getLong("awaiting_time", 0);
        long age = System.currentTimeMillis() - pending;
        if (command.kind == OfflineCommand.Kind.UNKNOWN && pending > 0 && age >= 0 && age < 120000) command = OfflineCommand.timeReply(input);
        if (command.kind != OfflineCommand.Kind.NEED_TIME) state.edit().remove("awaiting_time").apply();
        if (ConversationRules.discussion(input)) {
            switch(command.kind) {
                case AT: case DELAY: case NEED_TIME: case CANCEL:
                    state.edit().remove("awaiting_time").apply();
                    return "Будильники не меняла. Если нужно действие, напиши отдельную команду.";
                case YES: case GLITCH_ON: case GLITCH_OFF: case RETURN: case LEAVE: case NEW_DIALOG:
                    return "Ничего не меняла. Скажи прямо, если хочешь, чтобы я это сделала.";
                default: break;
            }
        }
        switch (command.kind) {
            case DELAY: case AT: return SystemAlarms.set(c, command);
            case NEED_TIME:
                state.edit().putLong("awaiting_time", System.currentTimeMillis()).apply();
                return "На какое время? Напиши, например, «через пять минут» или «на 7:30». Могу поставить в пределах суток.";
            case NEW_DIALOG: return "Начнём новый разговор. О чём поговорим?";
            case CANCEL: return SystemAlarms.dismiss(c);
            case SHOW: return SystemAlarms.show(c);
            case STATUS: return SystemAlarms.next(c);
            case LEAVE:
                if (AssistantPresence.read(c) == PresenceMode.ALONE) return "Хорошо. Побуду в углу.";
                AssistantPresence.set(c, PresenceMode.ASKING);
                return AssistantPresence.PERMISSION_QUESTION;
            case RETURN:
                c.getSharedPreferences(QuietTile.PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(QuietTile.QUIET, false).apply();
                AssistantPresence.set(c, PresenceMode.HERE);
                return "Я здесь.";
            case YES: case NO:
                return answer(c, command.kind == OfflineCommand.Kind.YES);
            case SOUND:
                return AssistantPresence.soundAllowed(c)
                        ? "Сейчас звук разрешён. Чтобы я отвечала без звука, включи на телефоне беззвучный режим или вибрацию."
                        : "Сейчас я отвечаю без звука. Звонок будильника зависит от громкости будильников.";
            case STOP: return stop(c);
            case GLITCH_QUERY:
                return "Это безобидная визуальная постановка интерфейса. Система в порядке, данные целы. Если мешает — напиши «без гличей» или «стоп».";
            case GLITCH_OFF:
                AssistantPresence.setGlitchesEnabled(c, false);
                SystemGlitchService.sync(c);
                return "Хорошо, убрала гличи. Если передумаешь — напиши «включи гличи».";
            case GLITCH_ON:
                AssistantPresence.setGlitchesEnabled(c, true);
                c.getSharedPreferences(QuietTile.PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(QuietTile.QUIET, false).apply();
                SystemGlitchService.sync(c);
                return "Вернула лёгкие гличи. Как и раньше — ничего не ломают, и всегда можно отключить.";
            case GREETING: return "Привет. Я здесь.";
            case THANKS: return "Пожалуйста. Если понадоблюсь — я рядом.";
            default:
                PresenceMode mode = AssistantPresence.read(c);
                if (mode == PresenceMode.ASKING) return AssistantPresence.PERMISSION_QUESTION;
                if (mode == PresenceMode.BATTERY_OFFER) return AssistantPresence.BATTERY_QUESTION;
                if (mode.isAway()) return "Я пока в углу. Позови меня словом «вернись».";
                if (!OfflineCommand.needsDeviceReply(input)) return null;
                return "Этот запрос я пока не умею выполнять. Сейчас можно написать: «поставь будильник через минуту», «поставь будильник на 7:30», «отмени будильник» или «стоп».";
        }
    }
    private static String answer(Context c, boolean yes) {
        PresenceMode mode = AssistantPresence.read(c);
        if (mode == PresenceMode.ASKING) {
            AssistantPresence.set(c, yes ? PresenceMode.WAIT_FOR_CHARGE : PresenceMode.ALONE);
            if (yes) AssistantPresence.observe(c);
            return yes ? "Договорились. Если замечу низкий заряд, предложу помощь." : "Хорошо. Позови, когда захочешь.";
        }
        if (mode == PresenceMode.BATTERY_OFFER) {
            if (AssistantPresence.observe(c) != mode) return "Эта подсказка уже не нужна.";
            AssistantPresence.set(c, PresenceMode.WAIT_FOR_CHARGE);
            if (!yes) return "Хорошо.";
            try {
                c.startActivity(new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS));
                return "Открыла настройки энергосбережения.";
            } catch (ActivityNotFoundException | SecurityException e) {
                return "Энергосбережение можно включить в разделе «Батарея» системных настроек.";
            }
        }
        return "Уточни, пожалуйста, что ты имеешь в виду.";
    }

    static String stop(Context c) {
        PresenceMode mode = AssistantPresence.read(c);
        c.getSharedPreferences(QuietTile.PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(QuietTile.QUIET, true).apply();
        AssistantPresence.set(c, mode == PresenceMode.HERE ? PresenceMode.HERE : PresenceMode.ALONE);
        return "Остановилась.";
    }
}
