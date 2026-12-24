package app.contouros.home;

public final class ActionQuoteGuardTest {
    public static void main(String[] args) {
        if (ActionQuoteGuard.checkToolProposal("set_alarm", "не ставь будильник на 7:00", null) == null)
            throw new AssertionError("Negation must block set_alarm");
        if (ActionQuoteGuard.checkToolProposal("set_timer", "передумал, отбой таймер на 5 минут", null) == null)
            throw new AssertionError("Cancellation must block set_timer");
        if (ActionQuoteGuard.checkToolProposal("set_alarm", "поставь будильник в 7 или в 8", null) == null)
            throw new AssertionError("Ambiguous multiple times must block set_alarm");
        if (ActionQuoteGuard.checkToolProposal("set_reminder", "напомни в 10:00 или 11:30", null) == null)
            throw new AssertionError("Ambiguous times must block set_reminder");
        if (ActionQuoteGuard.checkToolProposal("set_alarm", "поставь будильник на 7:30", null) != null)
            throw new AssertionError("Clear single-time alarm must be allowed");
        System.out.println("PASS: ActionQuoteGuard negation/ambiguity safety");
    }
}
