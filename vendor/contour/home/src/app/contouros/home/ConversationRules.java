package app.contouros.home;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Typed chat only. Neither observations nor arithmetic here are permission to set a clock. */
final class ConversationRules {
    private static String norm(String text) {
        return text==null?"":text.toLowerCase(Locale.ROOT).replace('ё','е').replaceAll("[\\p{Z}\\s]+"," ").trim();
    }
    private static final String CLOCK="(?:[01]?\\d|2[0-3]):[0-5]\\d";
    private static final String DURATION="([0-9]{1,3})(?: мин(?:ут[аыу]?)?)?";
    private static final Pattern MEET=Pattern.compile("^(?:(?:завтра|сегодня) )?(?:(?:встреча|созвон|собеседование|экзамен|совещание) (?:в|к|на)|"
            + "(?:встречу|созвон|собеседование|экзамен|совещание) перенесли с "+CLOCK+" на) ("+CLOCK+")$");
    private static final Pattern TRIP=Pattern.compile("^(?:в дороге|дорога|на дорогу|ехать|в пути|дорога займет|дорога занимает) (?:[—-] )?"+DURATION+"$");
    private static final Pattern PREP=Pattern.compile("^(?:на сборы|сборы|на сборы нужно) (?:[—-] )?"+DURATION+"$");
    private static final Pattern CALC=Pattern.compile("(?<![\\p{L}\\p{N}_])(?:во сколько (?:мне )?(?:нужно |надо )?(?:встать|вставать|проснуться|подъем)|когда (?:мне )?(?:вставать|встать|проснуться))(?![\\p{L}\\p{N}_])");
    static String answer(String text) { return answer(text,null); }
    static String answer(String text, String knownPrep) {
        if (text==null || text.length()>700) return null;
        String s=norm(text);
        // No arrival sensor or background location history is connected to chat.
        if (s.matches(".*(?<![\\p{L}\\p{N}_])(?:во сколько|когда) (?:я |вчера я |сегодня я |позавчера я )(?:вчера |сегодня |позавчера )?(?:вернул(?:ся|ась)|приш(?:ел|ла)|приеха[л][а]?) (?:вчера |сегодня )?домой(?![\\p{L}\\p{N}_]).*"))
            return "Время твоего возвращения я не фиксировала. Угадывать не буду.";
        if(!CALC.matcher(s).find() || !s.matches(".*(?:дорог|пути|ехать).*")) return null;
        String more="Уточни время встречи, минуты в пути и на сборы. Нужен один вариант каждого.";
        boolean shortOnly=s.endsWith("напиши только время.") || s.endsWith("только время");
        String line=s.replaceFirst("[?.,! ]*(?:напиши )?только время[.!? ]*$","")
                     .replaceFirst("[.!? ]+$","");
        String[] parts=line.split("[.,!?]+ *| и ");
        int event=-1,trip=-1,prep=-1,question=0;
        for(String part:parts) {
            part=part.trim().replace("полчаса","30 минут");
            Matcher ev=MEET.matcher(part),path=TRIP.matcher(part),ready=PREP.matcher(part);
            if(ev.matches() && event<0) {
                String[] clock=ev.group(1).split(":");
                event=Integer.parseInt(clock[0])*60+Integer.parseInt(clock[1]);
            } else if(path.matches() && trip<0) trip=Integer.parseInt(path.group(1));
            else if(ready.matches() && prep<0) prep=Integer.parseInt(ready.group(1));
            else if(CALC.matcher(part).matches()) question++;
            else return more;
        }
        if(event<0 || trip<0 || question!=1) return more;
        boolean inferred = prep<0;
        if(inferred) {
            if(knownPrep==null) return "Сколько минут оставить на сборы?";
            String remembered=norm(knownPrep).replaceFirst("[.!]+$","").replace("полчаса","30 минут");
            Matcher number=Pattern.compile("^(?:(?:мне на сборы (?:нужно|требуется)|я обычно собираюсь за|на сборы мне нужно|на сборы) )?"+DURATION+"$").matcher(remembered);
            if(!number.matches()) return "Сколько минут оставить на сборы?";
            prep=Integer.parseInt(number.group(1));
            if(prep<=0 || prep>240) return "Сколько минут оставить на сборы?";
        }
        if(trip+prep>=1440) return more;
        int wake=event-trip-prep,leave=event-trip;
        if(shortOnly && wake>=0) return clock(wake);
        return "Подъём в "+clock(wake)+(wake<0?" накануне":"")+", выход в "+clock(leave)
                +(leave<0?" накануне":"")+". На сборы "+prep+" мин"+(inferred?" по твоей записи":"")+", на дорогу "+trip+" мин. Будильник не ставила.";
    }
    private static String clock(int minutes) {
        int day=Math.floorMod(minutes,1440);
        return String.format(Locale.ROOT,"%02d:%02d",day/60,day%60);
    }

    // Reject quoted examples, hypotheticals, questions and denials before tool selection.
    static String afterChange(String input) {
        if(input==null) return "";
        if(input.length()>1200 || input.matches("(?s).*[«»“”\"<>].*")) return input;
        Matcher change=Pattern.compile("(?iu)(?:^|[.!?] +)(?:да ладно,? +)?(?:проехали|закрыли тему|сменим тему|давай о другом|не хочу об этом)[.!] +(.+)$").matcher(input);
        return change.find() ? change.group(1).trim() : input;
    }

    static String guidance(String input) {
        String s=norm(input);
        if(s.contains("просто выслушай") || s.contains("без советов") || s.contains("просто послушай"))
            return " Выслушай без анализа, вопросов и решений.";
        if(s.contains("не решай за меня") || s.contains("не додумывай"))
            return " Одна осторожная версия, оставь решение человеку.";
        if(s.contains("перед выходом") || s.contains("перед дорогой"))
            return " Дай одну конкретную проверку до выхода. Не утверждай, что знаешь обстановку на улице.";
        return "";
    }

    // Stop at a verbatim cycle of several complete lines. Ordinary repeated words are retained.
    static String removeLoop(String text) {
        if(text==null || text.length()<24 || text.length()>32768) return text;
        String[] lines=text.split("\\r?\\n");
        if(lines.length>256) return text;
        for(int i=0;i<lines.length;i++) {
            for(int n=1;n<=6 && i+3*n<=lines.length;n++) {
                int length=0;
                boolean repeat=true;
                for(int j=0;j<n;j++) {
                    String part=lines[i+j].trim();
                    length+=part.length();
                    if(!part.equals(lines[i+n+j].trim()) || !part.equals(lines[i+2*n+j].trim())) { repeat=false; break; }
                }
                if(repeat && length>=8) return String.join("\n",java.util.Arrays.copyOf(lines,i+n)).trim();
            }
        }
        return text;
    }

    private static final String LEFT="(?<![\\p{L}\\p{N}_])", RIGHT="(?![\\p{L}\\p{N}_])";
    private static final Pattern DISCUSSION=Pattern.compile(LEFT+"(?:нет|запомни|забудь|поправка|нельзя|запрещаю|"
            +"пример|например|цитата|в письме|переслал[аи]?|написал[аи]?|сказал[аи]?|попросил[аи]?|если|фраза|фразу|"
            +"отбой|передумала?|шучу|ли|разве|почему|зачем)"+RIGHT);
    private static final Pattern DENIAL=Pattern.compile(LEFT+"(?:ничего не(?! видно"+RIGHT+")|не[ ,—–-]+(?:"
            +"надо|нужно|стоит|смей|хочу|просил[а]?|делай|ставь|ставить|поставь|заводи|заводить|буди|разбуди|"
            +"включай|включи|включать|выключай|выключи|выключать|отключай|отключи|отключать|"
            +"переключай|переключи|запускай|запусти|открывай|открой|меняй|поменяй|устанавливай|установи|"
            +"добавляй|добавь|удаляй|удали|отменяй|отмени|записывай|запиши|трогай|трогать|пускай|пусти|"
            +"напоминай|напомни|вздумай|сейчас|на|в|этот|это|эту|фонарик|вай-фай|wi-fi|звук|будильник|впн|vpn))"+RIGHT);
    private static final Pattern SWITCH_ON=Pattern.compile(LEFT+"(?:вкл|включи|запусти|поставь|активируй|раздавай|добавь|сделай|верни|переключи)"+RIGHT);
    private static final Pattern SWITCH_OFF=Pattern.compile(LEFT+"(?:выкл|выключи|откл|отключи|убери|погаси|останови|удали)"+RIGHT);

    // Match Cyrillic word boundaries consistently on Android and the host JVM.
    static boolean wantsOn(String normalized) { return SWITCH_ON.matcher(normalized).find(); }
    static boolean wantsOff(String normalized) { return SWITCH_OFF.matcher(normalized).find(); }

    private static final Pattern APP_FAILURE=Pattern.compile("^(?:мята[, ]+)?(?:у меня )?(?:это )?приложение "
            +"(?:не открывается|не грузится|не загружается)(?: (?:с|через|без) (?:впн|vpn))?[.!]*$");

    static boolean appFailure(String text) {
        return text!=null && text.length()<=240 && APP_FAILURE.matcher(norm(text)).matches();
    }

    static boolean discussion(String text) {
        String s=norm(text).replace("«не беспокоить»","не беспокоить").replace("\"не беспокоить\"","не беспокоить");
        return s.matches(".*[?？«»“”„‟‘’‹›\"'<>\\x60].*") || DISCUSSION.matcher(s).find()
                || DENIAL.matcher(s).find();
    }
    static boolean canUseQuickAction(String text) {
        String s=norm(text);
        if (s.matches("(?:сводка|уведомления|что пришло|что нового в уведомлениях|статус|статус телефона|как телефон|журнал|журнал действий|что ты делала|последние действия|экранное время|статистика экрана)[?!.]?")) return true;
        if (discussion(text)) return false;
        return appFailure(text) || mayUseTools(text) || s.matches("(?:громче|тише|погромче|потише|пауза|дальше|следующий трек|предыдущий трек|играй|стоп|назад|откат|верни как было|без звука медиа|консоль|терминал|громкость [0-9]{1,3}%?|звук [0-9]{1,3}%?|(?:wi-fi|wifi|вай-фай|блютуз|bluetooth|фонарик) (?:вкл|выкл))[.!]?");
    }
    static boolean mayUseTools(String text) {
        if(text==null || text.length()>240 || discussion(text)) return false;
        String s=norm(text).replaceFirst("^(?:мята[, ]+)?(?:пожалуйста[, ]+)?","");
        return s.matches("^(?:поставь|заведи|напомни|покажи|прочти|верни|запусти|обнови|активируй|раздавай|пусти|сними|погаси|перенастрой|убери|смени|сыграем|поиграем|настрой|разбуди|включи|выключи|отключи|открой|сделай|"
                +"убавь|прибавь|уменьши|увеличь|проверь|прочитай|отмени|установи|поменяй|переключи|добавь|запиши|удали|выбери|продолжи|останови|воспроизведи)(?![\\p{L}\\p{N}_]).*");
    }
}
