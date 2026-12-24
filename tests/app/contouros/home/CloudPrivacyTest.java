package app.contouros.home;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class CloudPrivacyTest {
    private static int checks;
    private static void check(boolean value, String why) {
        if (!value) throw new AssertionError(why);
        checks++;
    }

    private static void endpoints() throws Exception {
        for (String host : new String[]{"10.0.0.0", "10.255.255.255", "127.14.0.5", "127.0.0.1", "192.168.1.2",
                "172.16.0.0", "172.31.255.255", "localhost", "LOCALHOST", "[::1]", "[0:0:0:0:0:0:0:1]",
                "office-pc.local", "X.LOCAL"}) {
            for(String scheme:new String[]{"http","https"}) {
                String url=scheme+"://"+host+":1234/v1/";
                check(CloudBrain.isLocalEndpoint(url),url);
                check(CloudBrain.chatUrl(url,true).getPath().equals("/v1/chat/completions"),url);
            }
        }
        for (String bad:new String[]{null, "", "http://10.example.org", "http://example.org/.local/v1",
                "http://127.0.0.1.example.com", "http://192.168.1.1.external.org", "http://172.32.1.1",
                "http://172.15.0.0", "http://172.2.0.1", "http://172.200.0.2", "http://192.169.1.1",
                "http://localhost.example.org", "http://a.b.local", "http://.local", "http://-pc.local",
                "http://pc-.local", "http://pc.local.", "http://10.0.0.300", "http://10.0.1",
                "http://010.0.0.1", "http://10.00.2.3", "http://127.1", "http://[::]", "http://[::2]",
                "http://[::ffff:127.0.0.1]", "http://[::1%25foo]", "http://localhost@outside.org",
                "http://other@localhost", "http://10.1.2.3:65536", "http://127.0.0.1:0", "http://localhost:",
                "http://10.1.2.3\\@outside.org", "http://10.0.1.1%2eoutside.org", "http://a.org?x=pc.local/",
                "file://localhost/home", "//localhost/v1", "http:///localhost", "http://localhost/#x"}) {
            check(!CloudBrain.isLocalEndpoint(bad),"LAN "+bad);
            check(!CloudBrain.transportAllowed(bad),"transport "+bad);
            try { CloudBrain.chatUrl(bad,false); throw new AssertionError("accepted "+bad); }
            catch(java.io.IOException expected){checks++;}
        }
        for(String url:new String[]{"https://10.example.org/v1","https://example.org/.local/v1","https://example.org:444/v1"}) {
            check(!CloudBrain.isLocalEndpoint(url) && CloudBrain.transportAllowed(url),url);
            check(CloudBrain.chatUrl(url,false).getProtocol().equals("https"),url);
            try { CloudBrain.chatUrl(url,true); throw new AssertionError("external tools"); }
            catch(java.io.IOException expected){checks++;}
        }
        for(boolean lan:new boolean[]{true,false}) {
            java.net.HttpURLConnection fake = new java.net.HttpURLConnection(new java.net.URL("https://example.org/")) {
                public boolean usingProxy(){return false;}
                public void connect(){throw new AssertionError("network");}
                public void disconnect(){}
            };
            fake.setInstanceFollowRedirects(true);
            CloudBrain.configureTransport(fake,lan);
            check(!fake.getInstanceFollowRedirects() && fake.getRequestMethod().equals("POST"),"redirect");
        }
    }

    private static void history() {
        List<ConversationStore.Message> old=ConversationStore.decode(
                "[{\"owner\":true,\"text\":\"Перескажи\"},{\"owner\":false,\"generated\":true,\"text\":\"old-event\"}]");
        check(!old.get(1).generated && old.get(1).recordedGenerated,"legacy provenance");
        check(CloudBrain.buildMessages("S",old,"Q",2,false).size()==2,"unclassified legacy");
        List<ConversationStore.Message> data = Arrays.asList(
                new ConversationStore.Message(true,"Покажи сводку",false),
                new ConversationStore.Message(false,"Встреча из уведомления в десять",true,false,false),
                new ConversationStore.Message(true,"Разбери этот снимок",false,false,false),
                new ConversationStore.Message(false,"screen-private",true,false,false),
                new ConversationStore.Message(true,"Мой маршрут",false,false,false),
                new ConversationStore.Message(false,"notes-private",true,false,false),
                new ConversationStore.Message(true,"Расскажи о море",false),
                new ConversationStore.Message(false,"Море синее",true));
        List<ConversationStore.Message> restored=ConversationStore.decode(ConversationStore.encode(data));
        for(int scope:new int[]{1,2}) {
            String visible=MiniJson.write(CloudBrain.buildMessages("S",restored,"Q",scope,false));
            check(visible.contains("Море синее") && !visible.contains("private") && !visible.contains("Встреча")
                    && !visible.contains("маршрут") && !visible.contains("снимок"),"filtered reply");
        }
        for(String source:new String[]{"Сводка", "Покажи уведомления", "Что на экране?", "Напомни из личной памяти"}) {
            List<ConversationStore.Message> pair=Arrays.asList(
                    new ConversationStore.Message(true,source,false),
                    new ConversationStore.Message(false,"plain paraphrase",true));
            check(CloudBrain.buildMessages("S",pair,"Q",2,false).size()==2,source);
        }
        check(CloudBrain.buildMessages("S",Arrays.asList(data.get(6),data.get(7),
                new ConversationStore.Message(true,"Сначала",false,true,false)), "Q",2,false).size()==2,"reset");
    }

    public static void main(String[] args) throws Exception {
        endpoints();
        history();
        System.out.println("PASS: "+checks+" URI, TLS, redirect, context provenance and privacy checks");
        // 1. Local PC LAN endpoint detection (LM Studio Qwen 4 / Ollama) vs external cloud
        if (!CloudBrain.isLocalEndpoint("http://192.168.1.42:1234/v1/"))
            throw new AssertionError("192.168.x.x must be local LAN");
        if (!CloudBrain.isLocalEndpoint("http://10.0.0.5:11434/v1/"))
            throw new AssertionError("10.x.x.x must be local LAN");
        if (!CloudBrain.isLocalEndpoint("http://172.16.1.2:1234/v1/"))
            throw new AssertionError("172.16.x.x must be local LAN");
        if (!CloudBrain.isLocalEndpoint("http://my-pc.local:1234/v1/"))
            throw new AssertionError(".local must be local LAN");
        if (CloudBrain.isLocalEndpoint("https://generativelanguage.googleapis.com/v1beta/openai/"))
            throw new AssertionError("Gemini API must be external cloud");
        if (CloudBrain.isLocalEndpoint("https://api.deepseek.com/v1/"))
            throw new AssertionError("DeepSeek API must be external cloud");

        // 2. External cloud query-only scope sends ONLY system + current prompt (no prior history)
        List<ConversationStore.Message> prior = Arrays.asList(
                new ConversationStore.Message(true, "Покажи сводку", false, false),
                new ConversationStore.Message(false, "[Данные уведомлений]\nTelegram: секрет", true, false),
                new ConversationStore.Message(true, "Как дела?", false, false),
                new ConversationStore.Message(false, "Хорошо!", true, false)
        );
        List<Object> queryOnly = CloudBrain.buildMessages("SYS", prior, "Какая столица Перу?", CloudBrain.SCOPE_QUERY_ONLY, false);
        if (queryOnly.size() != 2)
            throw new AssertionError("Query-only must send 2 messages (sys+user), got " + queryOnly.size());

        // 3. Even in FULL_CHAT scope, external cloud MUST strip notification digests!
        List<Object> extFull = CloudBrain.buildMessages("SYS", prior, "Продолжи", CloudBrain.SCOPE_FULL_CHAT, false);
        for (Object o : extFull) {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) o;
            String content = String.valueOf(m.get("content"));
            if (content.contains("[Данные уведомлений"))
                throw new AssertionError("External cloud leaked notification digest!");
        }

        // The previous independent PIN format is never accepted as an MG2 record.
        try {
            byte[] salt = new byte[32];
            for (int i = 0; i < salt.length; i++) salt[i] = (byte) i;
            byte[] pin = "2580".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            String rec = RecoveryPinStore.formatRecord("PIN", 0, pin, salt);
            String vector = "MG2:PIN:0:200000:000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f:"
                    + "9be0ae516a1c2bd0956e183b3a62258e180c779fbffe4d831c49cb9508fe0b20\n";
            if (!rec.equals(vector) || !RecoveryPinStore.matches(rec, "PIN", 0, pin)
                    || RecoveryPinStore.matches("0123456789abcdef:" + rec, "PIN", 0, pin)
                    || RecoveryPinStore.matches(rec, "PASSWORD", 0, pin)
                    || RecoveryPinStore.matches(rec, "PIN", 0, new byte[]{'0','0','0','0'})) {
                throw new AssertionError("MG2 verification mismatch");
            }
        } catch (java.security.GeneralSecurityException e) {
            throw new AssertionError(e);
        }

        System.out.println("PASS: CloudBrain LAN detection, privacy scopes, notification isolation & MG2 PBKDF2 record");
    }
}
