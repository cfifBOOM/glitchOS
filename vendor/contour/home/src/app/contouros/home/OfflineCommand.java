package app.contouros.home;

import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Offline grammar for direct requests; arbitrary quoted or negated text is never executed. */
final class OfflineCommand {
    enum Kind { DELAY, AT, NEED_TIME, CANCEL, SHOW, STATUS, GREETING, THANKS, LEAVE, RETURN, YES, NO, SOUND, STOP, NEW_DIALOG, GLITCH_QUERY, GLITCH_OFF, GLITCH_ON, UNKNOWN }
    final Kind kind;
    final int minutes, hour, minute;
    private OfflineCommand(Kind kind,int minutes,int hour,int minute){this.kind=kind;this.minutes=minutes;this.hour=hour;this.minute=minute;}
    private static final String REQUEST="(?:(?:поставь|установи|заведи)(?: мне)?(?:,? пожалуйста)? будильник|будильник|(?:разбуди|буди)(?: меня)?)";
    private static final Pattern DELAY=Pattern.compile("(?:"+REQUEST+" через (.+)|через (.+) "+REQUEST+")");
    private static final Pattern AT=Pattern.compile(REQUEST+" (?:на|в) ([0-9]{1,2})[:.]([0-9]{2})");
    // Only strip an unambiguous purpose after an alarm request. Never discard a second instruction.
    private static final Pattern PURPOSE=Pattern.compile("^(?:мята[, ]+)?(?="+REQUEST+" )(.+?),? чтобы (?:я )?не "
            +"(?:проспать|проспал[а]?|опоздать|опоздал[а]?|забыть|забыл[а]?)(?: (?:на работу|на встречу|на учебу))?$");
    private static final Pattern AT_SPOKEN=Pattern.compile(REQUEST+" (?:на|в) (.+?) (утр[ао]|дня|вечера|ночи)");
    private static final Pattern QUANTITY=Pattern.compile("(?:(.+?) )?(минут[ауы]?|час(?:а|ов)?)");
    static String normalize(String input){
        return Normalizer.normalize(input,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replace('ё','е').trim()
            .replaceAll("\\s+"," ").replaceAll("[.!?]+$","")
            .replaceFirst("^пожалуйста[, ]+","").replaceFirst("[, ]+пожалуйста$","").trim();
    }
    static OfflineCommand parse(String input){
        if(input==null||input.length()>1000)return simple(Kind.UNKNOWN);
        String text=normalize(input);
        if (text.matches("нет|без подсказок|не надо|не сейчас")) return simple(Kind.NO);
        Matcher purpose = PURPOSE.matcher(text);
        if (purpose.matches() && !ConversationRules.discussion(input)) text = purpose.group(1);
        if(text.matches(".*(?:^| )не(?: |$).*"))return simple(Kind.UNKNOWN);
        if (text.matches("(?:(?:начни|начнем|начать) )?новый (?:разговор|диалог)")) return simple(Kind.NEW_DIALOG);
        Matcher m=DELAY.matcher(text);
        if(m.matches()){
            int minutes=duration(m.group(1)!=null?m.group(1):m.group(2));
            if(minutes>=1&&minutes<=1440)return new OfflineCommand(Kind.DELAY,minutes,0,0);
            return simple(Kind.NEED_TIME);
        }
        m=AT.matcher(text);
        if(m.matches()){
            int h=Integer.parseInt(m.group(1)),min=Integer.parseInt(m.group(2));
            return h<24&&min<60?new OfflineCommand(Kind.AT,0,h,min):simple(Kind.NEED_TIME);
        }
        m=AT_SPOKEN.matcher(text);
        if(m.matches()){
            int h = parseSpokenHour(m.group(1), m.group(2));
            return h >= 0 && h < 24 ? new OfflineCommand(Kind.AT, 0, h, 0) : simple(Kind.NEED_TIME);
        }
        if(text.matches("(?:отмени|отключи|убери)(?: мой| этот| свой| последний)? будильник"
                +"|(?:отмени|отключи|убери) будильники"))return simple(Kind.CANCEL);
        if(text.matches("(?:открой|покажи) (?:мои |мой )?будильники?|открой часы|будильники"))return simple(Kind.SHOW);
        if(text.matches("будильник|какой у меня будильник|когда (?:стоит |мой |следующий )?будильник"
                +"|что с будильником|статус будильника"))return simple(Kind.STATUS);
        if(text.matches(REQUEST+"(?: (?:на|в) [а-я0-9: .]+)?"))return simple(Kind.NEED_TIME);
        if(text.matches("привет|здравствуй|здравствуйте|доброе утро|добрый вечер"))return simple(Kind.GREETING);
        if(text.matches("спасибо|благодарю"))return simple(Kind.THANKS);
        if(text.matches("оставь меня(?: в покое)?"))return simple(Kind.LEAVE);
        if(text.matches("вернись|возвращайся|побудь рядом|позвать обратно"))return simple(Kind.RETURN);
        if(text.matches("да|да,? можно"))return simple(Kind.YES);
        if(text.matches("побудь тихо|звук помощницы|звук мяты"))return simple(Kind.SOUND);
        if(text.matches("стоп(?:,? возвращаю управление)?|stop"))return simple(Kind.STOP);
        if(text.matches("(?:это )?правда или шутка|это шутка|это постановка|ты шутишь|что это было|что за глич|это глич|ты глючишь|экран глючит|почему глючит"))return simple(Kind.GLITCH_QUERY);
        if(text.matches("без гличей|без глюков|(?:убери|выключи|отключи|хватит) (?:гличи|гличей|глюки|глюков)"))return simple(Kind.GLITCH_OFF);
        if(text.matches("(?:включи|верни|можно) (?:гличи|глюки)"))return simple(Kind.GLITCH_ON);
        return simple(Kind.UNKNOWN);
    }

    private static int parseSpokenHour(String rawHour, String period) {
        String hStr = rawHour.replaceAll("\\s*час(?:а|ов)?$", "").trim();
        int h = hStr.isEmpty() || "час".equals(hStr) ? 1 : number(hStr);
        if (h < 1 || h > 12) return -1;
        if (period.startsWith("утр")) {
            return h == 12 ? 0 : h;
        }
        if ("дня".equals(period)) {
            if (h == 12) return 12;
            return h <= 6 ? h + 12 : -1;
        }
        if ("вечера".equals(period)) {
            return (h >= 5 && h <= 11) ? h + 12 : -1;
        }
        if ("ночи".equals(period)) {
            if (h == 12) return 0;
            return h <= 4 ? h : (h == 11 ? 23 : -1);
        }
        return -1;
    }

    // Keep ambiguous alarm requests and unsupported device actions on the factual command path.
    static boolean needsDeviceReply(String input) {
        String text = normalize(input);
        return text.contains("будильник") || text.matches(".*(?:разбуди|буди меня).*")
                || text.matches("(?:не )?(?:отправь|отправляй|пошли|позвони|набери|открой|закрой|удали|"
                        + "установи|включи|выключи|отключи|скачай|сфотографируй|запиши|перезагрузи)(?:[ ,].*)?");
    }
    static OfflineCommand timeReply(String input){
        if(input==null||input.length()>100)return simple(Kind.UNKNOWN);
        String text=normalize(input);
        if(text.matches("[0-9]{1,2}[:.][0-9]{2}"))text="на "+text;
        if(text.startsWith("через ")||text.startsWith("на ")||text.startsWith("в "))return parse("будильник "+text);
        int minutes=duration(text);
        return minutes>=1&&minutes<=1440?new OfflineCommand(Kind.DELAY,minutes,0,0):simple(Kind.UNKNOWN);
    }
    private static int duration(String text){
        if(text.equals("полчаса")||text.equals("пол часа"))return 30;
        if(text.equals("полтора часа"))return 90;
        if(text.equals("четверть часа"))return 15;
        Matcher combined=Pattern.compile("(.*?час(?:а|ов)?) (?:и )?(.+ минут[ауы]?)").matcher(text);
        if(combined.matches()){
            int hours=quantity(combined.group(1)),minutes=quantity(combined.group(2));
            return hours>0&&minutes>0&&minutes<60?hours+minutes:-1;
        }
        return quantity(text);
    }
    private static int quantity(String text){
        Matcher m=QUANTITY.matcher(text);if(!m.matches())return -1;
        int n=m.group(1)==null?1:number(m.group(1));
        return n<1?-1:m.group(2).startsWith("час")?n*60:n;
    }
    private static int number(String text){
        if(text.matches("[0-9]{1,4}"))return Integer.parseInt(text);
        String[] units={"ноль","один","два","три","четыре","пять","шесть","семь","восемь","девять","десять","одиннадцать","двенадцать","тринадцать","четырнадцать","пятнадцать","шестнадцать","семнадцать","восемнадцать","девятнадцать"};
        String[] tens={"двадцать","тридцать","сорок","пятьдесят","шестьдесят","семьдесят","восемьдесят","девяносто"};
        if(text.equals("одну")||text.equals("одна"))return 1;
        if(text.equals("две"))return 2;
        for(int i=0;i<units.length;i++)if(text.equals(units[i]))return i;
        for(int i=0;i<tens.length;i++){
            if(text.equals(tens[i]))return (i+2)*10;
            if(text.startsWith(tens[i]+" ")){int n=number(text.substring(tens[i].length()+1));return n>0&&n<10?(i+2)*10+n:-1;}
        }
        return -1;
    }
    private static OfflineCommand simple(Kind kind){return new OfflineCommand(kind,0,0,0);}
    // SET_ALARM accepts wall-clock hours and minutes, with no date or seconds.
    static long stockMinute(long requested, long now, ZoneId zone) {
        if (requested <= now) return -1;
        long floor = Math.floorDiv(requested, 60000L) * 60000L;
        long ceil = requested == floor ? floor : floor + 60000L;
        for (long minute : new long[]{ceil, floor}) {
            if (minute <= now) continue;
            LocalDateTime local = Instant.ofEpochMilli(minute).atZone(zone).toLocalDateTime();
            // A clock app cannot be told which occurrence of a repeated minute to use.
            if (zone.getRules().getValidOffsets(local).size() != 1) continue;
            OfflineCommand clock = new OfflineCommand(Kind.AT, 0, local.getHour(), local.getMinute());
            if (clock.triggerAt(now, zone) == minute) return minute;
        }
        return -1;
    }
    long triggerAt(long now, ZoneId zone) {
        if (kind == Kind.DELAY) return Math.addExact(now, minutes * 60000L);
        if (kind != Kind.AT) throw new IllegalStateException("Not an alarm command");
        LocalDateTime local = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atTime(hour, minute);
        for (int day = 0; day < 3; day++, local = local.plusDays(1)) {
            List<ZoneOffset> offsets = zone.getRules().getValidOffsets(local);
            long best = Long.MAX_VALUE;
            if (offsets.isEmpty()) best = local.atZone(zone).toInstant().toEpochMilli();
            for (ZoneOffset offset : offsets) {
                long candidate = local.toInstant(offset).toEpochMilli();
                if (candidate > now) best = Math.min(best, candidate);
            }
            if (best != Long.MAX_VALUE && best > now) return best;
        }
        throw new IllegalStateException("No future occurrence");
    }
}
