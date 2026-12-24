package app.contouros.home;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only an entire, literal user utterance may request a manual Android mode change. */
final class DndCommand {
    enum Action { NONE, STATUS, ON, OFF }
    private static final String MODE = "(?:режим(?:а)? )?(?:не беспокоить|«не беспокоить»|\"не беспокоить\"|dnd|днд)";
    private static final Pattern ON = Pattern.compile(
            "(?:включи|активируй|поставь) " + MODE
            + "(?: на ([1-9][0-9]{0,3}) (минут[уы]?|мин|час|часа|часов)| до ([01]?[0-9]|2[0-3]):([0-5][0-9]))?[.!]?");
    private static final Pattern OFF = Pattern.compile("(?:выключи|отключи|сними) " + MODE + "[.!]?");
    private static final Pattern STATUS = Pattern.compile(
            "(?:(?:статус|состояние|включен(?: ли)?|выключен(?: ли)?|работает(?: ли)?|активен(?: ли)?) (?:сейчас )?"
            + MODE + "|" + MODE + "(?: сейчас)?(?: включен| выключен| активен| работает))[?.!]?");
    static final DndCommand NONE = new DndCommand(Action.NONE, 0, -1);
    final Action action;
    final int minutes;
    final int untilMinute;

    private DndCommand(Action action, int minutes, int untilMinute) {
        this.action = action;
        this.minutes = minutes;
        this.untilMinute = untilMinute;
    }

    static DndCommand focus() { return new DndCommand(Action.ON, 30, -1); }

    static DndCommand parse(String input) {
        if (input == null || input.length() > 160 || input.matches("(?s).*[\\r\\n\\u2028\\u2029].*")) return NONE;
        String s = input.strip().toLowerCase(Locale.ROOT).replace('ё', 'е')
                .replaceAll("[ \\t\\u00a0]+", " ").replaceFirst("^мята,? ", "")
                .replaceFirst("^пожалуйста,? ", "").replaceFirst(",? пожалуйста(?=[.!]?$)", "");
        if (STATUS.matcher(s).matches()) return new DndCommand(Action.STATUS, 0, -1);
        if (OFF.matcher(s).matches()) return new DndCommand(Action.OFF, 0, -1);
        Matcher m = ON.matcher(s);
        if (!m.matches()) return NONE;
        int duration = m.group(1) == null ? 0 : Integer.parseInt(m.group(1))
                * (m.group(2).startsWith("час") ? 60 : 1);
        int until = m.group(3) == null ? -1 : Integer.parseInt(m.group(3)) * 60 + Integer.parseInt(m.group(4));
        return duration > 1440 ? NONE : new DndCommand(Action.ON, duration, until);
    }

    static boolean mentionsMode(String text) {
        return text != null && text.toLowerCase(Locale.ROOT).matches("(?s).*(?:не\\s+беспокоить|\\bdnd\\b|\\bднд\\b).*");
    }
}
