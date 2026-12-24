package app.contouros.home;

public final class AssistantCueTest {
    private static int count;
    private static void eq(Object actual, Object expected) {
        count++;
        if (!actual.equals(expected)) throw new AssertionError(actual + " != " + expected);
    }

    public static void main(String[] args) {
        AssistantCue.DraftRestarts drafts = new AssistantCue.DraftRestarts();
        for (int i = 0; i < 6; i++) {
            eq(drafts.edited(11), false);
            eq(drafts.edited(0), false);
        }
        for (int i = 1; i <= 6; i++) {
            eq(drafts.edited(12), false);
            eq(drafts.edited(53), false);
            eq(drafts.edited(1), false);
            eq(drafts.edited(0), i == 3);
            eq(drafts.edited(0), false);
        }
        drafts.reset();
        for (int i = 0; i < 8; i++) {
            eq(drafts.edited(31), false);
            eq(drafts.edited(0), false);
            eq(drafts.edited(60), false);
            drafts.reset();  // submit, leave editor, mute, attach a screen
            eq(drafts.edited(0), false);
        }

        // Battery tier mapping
        eq(AssistantCue.batteryTier(-1, false), AssistantCue.BatteryTier.NONE);
        eq(AssistantCue.batteryTier(100, false), AssistantCue.BatteryTier.NONE);
        eq(AssistantCue.batteryTier(100, true), AssistantCue.BatteryTier.FULL_100);
        eq(AssistantCue.batteryTier(99, true), AssistantCue.BatteryTier.NONE);
        eq(AssistantCue.batteryTier(21, false), AssistantCue.BatteryTier.NONE);
        eq(AssistantCue.batteryTier(20, false), AssistantCue.BatteryTier.LOW_20);
        eq(AssistantCue.batteryTier(11, false), AssistantCue.BatteryTier.LOW_20);
        eq(AssistantCue.batteryTier(10, false), AssistantCue.BatteryTier.LOW_10);
        eq(AssistantCue.batteryTier(5, false), AssistantCue.BatteryTier.LOW_5);
        eq(AssistantCue.batteryTier(1, false), AssistantCue.BatteryTier.CRITICAL_1);
        eq(AssistantCue.batteryTier(1, true), AssistantCue.BatteryTier.NONE);

        // Escalation and deduplication without spam
        AssistantCue.BatteryTier last = AssistantCue.BatteryTier.NONE;
        AssistantCue.BatteryTier next = AssistantCue.nextReportedTier(last, 20, false);
        eq(next, AssistantCue.BatteryTier.LOW_20);
        eq(AssistantCue.shouldTriggerBattery(last, next, 20, false), true);
        last = next;

        // Same bucket does not re-trigger
        next = AssistantCue.nextReportedTier(last, 18, false);
        eq(next, AssistantCue.BatteryTier.LOW_20);
        eq(AssistantCue.shouldTriggerBattery(last, next, 18, false), false);

        // Dropping to 10%, 5%, 1% triggers once each
        for (int pct : new int[]{10, 5, 1}) {
            next = AssistantCue.nextReportedTier(last, pct, false);
            eq(AssistantCue.shouldTriggerBattery(last, next, pct, false), true);
            last = next;
            eq(AssistantCue.shouldTriggerBattery(last, AssistantCue.nextReportedTier(last, pct, false), pct, false), false);
        }
        eq(AssistantCue.batterySpeech(AssistantCue.BatteryTier.CRITICAL_1), "1%… помираю.");

        // Slight bounce up to 12% without plugging in does not re-trigger LOW_20
        next = AssistantCue.nextReportedTier(last, 12, false);
        eq(next, AssistantCue.BatteryTier.CRITICAL_1);
        eq(AssistantCue.shouldTriggerBattery(last, next, 12, false), false);

        // Plugging in resets low battery memory, reaching 100% fires FULL_100 once
        last = AssistantCue.nextReportedTier(last, 15, true);
        eq(last, AssistantCue.BatteryTier.NONE);
        next = AssistantCue.nextReportedTier(last, 100, true);
        eq(next, AssistantCue.BatteryTier.FULL_100);
        eq(AssistantCue.shouldTriggerBattery(last, next, 100, true), true);
        last = next;
        eq(AssistantCue.shouldTriggerBattery(last, AssistantCue.nextReportedTier(last, 100, true), 100, true), false);
        // Unplugging resets FULL_100
        eq(AssistantCue.nextReportedTier(last, 100, false), AssistantCue.BatteryTier.NONE);

        // Missed-user gentle hint timing and respect for quiet / away modes
        long t0 = 1_700_000_000_000L;
        long h1 = t0 + 1L * 3600_000L;
        long h2 = t0 + 2L * 3600_000L;
        long h4 = t0 + 4L * 3600_000L;
        long h5 = t0 + 5L * 3600_000L;
        eq(AssistantCue.isMissed(h1, t0, 0, PresenceMode.HERE, false), false);
        eq(AssistantCue.isMissed(h2, t0, 0, PresenceMode.HERE, false), true);
        eq(AssistantCue.isMissed(h2, t0, 0, PresenceMode.HERE, true), false);
        eq(AssistantCue.isMissed(h2, t0, 0, PresenceMode.ALONE, false), false);
        eq(AssistantCue.isMissed(h2, t0, 0, PresenceMode.ASKING, false), false);
        eq(AssistantCue.isMissed(h2, t0, 0, PresenceMode.MAY_OFFER, false), false);
        // Cooldown prevents repeating within 3h
        eq(AssistantCue.isMissed(h4, t0, h2, PresenceMode.HERE, false), false);
        eq(AssistantCue.isMissed(h5, t0, h2, PresenceMode.HERE, false), true);
        eq(AssistantCue.opening(true, PresenceMode.HERE, false), "Ты меня проверяешь?");
        eq(AssistantCue.opening(false, PresenceMode.HERE, false), "");
        eq(AssistantCue.opening(true, PresenceMode.HERE, true), "");
        for (PresenceMode mode : PresenceMode.values())
            if (mode != PresenceMode.HERE) eq(AssistantCue.opening(true, mode, false), "");
        int[] days = {1,2,4,7,12,18,26,36,50,70}, chats = {0,2,3,4,6,9,12,16,21,28};
        java.util.Set<String> tile = new java.util.HashSet<>(), reply = new java.util.HashSet<>();
        java.util.Set<Integer> poses = new java.util.HashSet<>();
        for (int i = 1; i <= 10; i++) {
            eq(AssistantCue.tile(i).length() < 46, true);
            eq(tile.add(AssistantCue.tile(i)), true);
            eq(reply.add(AssistantCue.reply(i)), true);
            eq(poses.add(CharacterMood.greetingPose(i)), true);
            eq(AssistantCue.onTalkDay(i, 1000, 1000), Math.min(i + 1, 10));
            if (i==10) continue;
            eq(AssistantCue.onTalkDay(i, days[i]-1, 1000), i);
            eq(AssistantCue.onTalkDay(i, 1000, chats[i]-1), i);
            eq(AssistantCue.onTalkDay(i, days[i], chats[i]), i+1);
        }
        eq(AssistantCue.onTalkDay(7, -1, 1000), 7);
        eq(AssistantCue.onTalkDay(-1, 0, 0), 1);
        eq(AssistantCue.onTalkDay(1000, 100, 100), 10);
        for (int m=0;m<8;m++) {
            eq(AssistantCue.countsAsTalk((m&1)!=0,(m&2)!=0,(m&4)!=0,"Ответ"), m==7);
            eq(AssistantCue.countsAsTalk((m&1)!=0,(m&2)!=0,(m&4)!=0,"   "), false);
        }
        for(int stage=1; stage<=10; stage++) {
            for(int hour=0; hour<24; hour++) {
                long after = t0 + 48L*3600000L;
                boolean night = hour >= 22 || hour < 4;
                eq(AssistantCue.eveningAside(stage,9,false,hour,after,t0),stage==9 && night);
                eq(AssistantCue.eveningAside(stage,9,false,hour,after-1,t0),false);
                eq(AssistantCue.eveningAside(stage,9,true,hour,after,t0),false);
                eq(AssistantCue.eveningAside(stage,8,false,hour,after,t0),false);
            }
        }
        for(int page=-1; page<=3; page++) for(int mask=0; mask<32; mask++) {
            eq(CharacterMood.setupMoment(page,(mask&1)!=0,(mask&2)!=0,(mask&4)!=0,
                    (mask&8)!=0,(mask&16)!=0), page==0 && mask==7);
        }
        for(int mask=0;mask<64;mask++) {
            eq(CharacterMood.lostMoment((mask&1)!=0,(mask&2)!=0,(mask&4)!=0,(mask&8)!=0,
                    (mask&16)!=0,(mask&32)!=0),mask==15);
        }
        eq(CharacterMood.momentDuration(0),560);
        eq(CharacterMood.momentDuration(1),0);
        eq(CharacterMood.momentDuration(2),720);
        for(int page : new int[]{0,2}){
            int end=CharacterMood.momentDuration(page);
            eq(CharacterMood.momentTick(page,-1),-1);
            eq(CharacterMood.momentTick(page,end),-1);
            eq(CharacterMood.momentTick(page,Long.MAX_VALUE),-1);
            java.util.Set<Integer> positions=new java.util.HashSet<>();
            for(int t=0;t<end;t++){
                int tick=CharacterMood.momentTick(page,t);
                eq(tick,t/40);
                float opacity=CharacterMood.momentStrength(page,tick);
                eq(opacity>0f && opacity<=1f,true);
                eq(Math.abs(CharacterMood.momentY(page,tick))<=4,true);
                positions.add(CharacterMood.momentX(page,tick));
                if(page==0)eq(CharacterMood.bandTop(tick)<=45,true);
            }
            eq(positions.size()>9,true);
        }
        for (int level = 1; level <= 20; level++) {
            eq(AssistantCue.batteryTileHint(AssistantCue.batteryTier(level, false), level)
                    .startsWith(level + "%"), true);
        }
        System.out.println("PASS: " + count + " battery reaction and missed-hint assertions");
    }
}
