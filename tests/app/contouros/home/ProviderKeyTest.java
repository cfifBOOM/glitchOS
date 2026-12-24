package app.contouros.home;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** In-memory SharedPreferences and AES only. Neither AndroidKeyStore nor a real provider is used. */
public final class ProviderKeyTest {
    static final class Storage {
        final Map<String,Object> rows = new HashMap<>();
        boolean reject;
        int writes;
        final SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(
                SharedPreferences.class.getClassLoader(), new Class<?>[]{SharedPreferences.class}, (obj,method,args)->{
                    switch(method.getName()) {
                        case "contains": return rows.containsKey(args[0]);
                        case "getString": return rows.getOrDefault(args[0],args[1]);
                        case "edit": return editor();
                        default: throw new AssertionError(method);
                    }
                });
        SharedPreferences.Editor editor() {
            Map<String,Object> pending = new HashMap<>(rows);
            return (SharedPreferences.Editor) Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(),
                    new Class<?>[]{SharedPreferences.Editor.class}, (obj,method,args)->{
                        switch(method.getName()) {
                            case "putString": case "putBoolean": case "putInt":
                                pending.put((String)args[0],args[1]); return obj;
                            case "remove": pending.remove(args[0]); return obj;
                            case "commit": case "apply":
                                if(reject) return false;
                                rows.clear(); rows.putAll(pending); writes++; return true;
                            default: throw new AssertionError(method);
                        }
                    });
        }
    }
    private static int count;
    private static void check(boolean result) {
        if (!result) throw new AssertionError("provider test "+(count+1));
        count++;
    }
    public static void main(String[] args) throws Exception {
        Storage db=new Storage();
        String first="https://first.example/v1/", second="https://second.example/v1/", token="synthetic-test-value";
        db.rows.put("url",first);
        db.rows.put("api_key",token);
        KeyGenerator generator=KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey secret=generator.generateKey();
        CloudBrain.KeySource fake=create->secret;
        db.reject=true;
        try { CloudBrain.readKey(db.prefs,first,fake); throw new AssertionError("failed migration"); }
        catch(java.io.IOException expected){check(db.rows.containsKey("api_key"));}
        db.reject=false;
        try { CloudBrain.readKey(db.prefs,first,create->{throw new java.security.KeyStoreException();});
            throw new AssertionError("plaintext fallback"); }
        catch(java.security.KeyStoreException expected){check(db.writes==0);}
        check(token.equals(CloudBrain.readKey(db.prefs,first,fake)));
        check(!db.rows.containsKey("api_key") && !db.rows.toString().contains(token) && db.writes==1);
        check(token.equals(CloudBrain.readKey(db.prefs,first,fake)) && db.writes==1);
        check(CloudBrain.readKey(db.prefs,second,fake).isEmpty());
        check(CloudBrain.save(db.prefs,second,"other",0,null,fake));
        check(CloudBrain.readKey(db.prefs,second,fake).isEmpty());
        check(!CloudBrain.save(db.prefs,"http://example.org","model",0,"",fake));
        check(!CloudBrain.save(db.prefs,"http://192.168.1.2","model",0,token,fake));
        check(CloudBrain.save(db.prefs,first,"local",0,token,fake));
        Object box=db.rows.get("api_key_box_v1");
        check(CloudBrain.save(db.prefs,first,"local",0,token,fake));
        check(!box.equals(db.rows.get("api_key_box_v1")));
        check(token.equals(CloudBrain.readKey(db.prefs,first,fake)));
        check(CloudBrain.save(db.prefs,first,"local",0,"",fake));
        check(!db.rows.containsKey("api_key_box_v1") && CloudBrain.readKey(db.prefs,first,fake).isEmpty());

        Storage history=new Storage();
        ConversationStore store=new ConversationStore(history.prefs);
        store.addUser("Перескажи последнее",false);
        check(store.completeModelReply("Он предлагает среду",false));
        store.addUser("Поговорим о природе",false);
        check(store.completeModelReply("Люблю лес",true));
        String sent=MiniJson.write(CloudBrain.buildMessages("S",new ConversationStore(history.prefs).read(),"Q",2,false));
        check(sent.contains("Люблю лес") && !sent.contains("среду") && !sent.contains("Перескажи"));
        store.addUser("Новое сообщение",false);
        store.addReply("Подсказка из уведомления",false);
        check(!store.completeModelReply("Запоздалый ответ",true));
        System.out.println("PASS: "+count+" provider key, migration, failed-write, endpoint binding and saved paraphrase checks (JVM fake)");
    }
}
