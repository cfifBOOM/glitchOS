package app.contouros.home;

import java.time.LocalDateTime;
import java.time.ZoneId;

/** Host-only fixtures. No notifications, Android context or device clock. */
public final class MeetingPlanTest {
    private static final ZoneId MSK = ZoneId.of("Europe/Moscow");
    private static final long RECEIVED = instant("2026-12-18T08:00");
    private static int cases;

    private static long instant(String text) {
        return LocalDateTime.parse(text).atZone(MSK).toInstant().toEpochMilli();
    }

    private static void expect(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        cases++;
    }

    private static void valid(String text, String expected) {
        MeetingPlan p = MeetingPlan.parse(text, RECEIVED, RECEIVED, MSK);
        expect(p != null && !p.cancelled && p.issue.isEmpty() && p.eventMs == instant(expected),
                text + " => " + (p == null ? "null" : p.issue + " " + p.eventMs));
    }

    private static void check(MeetingPlan p, boolean cancelled, String label) {
        expect(p != null && p.cancelled == cancelled && !p.issue.trim().isEmpty() && p.eventMs == 0L, label);
    }

    private static void invalid(long event, int ready, int travel, int reserve) {
        try {
            MeetingPlan.times(event, ready, travel, reserve);
            throw new AssertionError("Invalid duration accepted");
        } catch (IllegalArgumentException expected) {
            cases++;
        }
    }

    public static void main(String[] args) {
        valid("ВСТРЕЧАЕМСЯ сегодня в 9:05!", "2026-12-18T09:05");
        valid("Завтра в 15.03 увидимся.", "2026-12-19T15:03");
        valid("Жду тебя послезавтра к 00:01", "2026-12-20T00:01");
        valid("Запись подтверждена\n19.12.2026 в 10.00", "2026-12-19T10:00");
        valid("Вы записаны на приём 19.12 в 9:10", "2026-12-19T09:10");
        valid("Встреча 19 декабря 2026 года, 18:30", "2026-12-19T18:30");
        valid("Консультация 3 января в 12:05", "2027-01-03T12:05");
        valid("Записаны на прием 02.01 в 15.45", "2027-01-02T15:45");
        valid("Совещание 2027-03-15 в 08:15", "2027-03-15T08:15");
        valid("Договорились на 15.03.2027 в 10.15", "2027-03-15T10:15");
        valid("Встреча 29/02/2028 в 23:59", "2028-02-29T23:59");
        valid("Встреча 5 мая 2027 в 15.03", "2027-05-05T15:03");

        long night = instant("2026-12-31T23:59");
        long after = instant("2027-01-01T00:01");
        MeetingPlan p = MeetingPlan.parse("Увидимся завтра в 09:00", night, after, MSK);
        expect(p != null && p.eventMs == instant("2027-01-01T09:00") && p.issue.isEmpty(), "Posted day, not read day");
        check(MeetingPlan.parse("Увидимся сегодня в 23:59", night, after, MSK), false, "No rolling stale event");
        long feb = instant("2027-02-01T08:00");
        p = MeetingPlan.parse("Встреча 15.03 в 09.30", feb, feb, MSK);
        expect(p != null && p.eventMs == instant("2027-03-15T09:30") && p.issue.isEmpty(), "Bare 15.03 is a date");

        for (String text : new String[]{null, "", "Завтра в 10:00 будет снег", "Послезавтра в 7:00",
                "Поставь будильник завтра на 09:00 для встречи", "Разбуди меня завтра в 07:30, встреча",
                "Будильник на встречу 20.12 в 7:30", "Оплата 15.03, срок до 20:45"})
            expect(MeetingPlan.parse(text, RECEIVED, RECEIVED, MSK) == null, "Ignored: " + text);

        for (String text : new String[]{"Встреча отменена", "Отмена встречи завтра в 11:30",
                "Встречу отменили", "Совещание не состоится", "Запись отменена"})
            check(MeetingPlan.parse(text, RECEIVED, RECEIVED, MSK), true, text);

        for (String text : new String[]{"Встреча 15.03", "Встреча завтра 15.03", "Консультация в 10:00",
                "Запись подтверждена на завтра", "Встреча сегодня в 08:00", "Встреча сегодня в 07:00",
                "Встреча завтра в 24:00", "Встреча завтра в 12:60", "Встреча завтра в 7:5",
                "Встреча завтра в 15:10:30", "Встреча 31.02.2027 в 10:00", "Приём 29 февраля 2027 в 10:20",
                "Встреча 24.12.26 в 09:30", "Встреча завтра, 19.12.2026, в 11:15",
                "Завтра или послезавтра встреча в 11:15", "Встреча 19.12 и 20.12 в 14:55",
                "Встреча завтра в 09:15 и 10:30", "Встреча завтра 12:00–13:00",
                "Встреча завтра в 12:30 МСК", "Собеседование завтра в 12:30 UTC+3",
                "Встреча завтра в 18:20 по Москве", "Встреча завтра в 15:10 +02:00",
                "Встреча завтра в 15:00?", "Встреча не отменена на завтра в 9:15",
                "Отменить встречу завтра в 09:00?", "Перенос встречи на завтра в 09:15",
                "Встречу перенесли на завтра в 9:20", "Переношу встречу на 18.12 в 20:30"})
            check(MeetingPlan.parse(text, RECEIVED, RECEIVED, MSK), false, text);

        String proposed = "Встреча завтра в 08:00";
        check(MeetingPlan.parse(proposed, RECEIVED, RECEIVED, null), false, "No zone");
        check(MeetingPlan.parse(proposed, RECEIVED, RECEIVED - 1, MSK), false, "Posted in future");
        check(MeetingPlan.parse(proposed, 0, RECEIVED, MSK), false, "No posted date");
        ZoneId berlin = ZoneId.of("Europe/Berlin");
        for (String date : new String[]{"28.03.2027", "31.10.2027"})
            check(MeetingPlan.parse("Встреча " + date + " в 02:30", RECEIVED, RECEIVED, berlin), false, "Clock change " + date);

        long event = instant("2026-12-20T00:30");
        long[] times = MeetingPlan.times(event, 30, 45, 15);
        expect(times.length == 2 && times[0] == instant("2026-12-19T23:00")
                && times[1] == instant("2026-12-19T23:30"), "Previous-day readiness and departure");
        times = MeetingPlan.times(event, 0, 0, 0);
        expect(times[0] == event && times[1] == event, "Zero");
        times = MeetingPlan.times(event, 480, 480, 480);
        expect(times[0] == event - 86_400_000L && times[1] == event - 57_600_000L, "Limit");
        for (int bad : new int[]{-1, 481, Integer.MAX_VALUE}) {
            invalid(event, bad, 0, 0);
            invalid(event, 0, bad, 0);
            invalid(event, 0, 0, bad);
        }
        invalid(0, 0, 0, 0);
        invalid(-1, 0, 0, 0);
        invalid(1, 1, 0, 0);
        System.out.println("PASS: " + cases + " MeetingPlan checks");
    }
}
