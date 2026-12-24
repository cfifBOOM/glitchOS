package app.contouros.home;

public final class ReplyParagraphsTest {
    public static void main(String[] args) {
        if (!ReplyParagraphs.completed("Первый абзац").isEmpty())
            throw new AssertionError("Incomplete paragraph must stay empty");
        if (!"Первый абзац".equals(ReplyParagraphs.completed("Первый абзац\n\nВторой")))
            throw new AssertionError("Double newline must emit first paragraph");
        if (!"Первая мысль.".equals(ReplyParagraphs.completed("Первая мысль.\nВторая")))
            throw new AssertionError("Single newline after sentence punct must emit");
        if (!ReplyParagraphs.completed("Незаконченная строка\nдальше").isEmpty())
            throw new AssertionError("Single newline without sentence punct must not emit");
        System.out.println("PASS: ReplyParagraphs paragraph-boundary streaming");
    }
}
