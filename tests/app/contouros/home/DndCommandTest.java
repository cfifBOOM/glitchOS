package app.contouros.home;

import java.nio.file.Files;
import java.nio.file.Paths;

public final class DndCommandTest {
    private static void check(String text, String action, int minutes, int until) {
        DndCommand result = DndCommand.parse(text);
        if (!result.action.name().equals(action) || result.minutes != minutes || result.untilMinute != until) {
            throw new AssertionError(text + " -> " + result.action + "/" + result.minutes + "/" + result.untilMinute);
        }
    }

    public static void main(String[] args) throws Exception {
        int count = 0;
        for (String line : Files.readAllLines(Paths.get(args[0]))) {
            String[] parts = line.split("\t", 3);
            check(parts[2], parts[0], Integer.parseInt(parts[1]), -1);
            count++;
        }
        check("Включи «Не беспокоить» до 7:30", "ON", 0, 450);
        check("Мята, включи DND до 00:00!", "ON", 0, 0);
        check("включи днд на 2 часа", "ON", 120, -1);
        check("включи днд на 1441 минуту", "NONE", 0, -1);
        check("включи\nднд", "NONE", 0, -1);
        check("не включай днд до 7:30", "NONE", 0, -1);
        check("включи днд до 7:30?", "NONE", 0, -1);
        check(null, "NONE", 0, -1);
        check("включи днд на 2 часа, хотя нет", "NONE", 0, -1);
        check("включен ли сейчас режим не беспокоить?", "STATUS", 0, -1);
        if (count < 66) throw new AssertionError("Missing acceptance cases");
        System.out.println("PASS: " + (count + 10) + " DND command cases");
    }
}
