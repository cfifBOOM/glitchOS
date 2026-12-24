package app.contouros.home;

import java.util.Locale;

/** Recognizes literal navigation requests in the composer, not model output or console input. */
final class AssistantShortcuts {
    enum Screen { NONE, GAMES, CONSOLE }
    private AssistantShortcuts() {}

    static Screen parse(String input) {
        if (input == null || input.length() > 64
                || input.indexOf('\n') >= 0 || input.indexOf('\r') >= 0) return Screen.NONE;
        String text = input.strip().toLowerCase(Locale.ROOT).replaceAll("[ \\t\\u00a0]+", " ");
        if (text.startsWith("мята,")) text = text.substring(5).strip();
        if (text.endsWith(".") || text.endsWith("!")) text = text.substring(0, text.length() - 1).strip();
        switch (text) {
            case "игра": case "игры": case "открой игру": case "открой игры":
            case "покажи игры": case "запусти игру":
                return Screen.GAMES;
            case "консоль": case "открой консоль": case "покажи консоль": case "запусти консоль":
                return Screen.CONSOLE;
            default:
                return Screen.NONE;
        }
    }
}
