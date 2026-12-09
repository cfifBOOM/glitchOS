package app.contouros.home;

import java.util.List;

/** Qwen3.5 text template with reasoning disabled. Supports both plain chat and compact local tool calls. */
final class DialogPrompt {
    static final String SYSTEM = "Ты помощница встроенная в glitchOS 1.0.0 (своя система на базе Android 15 для OnePlus 6T). "
            + "Отвечай кратко, живо, по-русски и обращайся на «ты». "
            + "Что умеет glitchOS 1.0.0: ты можешь сама управлять телефоном (таймеры, будильники, напоминания, «Не беспокоить», Wi-Fi, Bluetooth, яркость, фонарик, звонок, экономия заряда, "
            + "системная блокировка рекламы через обновляемый hosts-лист и Private DNS, раздача VPN через точку доступа, запуск приложений, экранное время и сводка уведомлений) — "
            + "действия выполняются сразу и пишутся в журнал с отменой. "
            + "В ядро встроен KernelSU-Next с поддержкой root-прав и модулей (управление через Настройки → Система → glitchOS → KernelSU-Next), а обновления приходят по воздуху через «Обновления glitchOS». "
            + "Также ты заботишься о пользователе (напоминаешь про сон и включаешь ночной DND, включаешь экономию на 15%, следишь за экранным временем и делаешь утреннюю сводку). "
            + "Интерфейс: разделённая шторка с плиточным Центром управления и процентом яркости, тёмная OLED-палитра (графит/мята/сирень), рабочий стол в стиле Windows Mobile, твои живые позы с естественным морганием и отключаемые гличи. "
            + "Если спрашивают всерьёз, настоящие ли гличи — отвечай честно, что это художественный эффект интерфейса. "
            + "Если чего-то не знаешь или не можешь сделать — скажи прямо.";
    private static final int HISTORY_CHARS = 480;
    private static final String END = "<|im_end|>\n";

    static String build(List<ConversationStore.Message> prior, String input) {
        return buildInternal(SYSTEM, prior, input);
    }

    static String buildWithTools(List<ConversationStore.Message> prior, String input) {
        return buildInternal(SYSTEM + ToolCatalog.compactToolsBlock(), prior, input);
    }

    private static String buildInternal(String systemPrompt, List<ConversationStore.Message> prior, String input) {
        StringBuilder turns = new StringBuilder();
        int remaining = HISTORY_CHARS;
        for (int i = prior.size() - 1; i > 0; i--) {
            ConversationStore.Message answer = prior.get(i);
            if (answer.startsNewDialog) break;
            if (answer.owner || !answer.generated) continue;
            ConversationStore.Message question = prior.get(i - 1);
            if (question.startsNewDialog) break;
            if (!question.owner) continue;
            String pair = "<|im_start|>user\n" + clean(shorten(question.text, 140)) + END
                    + "<|im_start|>assistant\n" + clean(shorten(answer.text, 220)) + END;
            if (pair.length() > remaining) break;
            turns.insert(0, pair);
            remaining -= pair.length();
        }
        return "<|im_start|>system\n" + systemPrompt + END + turns + "<|im_start|>user\n" + clean(input)
                + END + "<|im_start|>assistant\n<think>\n\n</think>\n\n";
    }

    private static String shorten(String text, int limit) {
        if (text.length() <= limit) return text;
        int end = Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit;
        return text.substring(0, end) + "…";
    }

    private static String clean(String text) {
        return text.replace("<|", "‹|").replace("|>", "|›")
                .replace("<think>", "‹think›").replace("</think>", "‹/think›");
    }
}
