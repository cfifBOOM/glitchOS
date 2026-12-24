package app.contouros.home;

import java.util.HashMap;
import java.util.Map;
import static app.contouros.home.CareSources.*;

public final class CareSourcesTest {
    private static int n;
    private static void check(boolean ok) {
        ++n;
        if (!ok) throw new AssertionError("case " + n);
    }
    public static void main(String[] args) {
        String app = "org.telegram.test", mail = "app.mail";
        String one = chatKey(app, "stable-user-id", null, null);
        String two = chatKey(app, null, "other", null);
        String alien = chatKey(mail, "stable-user-id", null, null);
        check(!one.contains("stable-user-id") && !one.equals(two));
        check(!alien.equals(one));
        check(one.equals(chatKey(app, null, "stable-user-id", "stable-user-id")));
        check(one.equals(chatKey(app, "", "stable-user-id", null)));
        check(chatKey(app, "one", "two", null) == null);
        check(chatKey(app, null, " ", null).isEmpty());

        Map<String, Object> rules = new HashMap<>();
        check(mode(rules, app) == SUGGEST && mode(rules, one) == INHERIT);
        check(resolve(rules, app, "", false) == SUGGEST);
        rules.put(app, AUTO);
        check(resolve(rules, app, "", false) == AUTO);
        check(resolve(rules, app, null, false) == SUGGEST);
        check(resolve(rules, app, alien, false) == SUGGEST);
        check(resolve(rules, app, one, true) == SUGGEST);
        check(resolve(rules, app, one, false) == AUTO);
        check(resolve(rules, mail, alien, false) == SUGGEST);

        for (int appRule = BLOCK; appRule <= AUTO; appRule++) {
            for (int chatRule = BLOCK; chatRule <= AUTO; chatRule++) {
                rules.put(app, appRule);
                rules.put(one, chatRule);
                int primary = appRule == BLOCK ? BLOCK : chatRule;
                int unknown = appRule == BLOCK || chatRule == BLOCK ? BLOCK : SUGGEST;
                check(resolve(rules, app, one, false) == primary);
                check(resolve(rules, app, two, false) == appRule);
                check(resolve(rules, app, null, false) == unknown);
                check(resolve(rules, app, "", false) == unknown);
                check(resolve(rules, app, alien, false) == unknown);
                check(resolve(rules, app, two, true) == unknown);
                check(resolve(rules, mail, alien, false) == SUGGEST);
            }
        }
        rules.put(one, BLOCK);
        rules.put(two, AUTO);
        check(resolve(rules, app, two, false) == AUTO);
        check(resolve(rules, app, two, true) == BLOCK);
        rules.put(app, "unexpected");
        check(resolve(rules, app, two, false) == BLOCK);

        check(!autoAllowed(AUTO, 3, 0, 4, true));
        check(!autoAllowed(AUTO, 3, 3, 4, true));
        check(!autoAllowed(AUTO, 3, 4, 4, true));
        check(!autoAllowed(AUTO, 9, 3, 4, true));
        check(!autoAllowed(AUTO, 3, 1, 4, false));
        check(!autoAllowed(SUGGEST, 3, 1, 4, true));
        check(!autoAllowed(BLOCK, 3, 1, 4, true));
        check(autoAllowed(AUTO, 3, 1, 4, true));
        System.out.println("PASS: " + n + " notification source and opt-in assertions");
    }
}
