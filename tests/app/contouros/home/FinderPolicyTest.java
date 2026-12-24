package app.contouros.home;

public final class FinderPolicyTest {
    public static void main(String[] args) {
        if (FinderPolicy.shouldListen(false, true, false, false, false, true, true, true))
            throw new AssertionError("Feature disabled must never listen");
        if (FinderPolicy.shouldListen(true, true, true, false, false, true, true, true))
            throw new AssertionError("Screen ON must never listen");
        if (FinderPolicy.shouldListen(true, true, false, false, true, true, true, true))
            throw new AssertionError("Proximity near (pocket/bag) must never listen");

        // Works without missed call, with normal ringer, and even while charging when screen is off & uncovered
        if (!FinderPolicy.shouldListen(true, false, false, false, false, false, false, false))
            throw new AssertionError("Screen off + normal ringer + no missed call must listen");
        if (!FinderPolicy.shouldListen(true, false, false, true, false, true, false, false))
            throw new AssertionError("Screen off + charging + uncovered must listen");

        if (!FinderPolicy.matchesWakePhrase("Мята, ты где?", ""))
            throw new AssertionError("Must match 'Мята, ты где?'");
        if (!FinderPolicy.matchesWakePhrase("ван плюс ты где", ""))
            throw new AssertionError("Must match Russian phonetic OnePlus");
        if (!FinderPolicy.matchesWakePhrase("OnePlus ты где", ""))
            throw new AssertionError("Must match Latin OnePlus");
        if (FinderPolicy.matchesWakePhrase("обычный разговор про погоду", ""))
            throw new AssertionError("Must not false-trigger on random speech");
        if (!FinderPolicy.matchesWakePhrase("эй контур откликнись", "контур откликнись"))
            throw new AssertionError("Must match custom phrase");

        short[] quiet = new short[320];
        if (FinderPolicy.isAboveSpeechEnergy(quiet, quiet.length))
            throw new AssertionError("Silence must not pass RMS energy gate");
        short[] loud = new short[320];
        for (int i = 0; i < loud.length; i++) loud[i] = (short) ((i % 2 == 0) ? 1800 : -1800);
        if (!FinderPolicy.isAboveSpeechEnergy(loud, loud.length))
            throw new AssertionError("Speech-level PCM must pass RMS gate");

        if (MiniJson.arr(MiniJson.parse(FinderPolicy.buildVoskGrammarJson("контур найдись"))).size() < 12)
            throw new AssertionError("Vosk grammar JSON malformed");

        System.out.println("PASS: FinderPolicy always-on screen-off listening, phrases, RMS & grammar");
    }
}
