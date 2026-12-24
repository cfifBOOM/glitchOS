package app.contouros.home;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A suggestion for owner review. Never retains notification text or schedules an alarm. */
final class MeetingPlan {
    final long eventMs;
    final String issue;
    final boolean cancelled;

    private MeetingPlan(long eventMs, String issue, boolean cancelled) {
        this.eventMs = eventMs;
        this.issue = issue;
        this.cancelled = cancelled;
    }

    private static MeetingPlan check(String question) {
        return new MeetingPlan(0L, question, false);
    }

    private static Pattern words(String pattern) {
        return Pattern.compile("(?<![\\p{L}\\p{N}_])(?:" + pattern + ")(?![\\p{L}\\p{N}_])");
    }

    private static final Pattern ALARM = words("будильник[а-я]*|разбуди[а-я]*|буди(?:те)? меня|таймер[а-я]*");
    private static final Pattern MEETING = words(
            "встреч[аеиуы]|встречаемся|встретимся|встретиться|увидимся|пересечемся|договорились"
            + "|жд(?:у|ем) (?:тебя|вас)|(?:приходи|приезжай|подходи|подъезжай|заходи|зайди)(?:те)?"
            + "|созвон(?:имся|иться|а|у)?|собеседовани[ея]|совещани[ея]|консультаци[яию]"
            + "|прием(?:а|у)?|к врачу|заняти[ея]|планерк[аеиу]|записан[аы]?"
            + "|запись (?:подтвержден[а-я]*|отмен[а-я]*|перенес[а-я]*|на|к)");
    private static final Pattern CANCEL = words(
            "отмена|отмен(?:ен[аыо]?|или|яю|яем|яется|яются)|отбой|не состоится|не будет"
            + "|не встретимся|не встречаемся|не приду|не приходи(?:те)?|не приезжай(?:те)?");
    private static final Pattern CHANGE = words("перенос[а-я]*|перенес[а-я]*|переношу|сдви[а-я]*|изменен[а-я]*");
    private static final Pattern MAYBE = words(
            "возможно|наверное|может|если|примерно|около|предварительн[а-я]*|либо|или|отмен[а-я]*"
            + "|через|вчера|после|раньше|позже|не смогу|не получится|вместо|вечера|ночи"
            + "|понедельник[а-я]*|вторник[а-я]*|сред[ау]|четверг[а-я]*|пятниц[ау]|суббот[ау]|воскресенье");
    private static final Pattern ZONE = Pattern.compile(
            "мск|моск[а-я]+ врем|часов[а-я]* пояс|по (?:москве|мск|времени|местному|[а-я]+ времени)"
            + "|utc|gmt|msk|[a-z]+/[a-z_]+|(?<![a-z])(?:[ecmp][ds]t|[ce]et|cest|eest)(?![a-z])"
            + "|[0-9]{1,2}[:.][0-9]{2} *[+−-] *[0-9]|[0-9]{2}:[0-9]{2}z");
    private static final List<String> MONTHS = Arrays.asList(
            "января февраля марта апреля мая июня июля августа сентября октября ноября декабря".split(" "));
    private static final Pattern WHEN = Pattern.compile(
            "(?<![\\p{L}\\p{N}_:./])(?:сегодня|завтра|послезавтра|[0-9]{4}-[0-9]{2}-[0-9]{2}"
            + "|[0-9]{1,2} (?:" + String.join("|", MONTHS) + ")(?: [0-9]{4})?"
            + "|[0-9]{1,2}[:./-][0-9]{1,2}(?:[./-][0-9]{2,4})?)(?![\\p{L}\\p{N}_:]|[./][0-9])");
    private static final Pattern CLOCK_PREFIX = Pattern.compile("(?:^| )(?:в|к|ровно|начало|время):? $");

    static MeetingPlan parse(String text, long postedMs, long nowMs, ZoneId zone) {
        if (text == null || text.isEmpty() || text.length() > 4096) return null;
        String s = text.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[\\s\\p{Z}]+", " ").trim();
        if (ALARM.matcher(s).find() || !MEETING.matcher(s).find()) return null;

        if (CHANGE.matcher(s).find()) return check("Похоже на перенос. Когда встреча теперь?");
        if (s.contains("?") || s.contains("не отмен") || s.contains("не будет ли") || s.contains("если ") || s.contains("без отмен"))
            return check("Встречу точно подтвердили?");
        if (CANCEL.matcher(s).find()) return new MeetingPlan(0L, "Похоже, встречу отменили. Проверь.", true);
        if (ZONE.matcher(s).find()) return check("Во сколько встреча по времени телефона?");
        if (MAYBE.matcher(s).find() || s.matches(".*(?:^| )до [0-9].*")) return check("Уточни дату и время встречи.");
        if (zone == null || postedMs <= 0L || nowMs < postedMs) return check("Проверь время уведомления.");

        try {
            LocalDate posted = Instant.ofEpochMilli(postedMs).atZone(zone).toLocalDate();
            LocalDate date = null;
            LocalTime time = null;
            Matcher match = WHEN.matcher(s);
            while (match.find()) {
                String token = match.group();
                String[] parts = token.split("[:./ -]");
                if (parts.length == 1) {
                    if (date != null) return check("На какой день договорились?");
                    date = posted.plusDays(token.equals("сегодня") ? 0 : token.equals("завтра") ? 1 : 2);
                    continue;
                }

                int first = Integer.parseInt(parts[0]);
                int monthIndex = MONTHS.indexOf(parts[1]);
                int second = monthIndex >= 0 ? monthIndex + 1 : Integer.parseInt(parts[1]);
                // A bare 15.03 is a date. Only a clear clock cue or impossible month makes it a time.
                boolean dottedTime = token.contains(".") && parts.length == 2
                        && (second > 12 || second == 0 || CLOCK_PREFIX.matcher(s.substring(0, match.start())).find());
                if (token.contains(":") || dottedTime) {
                    if (time != null || parts.length != 2 || parts[1].length() != 2)
                        return check("Во сколько точно встреча?");
                    time = LocalTime.of(first, second);
                } else {
                    if (date != null) return check("На какой день договорились?");
                    if (parts[0].length() == 4) {
                        date = LocalDate.parse(token);
                    } else {
                        if (parts.length == 3 && parts[2].length() != 4) return check("Уточни год встречи.");
                        int year = parts.length == 3 ? Integer.parseInt(parts[2]) : posted.getYear();
                        // A December notification about January crosses New Year. Never roll a stale
                        // date into next year just because the proposal was opened late.
                        if (parts.length == 2 && posted.getMonthValue() == 12 && second == 1) year++;
                        date = LocalDate.of(year, second, first);
                    }
                }
            }

            if (date == null) return check("На какой день договорились?");
            if (time == null) return check("Во сколько точно встреча?");
            LocalDateTime local = date.atTime(time);
            if (zone.getRules().getValidOffsets(local).size() != 1)
                return check("В этот день переводят часы. Уточни время.");
            long event = local.atZone(zone).toInstant().toEpochMilli();
            if (event <= nowMs) return check("Это время уже прошло. Встреча ещё актуальна?");
            return new MeetingPlan(event, "", false);
        } catch (DateTimeException | ArithmeticException e) {
            return check("Проверь дату и время встречи.");
        }
    }

    /** Durations are elapsed minutes, even across a clock change. Returns wake-up, then departure. */
    static long[] times(long eventMs, int readyMinutes, int travelMinutes, int reserveMinutes) {
        if (eventMs <= 0L || readyMinutes < 0 || readyMinutes > 480 || travelMinutes < 0 || travelMinutes > 480
                || reserveMinutes < 0 || reserveMinutes > 480) throw new IllegalArgumentException("Invalid plan");
        long departure = eventMs - (travelMinutes + reserveMinutes) * 60_000L;
        long wake = departure - readyMinutes * 60_000L;
        if (wake <= 0L) throw new IllegalArgumentException("Invalid wake-up time");
        return new long[]{wake, departure};
    }
}
