package app.contouros.home;

import java.util.List;
import java.util.Map;

public final class AgentToolsTest {
    public static void main(String[] args) {
        // 1. MiniJson round-trip + unicode escapes
        Object parsed = MiniJson.parse("{\"ok\":true,\"n\":42,\"s\":\"Привет\\nмир\",\"arr\":[1,false,null]}");
        Map<String, Object> m = MiniJson.obj(parsed);
        if (!Boolean.TRUE.equals(m.get("ok")) || ((Number) m.get("n")).intValue() != 42)
            throw new AssertionError("MiniJson scalars failed");
        if (!"Привет\nмир".equals(MiniJson.str(m, "s")))
            throw new AssertionError("MiniJson string escape failed");
        String reEncoded = MiniJson.write(m);
        if (!"Привет\nмир".equals(MiniJson.str(MiniJson.obj(MiniJson.parse(reEncoded)), "s")))
            throw new AssertionError("MiniJson round-trip failed");

        // 2. ToolCatalog OpenAI schema parses as valid JSON with all 17 tools
        List<Object> schema = MiniJson.arr(MiniJson.parse(ToolCatalog.openAiToolsJson()));
        if (schema.size() != ToolCatalog.names().size() || schema.size() < 17)
            throw new AssertionError("Unexpected tool count: " + schema.size());
        if (!ToolCatalog.known("adblock") || !ToolCatalog.known("vpn_tethering") || !ToolCatalog.known("do_not_disturb"))
            throw new AssertionError("Required tools missing");

        if (ToolCatalog.known("ringer") || ToolCatalog.compactToolsBlock().contains("do_not_disturb(state"))
            throw new AssertionError("Models must not switch Android sound or DND modes");

        // 3. Qwen local tool call parsing + dropping unknown/hallucinated tools
        String raw = "Сейчас включу. <tool_call>{\"name\":\"wifi\",\"arguments\":{\"state\":\"on\"}}</tool_call>"
                + "<tool_call>{\"name\":\"rm_rf\",\"arguments\":{}}</tool_call>"
                + "<tool_call>{\"name\":\"do_not_disturb\",\"arguments\":{\"state\":\"on\",\"until\":\"07:30\"}}</tool_call>";
        ToolCatalog.Parsed p = ToolCatalog.parseQwen(raw);
        if (!"Сейчас включу.".equals(p.text)) throw new AssertionError("Bad text: " + p.text);
        if (p.calls.size() != 2) throw new AssertionError("Unknown tool must be dropped: " + p.calls.size());
        if (!"wifi".equals(p.calls.get(0).name) || !"on".equals(ToolCatalog.strArg(p.calls.get(0).args, "state")))
            throw new AssertionError("Bad first call");
        if (ToolCatalog.clock(ToolCatalog.strArg(p.calls.get(1).args, "until")) != 450)
            throw new AssertionError("Bad clock parse");

        // 4. Streaming partial hides tool markup
        if (!"Готово".equals(ToolCatalog.visiblePartial("Готово <tool_call>{\"name\":\"wifi\"")))
            throw new AssertionError("Partial leaked tool_call");

        // 5. HostsBlocker line parser (Energized/StevenBlack/OISD/domain-only/safety)
        if (!"ads.doubleclick.net".equals(ToolCatalog.extractHostDomain("0.0.0.0 ads.doubleclick.net # comment")))
            throw new AssertionError("Standard 0.0.0.0 hosts failed");
        if (!"tracker.example.org".equals(ToolCatalog.extractHostDomain("127.0.0.1\tTRACKER.EXAMPLE.ORG")))
            throw new AssertionError("127.0.0.1 uppercase failed");
        if (!"metrics.foo.bar".equals(ToolCatalog.extractHostDomain("metrics.foo.bar")))
            throw new AssertionError("Domain-only list failed");
        if (ToolCatalog.extractHostDomain("127.0.0.1 localhost") != null)
            throw new AssertionError("localhost must never be blocked");
        if (ToolCatalog.extractHostDomain("# 0.0.0.0 commented.com") != null)
            throw new AssertionError("Comments must be ignored");
        if (ToolCatalog.extractHostDomain("8.8.8.8 dns.google") != null)
            throw new AssertionError("Non-sinkhole IP must be ignored");

        System.out.println("PASS: MiniJson, ToolCatalog, Qwen tool parser and HostsBlocker parser");
    }
}
