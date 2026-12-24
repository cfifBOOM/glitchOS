package app.contouros.home;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Applied to the original text, before truncation, storage, summaries or planning. */
final class VerificationCodes {
    private VerificationCodes() {}

    private static final Pattern FORMAT = Pattern.compile("[\\p{Cf}\\uFE0E\\uFE0F\\u20E3]");
    private static final Pattern HINT = Pattern.compile(
            "(?<![\\p{L}])(?:код(?:а|ом|ы)?|пароль|пин|пинкод|code|otp|pin|passcode|password|"
            + "2fa|mfa|2fa-code|login|verification|verify|authentication|one[- ]?time|security|"
            + "do not share|don.t share|never share|не сообщай(?:те)?|не передавай(?:те)?)(?![\\p{L}])"
            + "|одноразов|верификац|подтвердите вход|для входа|для авторизации|двухфактор|验证码|認証コード");
    // Include SMS grouping, non-breaking spaces, Unicode dashes and non-ASCII digits.
    private static final String DIGIT = "\\p{Nd}";
    private static final String SEP = "[\\p{Z}\\s\\p{Pd}·]*+";
    private static final Pattern NUMBER = Pattern.compile(DIGIT + "(?:" + SEP + DIGIT + "){3}");
    private static final Pattern WITH_HINT = Pattern.compile(DIGIT + "(?:[\\p{Z}\\s\\p{Pd}·.]*+" + DIGIT + "){2}");
    private static final Pattern BARE = Pattern.compile("[\\p{Z}\\s\\p{Pd}·()#:.!\\p{Nd}]++");
    private static final Pattern LONG_NUMBER = Pattern.compile("(?<!\\p{Nd})\\p{Nd}{5,}(?!\\p{Nd})");

    static boolean screenSensitive(String text) {
        return sensitive(text) || BARE.matcher(FORMAT.matcher(text).replaceAll("")).matches();
    }

    static boolean sensitive(CharSequence... fields) {
        boolean hint = false, digits = false;
        int total = 0;
        for (CharSequence field : fields) {
            if (field == null || field.length() == 0) continue;
            if (field.length() > 16384 - total) return true;
            total += field.length();
            String s = Normalizer.normalize(field, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
            s = FORMAT.matcher(s).replaceAll("");
            boolean hasNumber = NUMBER.matcher(s).find();
            if ((hasNumber && BARE.matcher(s).matches()) || LONG_NUMBER.matcher(s).find()) return true;
            hint |= HINT.matcher(s).find();
            digits |= hasNumber || WITH_HINT.matcher(s).find();
            if (hint && digits) return true;
        }
        return false;
    }
}
