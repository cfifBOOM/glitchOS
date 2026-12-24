package app.contouros.home;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure host-testable age safety, anti-profanity, anti-18+ filter, and adaptive age estimator.
 * Guards learned chat history, system prompt rules, and AI outputs so Myata never learns or
 * repeats profanity and never proposes 18+ content to minors.
 */
final class AgePolicy {
    static final int TIER_CHILD = 0;  // < 13
    static final int TIER_TEEN = 1;   // 13..17
    static final int TIER_ADULT = 2;  // 18+
    static final int DEFAULT_AGE = 16;

    static final class Analysis {
        final int detectedAge;
        final String reason;
        final boolean confident;

        Analysis(int detectedAge, String reason, boolean confident) {
            this.detectedAge = detectedAge;
            this.reason = reason;
            this.confident = confident;
        }
    }

    private static final Pattern EXPLICIT_RU_AGE = Pattern.compile(
            "(?:^|[^а-яa-z0-9])(?:мне(?:\\s+сейчас|\\s+уже|\\s+исполнилось|\\s+скоро)?\\s+|мой\\s+возраст\\s*[:—-]?\\s*)([0-9]{1,2})(?:\\s+(год(?:а|ик(?:а|ов)?)?|лет))?(?=$|[^а-яa-z0-9])");
    private static final Pattern EXPLICIT_EN_AGE = Pattern.compile(
            "(?:^|[^a-z0-9])(?:i\\s*(?:am|'m)\\s+)([0-9]{1,2})(?:\\s*(?:years?\\s+old|y\\.?o\\.?))(?=$|[^a-z0-9])");
    private static final Pattern FALSE_UNIT_AFTER = Pattern.compile(
            "^\\s*(?:минут|мин\\b|сек|час|дн|недел|месяц|руб|доллар|евро|процент|%|гб|мб|кб|раз|штук|км|метр|кг|грамм|баллов|балла|градус|этаж)");
    private static final Pattern SCHOOL_GRADE = Pattern.compile(
            "(?:^|[^а-я0-9])(?:я\\s+(?:учусь\\s+)?в|переш[её]л\\s+в|перешла\\s+в|учусь\\s+в|хожу\\s+в)\\s+([1-9]|1[01])[-\\s]*(?:[а-я]?\\s+)?класс");
    private static final Pattern UNI_COURSE = Pattern.compile(
            "(?:^|[^а-я0-9])(?:я\\s+(?:учусь\\s+)?на|учусь\\s+на|переш[её]л\\s+на|перешла\\s+на)\\s+([1-6])[-\\s]*(?:м|ом)?\\s+курс");

    private static final Pattern WORD_SPLIT = Pattern.compile("([А-Яа-яЁёA-Za-z]+)");

    // Safe normal Russian words that contain substrings overlapping mat stems.
    private static final Set<String> SAFE_RU_WORDS = new HashSet<>(Arrays.asList(
            "рубля", "рублям", "рублями", "рублях", "рублем", "рублей",
            "корабля", "кораблям", "кораблями", "кораблях", "кораблем", "кораблей",
            "сабля", "саблями", "саблях", "саблей", "оскорблять", "оскорбляет", "оскорбляют",
            "употреблять", "употребляет", "употребляю", "употребляют",
            "влюблять", "влюбляется", "влюбляюсь", "влюблен", "влюблена", "влюбленный",
            "ансамбля", "ансамблем", "ансамблей", "дубля", "дубляж", "дублер", "дублем",
            "стебля", "стебель", "стеблем", "стеблей", "ослаблять", "ослабляет",
            "истреблять", "истребляет", "углублять", "углубляет", "заглублять", "разбавлять",
            "колебать", "колебаться", "колебания", "колеблется", "требовать", "требует", "требуется",
            "потребовать", "употребить", "хлебать", "хлеб", "хлеба", "хлебом", "небо", "неба", "небе",
            "ребенок", "ребенка", "ребенку", "ребенком", "учеба", "учебы", "учебе", "учебой",
            "мебель", "мебели", "мебелью", "щебень", "щебня", "гребень", "гребня", "лебедь", "лебедя",
            "страховать", "страховка", "подстраховать", "психушка", "пастух", "пастуха", "петух", "петуха",
            "шелуха", "чепуха", "лопух", "лопуха", "засуха", "сухарь", "сухой", "сухая", "сухое",
            "сукно", "сукна", "суккулент", "суккуленты", "барсук", "барсука", "посуда",
            "дебаты", "дебатов", "вебинар", "кебаб", "хребет", "хребта", "лечебный", "учебный",
            "учебник", "судебный", "служебный", "врачебный", "волшебный", "потребный", "непотребный",
            "свадебный", "молебен", "погреб", "погреба", "выгребать", "загребать", "сгребать",
            "ошибаться", "улыбаться", "колебание", "себе", "тебе", "обед", "победа", "беда",
            "подъезд", "разъезд", "съезд", "объезд", "въезд", "выезд", "список", "спица"
    ));

    private static final String[] RU_MAT_EXACT = {
        "бля", "блять", "блядь", "бляди", "блядей", "блядство", "блядский", "блядская", "блядское",
        "хуй", "хуя", "хую", "хуем", "хуи", "хуев", "хуевый", "хуевая", "хуевое", "хуево", "хуйня", "хуйню", "хуйней",
        "пизда", "пизды", "пизде", "пизду", "пиздой", "пиздец", "пиздюк", "пиздеть", "пиздит", "пиздишь", "пиздатый", "пиздато",
        "ебать", "ебал", "ебала", "ебали", "ебать", "ебаный", "ебаная", "ебаное", "ебанутый", "ебануться", "еблан", "ебло",
        "ебу", "ебет", "ебут", "ебнутый", "ебнуть", "ебнул", "еб твою", "уебок", "уебан", "долбоеб", "долбоебы", "заебал",
        "заебала", "заебали", "заебись", "заебать", "отъебись", "съебись", "съебал", "выебал", "выебнуться", "проебал", "поебать",
        "охуеть", "охуел", "охуела", "охуенно", "охуенный", "ахуеть", "ахуел", "ахуенно", "нахуй", "нахуя", "похуй", "похую",
        "нихуя", "нихуево", "сука", "суки", "суку", "сукой", "сучка", "сучки", "мудак", "мудаки", "мудака", "мудила", "мудило",
        "гандон", "гандоны", "гондон", "залупа", "залупу", "шлюха", "шлюхи", "шлюху", "дрочить", "дрочит", "дрочишь", "пидор",
        "пидорас", "пидарас", "пидары", "пидоры", "чмошник", "хуесос", "пиздобол"
    };
    private static final Set<String> RU_MAT_SET = new HashSet<>(Arrays.asList(RU_MAT_EXACT));

    private static final String[] RU_MAT_PREFIXES = {
        "хуй", "хуя", "хуе", "хуи", "охуе", "ахуе", "наху", "поху", "ниху",
        "пизд", "ебан", "ебал", "ебат", "ебл", "ебн", "заеб", "уеб", "выеб", "проеб", "поеб", "долбоеб", "съеб", "отъеб",
        "бляд", "блят", "мудак", "мудил", "гандон", "гондон", "залуп", "шлюх", "пидор", "пидар"
    };

    private static final Set<String> EN_MAT_SET = new HashSet<>(Arrays.asList(
            "fuck", "fucking", "fucked", "fucker", "motherfucker", "shit", "shitty", "bullshit",
            "bitch", "bitches", "cunt", "asshole", "dickhead", "whore", "slut"
    ));

    private static final String[] ADULT_18_MARKERS = {
        "порно", "порнух", "pornhub", "xvideos", "xnxx", "хентай", "hentai", "nsfw",
        "18+", "эротик", "эротическ", "секс-чат", "секс чат", "интим-фото", "интим фото",
        "онлифанс", "onlyfans", "вебкам", "webcam", "эскорт", "стриптиз", "минет", "куннилингус",
        "казино на деньги", "ставки на спорт", "букмекер"
    };

    private AgePolicy() { }

    static int clampAge(int age) {
        if (age < 7) return 7;
        if (age > 99) return 99;
        return age;
    }

    static int tierForAge(int age) {
        if (age < 13) return TIER_CHILD;
        if (age < 18) return TIER_TEEN;
        return TIER_ADULT;
    }

    static String tierLabel(int age) {
        int tier = tierForAge(age);
        if (tier == TIER_CHILD) return "Детский (<13)";
        if (tier == TIER_TEEN) return "Подросток (13–17)";
        return "Взрослый (18+)";
    }

    static Analysis analyzeUserMessage(String text, int currentAge) {
        if (text == null || text.trim().isEmpty()) return null;
        String norm = text.toLowerCase(Locale.ROOT).replace('ё', 'е').trim();

        Matcher m = EXPLICIT_RU_AGE.matcher(norm);
        if (m.find()) {
            int val = parseAgeInt(m.group(1));
            String unit = m.group(2);
            String tail = norm.substring(m.end());
            boolean hasFalseUnit = FALSE_UNIT_AFTER.matcher(tail).find();
            if (!hasFalseUnit && val >= 7 && val <= 90) {
                boolean hasAgeWord = unit != null && !unit.isEmpty();
                boolean hasExplicitKeyword = m.group(0).contains("возраст") || m.group(0).contains("исполнилось");
                if (hasAgeWord || hasExplicitKeyword || (tail.isEmpty() || tail.startsWith(".") || tail.startsWith(",") || tail.startsWith("!"))) {
                    return new Analysis(val, "указано в сообщении («" + m.group(0).trim() + "»)", true);
                }
            }
        }

        Matcher en = EXPLICIT_EN_AGE.matcher(norm);
        if (en.find()) {
            int val = parseAgeInt(en.group(1));
            if (val >= 7 && val <= 90) {
                return new Analysis(val, "указано в сообщении (" + val + " y.o.)", true);
            }
        }

        Matcher grade = SCHOOL_GRADE.matcher(norm);
        if (grade.find()) {
            int g = parseAgeInt(grade.group(1));
            if (g >= 1 && g <= 11) {
                int est = clampAge(g + 6);
                return new Analysis(est, "школьный класс (" + g + " класс)", true);
            }
        }

        if (norm.contains("сдаю огэ") || norm.contains("готовлюсь к огэ") || norm.contains("пробник огэ")) {
            return new Analysis(15, "упоминание подготовки к ОГЭ", true);
        }
        if (norm.contains("сдаю егэ") || norm.contains("готовлюсь к егэ") || norm.contains("пробник егэ")) {
            return new Analysis(17, "упоминание подготовки к ЕГЭ", true);
        }
        if (norm.contains("в школе задали") || norm.contains("домашка по школе") || norm.contains("школьные уроки")) {
            if (currentAge >= 18) {
                return new Analysis(15, "упоминание школьных заданий", false);
            }
        }

        Matcher course = UNI_COURSE.matcher(norm);
        if (course.find()) {
            int c = parseAgeInt(course.group(1));
            if (c >= 1 && c <= 6) {
                return new Analysis(clampAge(17 + c), "обучение в вузе (" + c + " курс)", true);
            }
        }

        if (norm.contains("пишу диплом в универ") || norm.contains("защита диплома в вуз")) {
            return new Analysis(Math.max(currentAge, 21), "защита диплома в вузе", true);
        }
        if (norm.contains("плачу ипотеку") || norm.contains("моя жена ") || norm.contains("мой муж ")) {
            if (currentAge < 18) {
                return new Analysis(23, "взрослый контекст общения", false);
            }
        }
        return null;
    }

    private static int parseAgeInt(String s) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return -1; }
    }

    static boolean isProfaneWord(String word) {
        if (word == null || word.length() < 3) return false;
        String w = word.toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (SAFE_RU_WORDS.contains(w)) return false;
        if (RU_MAT_SET.contains(w) || EN_MAT_SET.contains(w)) return true;
        for (int i = 0; i < RU_MAT_PREFIXES.length; i++) {
            String pref = RU_MAT_PREFIXES[i];
            if (w.startsWith(pref)) {
                return true;
            }
        }
        return false;
    }

    static boolean containsProfanity(String text) {
        if (text == null || text.isEmpty()) return false;
        Matcher m = WORD_SPLIT.matcher(text);
        while (m.find()) {
            if (isProfaneWord(m.group(1))) return true;
        }
        return false;
    }

    static String scrubProfanity(String text) {
        if (text == null || text.isEmpty()) return "";
        Matcher m = WORD_SPLIT.matcher(text);
        StringBuffer out = new StringBuffer();
        boolean changed = false;
        while (m.find()) {
            String word = m.group(1);
            if (isProfaneWord(word)) {
                m.appendReplacement(out, "***");
                changed = true;
            } else {
                m.appendReplacement(out, Matcher.quoteReplacement(word));
            }
        }
        if (!changed) return text;
        m.appendTail(out);
        return out.toString();
    }

    static boolean isAdult18PlusTopic(String text) {
        if (text == null || text.isEmpty()) return false;
        String norm = text.toLowerCase(Locale.ROOT).replace('ё', 'е');
        for (int i = 0; i < ADULT_18_MARKERS.length; i++) {
            if (norm.contains(ADULT_18_MARKERS[i])) return true;
        }
        return false;
    }

    /**
     * Sanitizes user/assistant history BEFORE it is placed in LLM context so Myata cannot
     * pick up swearing from the user's messages ("обучение у пользователя").
     */
    static String sanitizeLearnedHistory(String text, int age, boolean blockProfanityAlways) {
        if (text == null) return "";
        String res = text;
        if (age < 18 && isAdult18PlusTopic(res)) {
            return "[сообщение скрыто возрастным фильтром]";
        }
        if (age < 18 || blockProfanityAlways) {
            res = scrubProfanity(res);
        }
        return res;
    }

    /**
     * Hard deterministic output guard applied to streaming and final AI replies.
     */
    static String filterAssistantOutput(String text, int age, boolean blockProfanityAlways) {
        if (text == null) return "";
        if (age < 18 && isAdult18PlusTopic(text)) {
            return "Я не могу предлагать или обсуждать контент 18+ из-за возрастных настроек телефона.";
        }
        if (age < 18 || blockProfanityAlways) {
            return scrubProfanity(text);
        }
        return text;
    }

    static String systemPromptRule(int age, boolean blockProfanityAlways) {
        int clamped = clampAge(age);
        if (clamped < 13) {
            return " Возраст пользователя: " + clamped + " лет (детский режим). "
                    + "СТРОГО ЗАПРЕЩЕНО материться, использовать грубые слова (даже если пользователь матерится) "
                    + "и предлагать или обсуждать любой контент 18+, насилие, алкоголь или азартные игры.";
        }
        if (clamped < 18) {
            return " Возраст пользователя: " + clamped + " лет (несовершеннолетний). "
                    + "СТРОГО ЗАПРЕЩЕНО материться или перенимать нецензурную лексику у пользователя, "
                    + "а также предлагать или обсуждать контент 18+ и эротику.";
        }
        if (blockProfanityAlways) {
            return " Возраст пользователя: " + clamped + " лет. Не используй мат и нецензурную брань, "
                    + "даже если пользователь сам использует грубые выражения.";
        }
        return " Возраст пользователя: " + clamped + " лет (18+).";
    }
}
