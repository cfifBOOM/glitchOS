package app.contouros.home;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure host-testable guard enforcing the GPT Supplement §4 action contract:
 * 1) Explicit cancellation/negation in the owner's utterance NEVER turns into a creation action.
 * 2) Ambiguous or conflicting multiple times in one utterance block auto-scheduling until clarified.
 * 3) Time-bearing tool calls must ground their time/quote in the actual owner utterance.
 */
final class ActionQuoteGuard {
    private static final String[] NEGATION_CUES = {
        "не ставь", "не заводи", "не включай", "не надо", "не нужно", "отбой",
        "передумал", "передумала", "шучу", "пошутил", "пошутила", "забудь",
        "отмени будильник", "отмени таймер", "убери будильник", "убери таймер"
    };

    private static final Pattern CLOCK_TIME = Pattern.compile("\\b([01]?\\d|2[0-3])[:.]([0-5]\\d)\\b");
    private static final Pattern HOUR_WORD = Pattern.compile("(?:^|[^а-яa-z0-9])в\\s+([01]?\\d|2[0-3])(?:\\s*(?:утра|вечера|ночи|дня|час))?(?![0-9])");
    private static final Pattern RANGE_AMBIG = Pattern.compile("(?:^|[^а-яa-z0-9])(?:или\\s+(?:в\\s+)?\\d|либо\\s+(?:в\\s+)?\\d|между\\s+\\d|с\\s+\\d{1,2}\\s+до\\s+\\d{1,2})");

    private ActionQuoteGuard() { }

    static boolean isCancellationOrNegation(String userText) {
        if (userText == null || userText.trim().isEmpty()) return false;
        String norm = userText.toLowerCase(Locale.ROOT).replace('ё', 'е');
        for (int i = 0; i < NEGATION_CUES.length; i++) {
            if (norm.contains(NEGATION_CUES[i])) return true;
        }
        return false;
    }

    static boolean hasAmbiguousMultipleTimes(String userText) {
        if (userText == null || userText.trim().isEmpty()) return false;
        String norm = userText.toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (RANGE_AMBIG.matcher(norm).find()) return true;
        int distinct = 0;
        String first = null;
        Matcher m1 = CLOCK_TIME.matcher(norm);
        while (m1.find()) {
            String tok = m1.group(0);
            if (first == null) { first = tok; distinct++; }
            else if (!first.equals(tok)) distinct++;
        }
        if (distinct >= 2) return true;
        Matcher m2 = HOUR_WORD.matcher(norm);
        while (m2.find()) {
            String tok = m2.group(1);
            if (first == null) { first = tok; distinct++; }
            else if (!first.equals(tok)) distinct++;
        }
        return distinct >= 2;
    }

    static boolean quoteGrounded(String userText, String verbatimQuote) {
        if (verbatimQuote == null || verbatimQuote.trim().isEmpty()) return true;
        if (userText == null || userText.trim().isEmpty()) return false;
        String u = userText.toLowerCase(Locale.ROOT).replace('ё', 'е');
        String q = verbatimQuote.toLowerCase(Locale.ROOT).replace('ё', 'е').trim();
        return u.contains(q);
    }

    /**
     * Validates whether a proposed scheduling/mutation tool call is safe to execute automatically.
     * Returns null if safe, or a polite clarification string if blocked.
     */
    static String checkToolProposal(String toolName, String userText, String verbatimQuote) {
        if (toolName == null) return null;
        boolean isScheduleCreate = "set_alarm".equals(toolName)
                || "set_timer".equals(toolName)
                || "set_reminder".equals(toolName)
                || "add_reminder".equals(toolName);
        if (isScheduleCreate) {
            if (isCancellationOrNegation(userText)) {
                return "Похоже, ты просил отменить или не ставить это — ничего не создавала. Уточни, если всё же нужно.";
            }
            if (hasAmbiguousMultipleTimes(userText)) {
                return "В сообщении несколько вариантов времени — на какое именно поставить?";
            }
        }
        if (!quoteGrounded(userText, verbatimQuote)) {
            return "Не нашла точного подтверждения времени в твоей фразе — уточни, пожалуйста, чтобы не ошибиться.";
        }
        return null;
    }
}
