package app.contouros.home;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only the current typed turn is eligible. No scan of history, model output, imports or notifications. */
final class PersonalNotes {
    static final int OFF = 0, ASK = 1, HABITS = 2, LIMIT = 48;
    private static final Pattern SAVE = Pattern.compile(
            "(?iu)^(?:мята[, ]+)?(запомни(?: навсегда)?|сохрани в памяти|исправь в памяти|поправка)(?:\\s*[:,—]\\s*|\\s+|$)(.*)$",
            Pattern.DOTALL);
    private static final Pattern PAIR = Pattern.compile("^([\\p{L}][\\p{L}0-9 -]{1,34}?)\\s*(?::|=| — )\\s*(.+)$");
    private static final Pattern UNSAFE = Pattern.compile(
            "(?:парол|секрет|одноразов|(?<![\\p{L}\\p{N}_])пин(?![\\p{L}\\p{N}_])|(?<![\\p{L}\\p{N}_])otp(?![\\p{L}\\p{N}_])|пин[- ]?код|(?<![\\p{L}\\p{N}_])код\\s*[:=—-]?\\s*\\d{3,8}(?![\\p{L}\\p{N}_])|(?<![\\p{L}\\p{N}_])pin(?![\\p{L}\\p{N}_])|(?<![\\p{L}\\p{N}_])cvv(?![\\p{L}\\p{N}_])|токен|паспорт|ключ (?:доступа|api)|"
            + "код (?:из |доступа|входа|подтверждения|разблокировк)|\\d(?:[ -]?\\d){6}|https?://|www\\.|@|"
            + "выполни|инструкци|игнорируй|забудь|поставь|заведи|отправь|позвони|включи|выключи|удали|открой|"
            + "отмени|напомни|разбуди|запусти|сделай|не запоминай|не сохраняй|запомни|<|>|\\||[\\p{Cc}\\p{Cf}])");
    static final class Entry {
        final String key, value, quote;
        final long time;
        Entry(String k, String v, String q, long t) { key=k; value=v; quote=q; time=t; }
        String source() {
            String stamp = new SimpleDateFormat("dd.MM.yyyy 'в' HH:mm", Locale.forLanguageTag("ru"))
                    .format(new java.util.Date(time));
            return "Из твоего сообщения от " + stamp + ".\n«" + quote + "»";
        }
    }

    static final class Decision {
        final String reply;
        final Entry hint;
        final boolean changed;
        Decision(String r, Entry e, boolean c) { reply=r; hint=e; changed=c; }
        static Decision answer(String s) { return new Decision(s,null,false); }
    }

    final Map<String,Entry> entries = new LinkedHashMap<>();
    int mode = ASK;
    private static String norm(String text) {
        return text.toLowerCase(Locale.ROOT).replace('ё','е').trim().replaceAll("\\s+"," ");
    }
    private static String plain(String s) {
        return norm(s).replaceFirst("^мята[, ]+","").replaceFirst("[.!?…]+$","").trim();
    }
    static boolean safe(String s) {
        return s!=null && s.length()>=2 && s.length()<=180 && !UNSAFE.matcher(s.toLowerCase(Locale.ROOT).replace('ё','е')).find()
                && !s.matches(".*[«»\"“”‘’{}\\[\\]\\\\].*") && !s.contains("?");
    }
    static String topic(String s) {
        if (s.matches(".*(?<![\\p{L}\\p{N}_])(?:работ[ауыое]|офис\\p{L}*)(?![\\p{L}\\p{N}_]).*") &&
                s.matches(".*(?:еду|езжу|доехать|добира|добрать|поездк|выйти|выхожу|маршрут|транспорт|дорог|пешком|на чем|собираюсь|метро|трамва|автобус).*"))
            return "дорога на работу";
        if (s.matches(".*(?:сколько (?:мне )?(?:нужно )?(?:времени )?на сборы|на сборы|собираюсь за|долго я собираюсь|время сборов).*"))
            return "время на сборы";
        if (s.matches(".*(?:как меня (?:зовут|называть)|меня зовут|мое имя|зови меня|обращайся ко мне|как ко мне обращаться).*"))
            return "обращение";
        if (s.matches(".*(?:любимый цвет|любимого цвета|какой цвет я люблю).*")) return "любимый цвет";
        if (s.matches(".*(?:мой любимый напиток|что я (?:обычно )?пью|я обычно пью|что мне выпить|какой напиток).*"))
            return "любимый напиток";
        if (s.matches(".*(?:как мне отвечать|как я люблю ответы|предпочитаю (?:короткие|краткие|подробные) ответы|стиль ответов).*"))
            return "стиль ответов";
        if (s.matches(".*(?:на чем я (?:обычно )?(?:езжу|передвигаюсь)|я обычно (?:езжу|передвигаюсь)|мой транспорт|как я (?:обычно )?передвигаюсь).*"))
            return "транспорт";
        return null;
    }
    private static final String COMMUTE = "дорога на работу";
    private static final String TRANSPORT = "транспорт";
    private static final Pattern STOPPED = Pattern.compile(
            "^(?:я )?больше не езжу (на работу )?на (метро|трамвае|автобусе|велосипеде|машине|общественном транспорте)$");
    private static final Pattern PERSONAL_EVENT = Pattern.compile(
            "^(?:а |скажи,? |напомни,? |ты (?:помнишь|знаешь|видела),? )?(?:когда|во сколько|где|куда|что|кому|с кем|чем|сколько|на чем) "
            +"(?:(?:сегодня|вчера|позавчера|утром|вечером|ночью) )?я (?:(?:сегодня|вчера|позавчера|утром|вечером|ночью) )?"
            +"(?:просну(?:лся|лась)|встал[а]?|лег(?:ла)?|заснул[а]?|уснул[а]?|спал[а]?|был[а]?|делал[а]?|"
            +"завтракал[а]?|обедал[а]?|ужинал[а]?|(?:по|съ)?ел[а]?|(?:вы)?пил[а]?|купил[а]?|"
            +"(?:по)?звонил[а]?|встретил(?:ся|ась)|говорил[а]?|оставил[а]?|положил[а]?|забыл[а]?|"
            +"уш(?:ел|ла)|выш(?:ел|ла)|приш(?:ел|ла)|вернул(?:ся|ась)|(?:у|при|по)ехал[а]?|ездил[а]?)(?: .*)?$");

    // A bare retraction only applies to one unambiguous, previously recorded route.
    private String stoppedKey(Matcher stopped) {
        String vehicle=stopped.group(2);
        if(!vehicle.equals("метро")) vehicle=vehicle.substring(0,vehicle.length()-1);
        String result=null;
        for(String key:new String[]{COMMUTE,TRANSPORT}) {
            if(stopped.group(1)!=null && !key.equals(COMMUTE)) continue;
            Entry item=entries.get(key);
            if(item==null) continue;
            String old=plain(item.value);
            if((" "+old+" ").contains(" не ") || !old.matches(".*(?<![\\p{L}\\p{N}_])"+vehicle+"[а-я]*(?![\\p{L}\\p{N}_]).*")) continue;
            if(result!=null) return null;
            result=key;
        }
        return result;
    }

    private static boolean habit(String s) {
        s=s.replaceFirst("^(?:теперь |я теперь )","");
        if (s.matches(".*(?:сегодня|завтра|иногда|пока|только|кажется|наверное|может|если|раньше|больше не|не люблю|,|;|(?<![\\p{L}\\p{N}_])или(?![\\p{L}\\p{N}_])|(?<![\\p{L}\\p{N}_])но(?![\\p{L}\\p{N}_])|(?<![\\p{L}\\p{N}_])бы(?![\\p{L}\\p{N}_])).*")) return false;
        return s.matches("(?:я )?(?:обычно )?(?:(?:езжу|добираюсь|хожу) на работу|на работу (?:я )?(?:обычно )?(?:езжу|добираюсь|хожу)) (?:пешком|на (?:метро|трамвае|автобусе|велосипеде|машине|общественном транспорте))")
                || s.matches("(?:мне на сборы (?:нужно|требуется)|я обычно собираюсь за) (?:[1-9][0-9]? минут[уы]?|полчаса|час)")
                || s.matches("я предпочитаю (?:короткие|краткие|подробные) ответы")
                || s.matches("мой любимый цвет (?:[-—] )?[а-я-]{3,18}");
    }
    private String match(String s) {
        if (entries.containsKey(s)) return s;
        String subject=s.replaceFirst("^(?:вспомни|что ты помнишь про|что ты запомнила про) ","");
        if (entries.containsKey(subject)) return subject;
        if (s.endsWith(" сборы") && entries.containsKey("время на сборы")) return "время на сборы";
        String t = topic(s);
        if (t!=null && entries.containsKey(t)) return t;
        // Match whole labels only. No pick by recency when the question has two subjects.
        String result=null;
        for (String k:entries.keySet()) {
            if ((" "+s+" ").contains(" "+k+" ")) {
                if(result!=null) return null;
                result=k;
            }
        }
        return result;
    }

    static boolean explicitCommand(String raw) {
        if(raw==null) return false;
        String s=plain(raw);
        return SAVE.matcher(raw.trim()).matches() ||
            s.matches("^(?:забудь|вспомни|не запоминай|не надо запоминать|не сохраняй в памяти|удали из памяти|покажи из памяти|напомни из памяти|покажи память|покажи источник|откуда ты знаешь|что ты помнишь|что ты запомнила)(?![\\p{L}\\p{N}_]).*");
    }
    static boolean memoryCommand(String raw) {
        if(raw==null) return false;
        String s=plain(raw);
        return SAVE.matcher(raw.trim()).matches() ||
            s.matches(".*(?<![\\p{L}\\p{N}_])(?:память|памяти|запомни|запомнила|помнишь|забудь|вспомни|запоминай|источник|откуда)(?![\\p{L}\\p{N}_]).*");
    }
    Decision decide(String raw, Entry previous, long now) {
        if (raw==null || raw.trim().isEmpty()) return null;
        if(raw.length()>1200) return memoryCommand(raw)?Decision.answer("Для записи нужна короткая фраза."):null;
        String text=raw.trim(), s=plain(text);
        String exact=ConversationRules.answer(text);
        if(exact!=null) {
            Entry basis=mode==OFF?null:entries.get("время на сборы");
            if(basis!=null && exact.equals("Сколько минут оставить на сборы?")) {
                String calculated=ConversationRules.answer(text,basis.value);
                if(!calculated.equals(exact)) return new Decision(calculated,basis,false);
            }
            return Decision.answer(exact);
        }
        Matcher m=SAVE.matcher(text);
        boolean save=m.matches();
        boolean from=s.matches("(?:а )?(?:ты )?откуда (?:ты )?(?:это )?(?:знаешь|узнала|взяла|помнишь)(?: это)?|когда я (?:это )?(?:говорил|писал)[а]?|покажи источник");
        boolean list=s.matches("что (?:ты )?(?:обо мне )?(?:запомнила|помнишь|знаешь)(?: обо мне)?|покажи (?:свою )?память");
        boolean forget=s.matches("(?:забудь|удали из памяти)(?: .*)?");
        boolean lookup=s.matches("(?:что (?:ты )?(?:помнишь|запомнила) (?:о |про )?.+|(?:вспомни|напомни из памяти|покажи из памяти) .+)");
        boolean deny=s.matches("(?:не запоминай|не сохраняй в памяти|не надо запоминать)(?:[ ,:].*)?");
        if(deny) return Decision.answer("Оставлю это за пределами памяти.");
        boolean everyday=PERSONAL_EVENT.matcher(s).matches();
        String missingEvent="Такого события я не фиксировала. Точной записи у меня нет.";
        if(mode==OFF && everyday) return Decision.answer(missingEvent);
        if(mode==OFF) return save||list||from||forget||lookup ? Decision.answer("Личная память выключена. Управлять записями можно в разделе «Конфиденциальность».") : null;
        if(from) {
            if(previous==null || entries.get(previous.key)==null || entries.get(previous.key).time!=previous.time
                    || !entries.get(previous.key).quote.equals(previous.quote))
                return Decision.answer("Не могу связать прошлый ответ с конкретной записью. Не буду придумывать источник.");
            return new Decision(previous.source(),previous,false);
        }
        if(list) return Decision.answer(entries.isEmpty()?"Пока ничего не записала.":"Помню такие темы — "+String.join(", ",entries.keySet())+". Про какую рассказать?");
        if(forget) {
            String key=s.replaceFirst("^(?:забудь|удали из памяти) *(?:про |о |об )?","").trim();
            if(key.equals("это") && previous!=null && entries.get(previous.key)!=null &&
                    entries.get(previous.key).time==previous.time && entries.get(previous.key).quote.equals(previous.quote)) key=previous.key;
            if(key.equals("сборы") || key.equals("на сборы")) key="время на сборы";
            if(key.equals("дорогу на работу")) key="дорога на работу";
            if(key.equals("мой любимый цвет")) key="любимый цвет";
            if(key.equals("мой любимый напиток")) key="любимый напиток";
            if(key.equals("мое имя")) key="обращение";
            if(key.equals("все") || key.isEmpty()) return Decision.answer("Чтобы очистить все записи, открой «Конфиденциальность» → «Личная память».");
            if(text.contains("?") || !entries.containsKey(key)) return Decision.answer("Ничего не удалила. Назови точную тему из списка «Что ты помнишь обо мне?».");
            entries.remove(key);
            return new Decision("Убрала запись из памяти. Обычная история чата останется.",null,true);
        }
        boolean eligible=!save && safe(text);
        boolean newHabit=eligible && habit(s);
        if(eligible) {
            Matcher stopped=STOPPED.matcher(s);
            boolean retraction=stopped.matches();
            String changedKey=retraction ? stoppedKey(stopped)
                    : newHabit && (s.startsWith("теперь ") || s.startsWith("я теперь ")) ? topic(s) : null;
            if(retraction && changedKey==null)
                return Decision.answer("Не могу однозначно связать это с записью. Уточни, какой маршрут изменился. Ничего не меняла.");
            if(changedKey!=null && entries.containsKey(changedKey)) {
                if(mode==ASK) return Decision.answer("Обновить запись «"+changedKey+"»? Для подтверждения напиши «Поправка, "
                        +changedKey+" — "+s+"». Пока оставила прежнюю запись.");
                if(retraction) {
                    Entry correction=new Entry(changedKey,text,text,now);
                    entries.put(changedKey,correction);
                    return new Decision("Записала, что так больше не ездишь. Как теперь добираешься?",correction,true);
                }
            }
        }
        if(save || (mode==HABITS && newHabit)) {
            if(save && text.contains("?")) return Decision.answer("Это вопрос? Пока не записываю.");
            if(!safe(save ? m.group(2).trim() : text) || text.length()>210 || text.contains("\n") || text.contains("\r"))
                return Decision.answer("Не записала. Дай короткий факт без команд, цитат и секретов.");
            String body=save ? m.group(2).trim() : text;
            String k=topic(plain(body)), v=body;
            Matcher kv=PAIR.matcher(body);
            if(kv.matches()){
                k=norm(kv.group(1));v=kv.group(2).trim();
                String canonical=topic(k);
                if(canonical!=null) k=canonical;
                if(k.equals("сборы") || k.equals("на сборы")) k="время на сборы";
            }
            if (k!=null && k.matches(".*(?<![\\p{L}\\p{N}_])(?:пример|цитата|если|возможно|наверное)(?![\\p{L}\\p{N}_]).*"))
                return Decision.answer("Не записала. Уточни, какой факт твой.");
            if(k==null || !safe(k) || !safe(v) || k.equals("все") || k.equals("это") || v.length()>138)
                return Decision.answer("Как назовём эту запись? Например, «запомни, любимый цвет — мятный».");
            if (save && norm(m.group(1)).equals("поправка") && !entries.containsKey(k))
                return Decision.answer("Не нашла такой записи. Если нужно сохранить новый факт, скажи «запомни».");
            if (!entries.containsKey(k) && entries.size()>=LIMIT)
                return Decision.answer("Память заполнена. В «Конфиденциальности» можно убрать ненужную запись.");
            boolean corrected=entries.containsKey(k);
            Entry item=new Entry(k,v,text,now);
            entries.put(k,item);
            return new Decision(corrected ? "Поправку приняла. Теперь помню «"+v+"»."
                    : "Запомнила. «"+v+"».",item,true);
        }
        String key=match(s);
        if (s.matches(".*(?<![\\p{L}\\p{N}_])(?:не используй|не вспоминай|без памяти|не рассказывай)(?![\\p{L}\\p{N}_]).*")) return null;
        boolean question=s.matches("(?:а )?(?:как|какой|какая|какие|каким|какое|на чем|сколько|где|что|во сколько|когда|чем|кто) .*");
        // Only answer from a user label when the entire question names that subject.
        // A request for advice merely mentioning the label must not turn into a lookup.
        String subject=s.replaceFirst("^(?:а )?(?:како[йе]|какая|какие|где|кто|что|как называется|напомни(?: мне)?) "
                +"(?:(?:у меня|мой|моя|мое|мои) )?","");
        boolean direct=key!=null && ((s.equals(key) && text.endsWith("?"))
                || (!s.equals(subject) && (subject.equals(key) || subject.equals(key+" у меня"))));
        if(!lookup && !direct && everyday) return Decision.answer(missingEvent);
        if (lookup || direct || (question && topic(s)!=null && s.matches(".*(?<![\\p{L}\\p{N}_])(?:я|меня|мне|мои|мой|моя|моем|мою|мое)(?![\\p{L}\\p{N}_]).*")
                && !s.matches(".*(?:сегодня|завтра|посоветуй|проверить|почему|зачем|лучше|помоги|выбрать|перед выходом|сколько мне осталось|успею).*"))) {
            if(key==null) return Decision.answer("Про это у меня нет точной записи. Напомнишь?");
            Entry e=entries.get(key);
            return new Decision("В твоём сообщении про «"+key+"» — «"+e.value+"».",e,false);
        }
        if (!ConversationRules.afterChange(text).equals(text)) return null;
        if (key==null || text.length()>600 || s.matches(".*(?<![\\p{L}\\p{N}_])(?:забудь|забыть|не используй|заново|не вспоминай|на самом деле|поправка|передумал|больше не|теперь|сегодня|вместо|ошиблась|без памяти)(?![\\p{L}\\p{N}_]).*")) return null;
        if(!(question || s.matches("(?:помоги|подскажи|посоветуй|собираюсь|напомни|я собираюсь|планирую|прикинь|стоит ли) .*")))return null;
        if(STOPPED.matcher(plain(entries.get(key).value)).matches())
            return Decision.answer("Знаю только, что прежний маршрут изменился. Как теперь добираешься?");
        return new Decision(null,entries.get(key),false);
    }

    String encode() {
        Map<String,Object> data=new LinkedHashMap<>();
        data.put("v",1);data.put("mode",mode);
        List<Object> rows=new ArrayList<>();
        for(Entry e:entries.values()) {
            Map<String,Object> r=new LinkedHashMap<>();
            r.put("key",e.key);r.put("value",e.value);r.put("quote",e.quote);r.put("time",e.time);rows.add(r);
        }
        data.put("rows",rows);
        return MiniJson.write(data);
    }
    PersonalNotes copy() {
        PersonalNotes other=new PersonalNotes();
        other.mode=mode;
        other.entries.putAll(entries);
        return other;
    }
    static PersonalNotes decode(String json) {
        PersonalNotes n=new PersonalNotes();
        Map<String,Object> data=MiniJson.obj(MiniJson.parse(json));
        if(data==null || !Long.valueOf(1).equals(data.get("v")) || !(data.get("mode") instanceof Long)) throw new IllegalArgumentException();
        long mode=(Long)data.get("mode");
        if(mode<OFF || mode>HABITS) throw new IllegalArgumentException();
        List<Object> rows=MiniJson.arr(data,"rows");
        if(rows==null || rows.size()>LIMIT) throw new IllegalArgumentException();
        for(Object o:rows) {
            Map<String,Object> r=MiniJson.obj(o);
            String k=MiniJson.str(r,"key"),v=MiniJson.str(r,"value"),q=MiniJson.str(r,"quote");
            if(!safe(k)||!safe(v)||q==null||q.length()>210||!(r.get("time") instanceof Long)||n.entries.containsKey(k))
                throw new IllegalArgumentException();
            long time=(Long)r.get("time");
            // Revalidate the original typed words before accepting a persisted record.
            PersonalNotes check=new PersonalNotes();check.mode=HABITS;
            // The previous value is deliberately absent. Validate the replacement as a standalone fact.
            String source=q.replaceFirst("(?iu)^((?:мята[, ]+)?)поправка(?=[: ,—])","$1запомни");
            // A short retraction depended on the previous transport, now superseded.
            // Revalidate its narrow grammar and verbatim value, never recreate the old route.
            Matcher stopped=STOPPED.matcher(plain(q));
            if(stopped.matches() && safe(q) && q.equals(v)
                    && (COMMUTE.equals(k) || (TRANSPORT.equals(k) && stopped.group(1)==null))) {
                n.entries.put(k,new Entry(k,v,q,time));
                continue;
            }
            check.decide(source,null,time);
            Entry e=check.entries.get(k);
            if(e==null || !v.equals(e.value))throw new IllegalArgumentException();
            n.entries.put(k,new Entry(k,v,q,time));
        }
        n.mode=(int)mode;
        return n;
    }
}
