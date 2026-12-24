package app.contouros.home;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pure catalog of assistant actions and parser for model tool calls (host-testable). */
final class ToolCatalog {
    static final class Call {
        final String name;
        final Map<String, Object> args;
        final String id;
        Call(String name, Map<String, Object> args, String id) { this.name = name; this.args = args; this.id = id; }
    }

    static final class Parsed {
        final String text;
        final List<Call> calls;
        Parsed(String text, List<Call> calls) { this.text = text; this.calls = calls; }
    }

    // name -> {description, parameters JSON schema}
    private static final Map<String, String[]> TOOLS = new LinkedHashMap<>();
    static {
        add("set_timer", "Поставить таймер на N минут", "{\"minutes\":{\"type\":\"integer\",\"description\":\"1..1440\"},\"label\":{\"type\":\"string\"}}", "minutes");
        add("set_alarm", "Поставить будильник на время HH:MM", "{\"time\":{\"type\":\"string\",\"description\":\"HH:MM, 24ч\"},\"label\":{\"type\":\"string\"}}", "time");
        add("set_reminder", "Напомнить через N минут текстом", "{\"minutes\":{\"type\":\"integer\"},\"text\":{\"type\":\"string\"}}", "minutes,text");
        add("do_not_disturb", "Только узнать текущий режим «Не беспокоить» в Android", "{}", "");
        add("wifi", "Включить или выключить Wi-Fi", "{\"state\":{\"type\":\"string\",\"enum\":[\"on\",\"off\"]}}", "state");
        add("bluetooth", "Включить или выключить Bluetooth", "{\"state\":{\"type\":\"string\",\"enum\":[\"on\",\"off\"]}}", "state");
        add("brightness", "Яркость экрана 0..100 или авто", "{\"level\":{\"type\":\"integer\",\"description\":\"0..100\"},\"auto\":{\"type\":\"boolean\"}}", "");
        add("flashlight", "Фонарик", "{\"state\":{\"type\":\"string\",\"enum\":[\"on\",\"off\"]}}", "state");
        add("volume", "Громкость медиа 0..100 или шаг up/down/mute", "{\"level\":{\"type\":\"integer\",\"description\":\"0..100\"},\"step\":{\"type\":\"string\",\"enum\":[\"up\",\"down\",\"mute\"]}}", "");
        add("media", "Управление музыкой: next, prev, pause, play", "{\"action\":{\"type\":\"string\",\"enum\":[\"next\",\"prev\",\"pause\",\"play\"]}}", "action");
        add("battery_saver", "Экономия заряда", "{\"state\":{\"type\":\"string\",\"enum\":[\"on\",\"off\"]}}", "state");
        add("adblock", "Системная блокировка рекламы (Private DNS)", "{\"state\":{\"type\":\"string\",\"enum\":[\"on\",\"off\"]},\"provider\":{\"type\":\"string\",\"enum\":[\"adguard\",\"mullvad\"]}}", "state");
        add("vpn_tethering", "Раздача VPN через точку доступа", "{\"state\":{\"type\":\"string\",\"enum\":[\"on\",\"off\"]}}", "state");
        add("open_app", "Открыть приложение по названию", "{\"name\":{\"type\":\"string\"}}", "name");
        add("open_settings", "Открыть раздел настроек", "{\"page\":{\"type\":\"string\",\"enum\":[\"main\",\"wifi\",\"bluetooth\",\"battery\",\"display\",\"sound\",\"apps\",\"notifications\",\"storage\"]}}", "page");
        add("screen_time", "Сколько сегодня экранного времени и топ приложений", "{}", "");
        add("notifications_summary", "Кратко пересказать свежие уведомления", "{}", "");
        add("device_status", "Заряд, сеть, память, ближайший будильник", "{}", "");
        add("open_setup_wizard", "Открыть экран первичной настройки MintGlitchØS заново", "{\"category\":{\"type\":\"string\"}}", "");
        add("configure_system", "Изменить системную настройку MintGlitchØS (3 выбора: quality/familiar/custom)", "{\"category\":{\"type\":\"string\"},\"option\":{\"type\":\"string\"}}", "category");
        add("widget_manage", "Добавить/убрать специфичный виджет на рабочий стол или записать заметку", "{\"action\":{\"type\":\"string\",\"enum\":[\"add\",\"remove\",\"list\",\"note\"]},\"widget\":{\"type\":\"string\"},\"text\":{\"type\":\"string\"}}", "action");
        add("power_mode", "Настроить аппаратную мощность CPU (auto/max/balanced/eco), глобально или для приложения", "{\"mode\":{\"type\":\"string\",\"enum\":[\"auto\",\"max\",\"balanced\",\"eco\"]},\"app\":{\"type\":\"string\"}}", "mode");
        add("vpn_route", "Умный VPN и обход по приложениям: on, off, add_app, remove_app, status", "{\"action\":{\"type\":\"string\",\"enum\":[\"on\",\"off\",\"add_app\",\"remove_app\",\"status\"]},\"app\":{\"type\":\"string\"}}", "action");
        add("open_console", "Открыть встроенную консоль", "{}", "");
        add("open_games", "Игры с Мятой", "{}", "");
    }

    private static void add(String name, String desc, String props, String required) {
        TOOLS.put(name, new String[]{desc, props, required});
    }

    static List<String> names() { return new ArrayList<>(TOOLS.keySet()); }
    static boolean known(String name) { return TOOLS.containsKey(name); }

    /** OpenAI-compatible "tools" array JSON. */
    static String openAiToolsJson() {
        StringBuilder b = new StringBuilder("[");
        boolean first = true;
        for (Map.Entry<String, String[]> e : TOOLS.entrySet()) {
            if (!first) b.append(',');
            first = false;
            b.append("{\"type\":\"function\",\"function\":{\"name\":").append(MiniJson.quote(e.getKey()))
                    .append(",\"description\":").append(MiniJson.quote(e.getValue()[0]))
                    .append(",\"parameters\":{\"type\":\"object\",\"properties\":").append(e.getValue()[1]);
            String req = e.getValue()[2];
            b.append(",\"required\":[");
            if (!req.isEmpty()) {
                String[] parts = req.split(",");
                for (int k = 0; k < parts.length; k++) { if (k > 0) b.append(','); b.append(MiniJson.quote(parts[k])); }
            }
            b.append("]}}}");
        }
        return b.append(']').toString();
    }

    /** Compact tool list for the slow on-device model (short prompt = faster prefill). */
    static String compactToolsBlock() {
        StringBuilder b = new StringBuilder("\nТы можешь управлять телефоном. Чтобы выполнить действие, добавь в ответ строку "
                + "<tool_call>{\"name\":\"ИМЯ\",\"arguments\":{...}}</tool_call>. Действия:");
        for (Map.Entry<String, String[]> e : TOOLS.entrySet()) {
            b.append("\n- ").append(e.getKey()).append('(');
            Map<String, Object> props = MiniJson.obj(MiniJson.parse(e.getValue()[1]));
            boolean first = true;
            for (String k : props.keySet()) { if (!first) b.append(", "); first = false; b.append(k); }
            b.append("): ").append(e.getValue()[0]);
        }
        return b.append("\nВыполняй сразу, без переспрашиваний, если просьба понятна.").toString();
    }

    /** Qwen3 native tool block for the local model system prompt. */
    static String qwenToolsBlock() {
        StringBuilder b = new StringBuilder("\n\n# Tools\n\nYou may call one or more functions to assist with the user query.\n\n"
                + "You are provided with function signatures within <tools></tools> XML tags:\n<tools>\n");
        Object tools = MiniJson.parse(openAiToolsJson());
        for (Object t : MiniJson.arr(tools)) b.append(MiniJson.write(MiniJson.obj(MiniJson.obj(t), "function"))).append('\n');
        b.append("</tools>\n\nFor each function call, return a json object with function name and arguments within "
                + "<tool_call></tool_call> XML tags:\n<tool_call>\n{\"name\": <function-name>, \"arguments\": <args-json-object>}\n</tool_call>");
        return b.toString();
    }

    /** Extracts <tool_call>{...}</tool_call> blocks from local model text; unknown tools are dropped. */
    static Parsed parseQwen(String raw) {
        if (raw == null) return new Parsed("", Collections.emptyList());
        List<Call> calls = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        int pos = 0;
        while (true) {
            int start = raw.indexOf("<tool_call>", pos);
            if (start < 0) { text.append(raw.substring(pos)); break; }
            text.append(raw, pos, start);
            int end = raw.indexOf("</tool_call>", start);
            String body = raw.substring(start + 11, end < 0 ? raw.length() : end).trim();
            Call c = toCall(body, "local_" + calls.size());
            if (c != null) calls.add(c);
            if (end < 0) break;
            pos = end + 12;
        }
        return new Parsed(text.toString().trim(), calls);
    }

    static Call toCall(String json, String id) {
        try {
            Map<String, Object> m = MiniJson.obj(MiniJson.parse(json));
            String name = MiniJson.str(m, "name");
            if (name == null || !known(name)) return null;
            Object a = m.get("arguments");
            Map<String, Object> args = a instanceof String ? MiniJson.obj(MiniJson.parse((String) a)) : MiniJson.obj(a);
            return new Call(name, args == null ? new LinkedHashMap<>() : args, id);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Text shown while streaming: never display raw tool markup. */
    static String visiblePartial(String partial) {
        if (partial == null) return "";
        int k = partial.indexOf("<tool_call>");
        return (k < 0 ? partial : partial.substring(0, k)).trim();
    }

    static int intArg(Map<String, Object> a, String k, int def) {
        Object v = a.get(k);
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) { try { return Integer.parseInt(((String) v).trim()); } catch (NumberFormatException ignored) { } }
        return def;
    }

    static String strArg(Map<String, Object> a, String k) {
        Object v = a.get(k);
        return v == null ? null : String.valueOf(v).trim();
    }

    /** Parses "HH:MM" -> minutes of day, or -1. */
    static int clock(String hhmm) {
        if (hhmm == null || !hhmm.matches("\\d{1,2}[:.]\\d{2}")) return -1;
        String[] p = hhmm.split("[:.]");
        int h = Integer.parseInt(p[0]), m = Integer.parseInt(p[1]);
        return h < 24 && m < 60 ? h * 60 + m : -1;
    }

    /** Pure host-testable line parser supporting 0.0.0.0/127.0.0.1/:: hosts & domain-only lists. */
    static String extractHostDomain(String rawLine) {
        if (rawLine == null) return null;
        int hash = rawLine.indexOf('#');
        String line = (hash >= 0 ? rawLine.substring(0, hash) : rawLine).trim();
        if (line.isEmpty()) return null;
        String[] parts = line.split("\\s+");
        String host = parts.length == 1 ? parts[0] : parts[1];
        if (parts.length >= 2) {
            String ip = parts[0];
            if (!"0.0.0.0".equals(ip) && !"127.0.0.1".equals(ip) && !"::".equals(ip) && !"::1".equals(ip)) return null;
        }
        host = host.toLowerCase(java.util.Locale.ROOT);
        if (host.length() < 3 || host.length() > 253 || host.indexOf('.') < 0) return null;
        if ("localhost".equals(host) || "localhost.localdomain".equals(host)
                || "ip6-localhost".equals(host) || "broadcasthost".equals(host)
                || "0.0.0.0".equals(host) || "127.0.0.1".equals(host)) return null;
        for (int i = 0; i < host.length(); i++) {
            char ch = host.charAt(i);
            if (!((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '.' || ch == '-' || ch == '_')) return null;
        }
        return host;
    }
}
