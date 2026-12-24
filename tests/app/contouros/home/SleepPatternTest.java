package app.contouros.home;

import java.time.LocalDateTime;
import java.time.ZoneId;

public final class SleepPatternTest {
    static final ZoneId MSK=ZoneId.of("Europe/Moscow");
    static final long MIN=60000L, H=60*MIN, D=24*H;
    static final long START=LocalDateTime.parse("2026-12-17T23:40").atZone(MSK).toInstant().toEpochMilli();
    static int checks;
    static void expect(boolean v) { if (!v) throw new AssertionError("case "+checks); checks++; }
    static SleepPattern pattern(int count, long offset, long length) {
        SleepPattern p=new SleepPattern(MSK);
        for(int i=count;i>0;i--) {
            long l=START-i*D+offset;
            p.lock(l);p.lock(l+MIN);p.unlock(l+length);
        }
        p.lock(START);return p;
    }
    public static void main(String[] args) {
        for(int i=0;i<60;i++) {
            SleepPattern p=pattern(4,i*MIN,8*H);
            expect(!p.likely(START+29*MIN,true,0));
            expect(p.likely(START+4*H,true,START+7*H));
            expect(!p.likely(START+4*H,false,START+7*H));
            expect(!p.likely(START+7*H,true,START+7*H));
            expect(!p.likely(START+8*H,true,0));
            p.unlock(START+4*H);
            expect(!p.likely(START+4*H+MIN,true,0));
        }
        expect(!pattern(2,0,8*H).likely(START+H,true,0));
        expect(!pattern(5,2*H,8*H).likely(START+H,true,0));
        expect(!pattern(4,0,11*H).likely(START+H,true,0));
        expect(!pattern(4,0,2*H).likely(START+H,true,0));
        SleepPattern p=pattern(3,0,8*H);
        p.interrupt(START+H);
        expect(!p.likely(START+2*H,true,0));
        SleepPattern backwards=pattern(3,0,8*H);
        backwards.lock(START-MIN);expect(!backwards.likely(START+3*H,true,0));
        expect(SleepPattern.validWake(START,START+7*H,START+8*H,START+8*H,MSK));
        expect(!SleepPattern.validWake(START,START+7*H,START+8*H,START+6*H,MSK));
        expect(!SleepPattern.validWake(START,START+25*H,START+26*H,0,MSK));
        expect(!SleepPattern.validWake(START,START+4*MIN,START+8*H,0,MSK));
        String yes="Встречаемся завтра в 09:00, Невский проспект 12.";
        String place="Невский проспект 12";
        expect(PlanRules.actionable("А",yes,place,START,START-1,START+3*MIN,MSK));
        for (String x:new String[]{"Завтра в 09:00, "+place, yes+"?",yes+" …",yes+" Перенос",yes+" Отмена",
                "Пример. "+yes, "Не "+yes, yes+" онлайн",yes+" смогу",yes+" в 10:30",yes.replace("12","123"),yes.replace("завтра","послезавтра")}) {
            expect(!PlanRules.actionable("А",x,place,START,START-1,START+3*MIN,MSK));
        }
        expect(!PlanRules.actionable("А",yes,place,START,START,START+MIN,MSK));
        expect(!PlanRules.actionable("А",yes,place,START,START-1,START+6*MIN,MSK));
        expect(!PlanRules.actionable("А",yes,"",START,START-1,START+3*MIN,MSK));
        expect(!PlanRules.actionable("А",yes,"(.*)*",START,START-1,START+3*MIN,MSK));
        for(String suffix:new String[]{"Б", "-Б", " / 1", " корпус 2", ", строение 3", " лит. б", "/3", "—а", "к2", "а, дом 5"}) {
            expect(!PlanRules.matches(place+suffix,place));
        }
        expect(PlanRules.sameThread("p","chat","p",""));
        expect(PlanRules.sameThread("p","","p","chat"));
        expect(!PlanRules.sameThread("p","chat","q","chat"));
        expect(!PlanRules.sameThread("p","one","p","two"));
        System.out.println("PASS "+checks+" sleep, alarm, appointment and route decisions");
    }
}
