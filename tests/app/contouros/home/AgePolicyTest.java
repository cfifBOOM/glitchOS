package app.contouros.home;

public final class AgePolicyTest {
    public static void main(String[] args) {
        // 1. Profanity detection & scrubbing
        if (!AgePolicy.containsProfanity("это пиздец какой-то"))
            throw new AssertionError("Russian mat must be detected");
        if (!AgePolicy.containsProfanity("что за хрень, блять"))
            throw new AssertionError("Russian mat interjection must be detected");
        if (!AgePolicy.containsProfanity("what the fuck is this"))
            throw new AssertionError("English profanity must be detected");

        String scrubbed = AgePolicy.scrubProfanity("ну блять привет друг");
        if (scrubbed.contains("блять") || !scrubbed.contains("привет"))
            throw new AssertionError("Scrubbing failed: " + scrubbed);

        // 2. Zero false positives on normal Russian words
        String[] safeWords = {
            "Я купил хлеб за два рубля",
            "Огромный корабль и старый корабля парус",
            "Не нужно оскорблять и колебаться, ребенок идет на учебу",
            "Новая мебель и суккуленты у окна, рядом стебель и лебедь",
            "Обычная страховка, шелуха, пастух и петух"
        };
        for (String phrase : safeWords) {
            if (AgePolicy.containsProfanity(phrase)) {
                throw new AssertionError("False positive on safe Russian phrase: " + phrase);
            }
        }

        // 3. 18+ topic blocking for minors, allowed for adults (with profanity still scrubbed when enabled)
        String blocked = AgePolicy.filterAssistantOutput("Вот ссылка на порно сайт", 15, true);
        if (!blocked.contains("18+"))
            throw new AssertionError("Minor 18+ filter did not block: " + blocked);

        String histSafe = AgePolicy.sanitizeLearnedHistory("Ты вообще еблан или нет?", 16, true);
        if (histSafe.contains("еблан"))
            throw new AssertionError("Learned history must scrub user profanity: " + histSafe);

        // 4. Adaptive user age analysis (explicit, school grade, uni course, false-unit rejection)
        AgePolicy.Analysis a1 = AgePolicy.analyzeUserMessage("Привет, мне 15 лет", 20);
        if (a1 == null || a1.detectedAge != 15)
            throw new AssertionError("Failed explicit age extraction");

        AgePolicy.Analysis a2 = AgePolicy.analyzeUserMessage("Я учусь в 9 классе и сдаю огэ", 22);
        if (a2 == null || a2.detectedAge != 15)
            throw new AssertionError("Failed school grade extraction");

        AgePolicy.Analysis a3 = AgePolicy.analyzeUserMessage("Я на 3 курсе универа", 16);
        if (a3 == null || a3.detectedAge != 20)
            throw new AssertionError("Failed university course extraction");

        AgePolicy.Analysis falseUnit = AgePolicy.analyzeUserMessage("мне 15 минут ехать до дома", 21);
        if (falseUnit != null)
            throw new AssertionError("Must ignore 'мне 15 минут': got " + falseUnit.detectedAge);

        AgePolicy.Analysis falseMoney = AgePolicy.analyzeUserMessage("мне 20 рублей не хватает", 21);
        if (falseMoney != null)
            throw new AssertionError("Must ignore 'мне 20 рублей': got " + falseMoney.detectedAge);

        System.out.println("PASS: AgePolicy profanity/18+ guard, safe-word whitelist & adaptive age analysis");
    }
}
