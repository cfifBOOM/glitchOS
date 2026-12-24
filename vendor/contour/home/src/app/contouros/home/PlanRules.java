package app.contouros.home;

import java.text.Normalizer;
import java.time.ZoneId;
import java.util.Locale;
import java.util.regex.Pattern;

/** Only an unambiguous match against an owner-supplied place can use their saved trip. */
final class PlanRules {
    private static String normalize(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFKC).replace('ё', 'е')
                .toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[\\s\\p{Z}]+", " ").trim();
    }
    static boolean matches(String text, String place) {
        if (place == null || text == null) return false;
        String p = normalize(place);
        if (p.length() < 5 || !p.matches(".*\\p{L}.*")) return false;
        String normalized = normalize(text);
        // Only a complete place at the end of the notice (or before an explicit time).
        // A suffix such as 12-Б, 12/1 or «корпус 2» can refer to a different entrance or address.
        java.util.regex.Matcher m = Pattern.compile("(?<![\\p{L}\\p{N}_])" + Pattern.quote(p)
                + "(?![\\p{L}\\p{N}_])").matcher(normalized);
        if (!m.find()) return false;
        String suffix = normalized.substring(m.end()).trim();
        return suffix.matches("[.!]?[»\"]?\\.?|[, ]*в [0-9]{1,2}:[0-9]{2}[.!]?");
    }

    private static final Pattern CONFIRMED = Pattern.compile("(?<![\\p{L}\\p{N}_])(?:встречаемся|встретимся|договорились|"
            + "встреча состоится|встреча подтверждена|совещание состоится|вы записаны|"
            + "подтверждаю встречу|запись подтверждена|ждем вас|напоминаем о записи)(?![\\p{L}\\p{N}_])");
    private static final Pattern UNSURE = Pattern.compile("[?…]|\\.\\.\\.|https?://|(?<![\\p{L}\\p{N}_])(?:не|нет|без|"
            + "онлайн|удаленно|отмен\\p{L}*|перен\\p{L}*|пример|цитата|переслан\\p{L}*|"
            + "вроде|вероятно|пока|тест\\p{L}*|другой|другому|поменял\\p{L}*|вместо|"
            + "можем|смогу|адрес измен\\p{L}*|ссылка|созвон\\p{L}*|верно|уточни\\p{L}*)(?![\\p{L}\\p{N}_])");

    static boolean sameThread(String pkg, String chat, String otherPkg, String otherChat) {
        return pkg.equals(otherPkg) && (chat.isEmpty() || otherChat.isEmpty() || chat.equals(otherChat));
    }

    static boolean actionable(String title, String body, String place, long posted, long configured,
            long now, ZoneId zone) {
        if (title == null || body == null || posted <= configured || configured <= 0L
                || now < posted || now - posted > 5L * 60000L || !matches(body, place)) return false;
        String text = normalize(title + " " + body);
        if (UNSURE.matcher(text).find() || !CONFIRMED.matcher(normalize(body)).find()) return false;
        MeetingPlan m = MeetingPlan.parse(body, posted, now, zone);
        if (m == null || m.cancelled || !m.issue.isEmpty() || m.eventMs <= now
                || m.eventMs - now > 24L * 3600000L) return false;
        // A date or time in the subject may contradict the excerpt.
        MeetingPlan all = MeetingPlan.parse(text, posted, now, zone);
        return all != null && all.issue.isEmpty() && all.eventMs == m.eventMs;
    }
}
