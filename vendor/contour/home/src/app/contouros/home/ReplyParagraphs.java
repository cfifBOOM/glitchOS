package app.contouros.home;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shows clean completed paragraphs while streaming; avoids word-by-word visual jitter. */
final class ReplyParagraphs {
    private static final Pattern BREAK = Pattern.compile("(?:\r?\n[\t ]*\r?\n|(?<=[.!?…»)\"'])\r?\n)");

    private ReplyParagraphs() { }

    static String completed(CharSequence text) {
        if (text == null || text.length() == 0) return "";
        Matcher separators = BREAK.matcher(text);
        int end = 0;
        while (separators.find()) end = separators.start();
        return end == 0 ? "" : text.subSequence(0, end).toString().trim();
    }
}
