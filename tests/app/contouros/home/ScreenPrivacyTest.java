package app.contouros.home;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class ScreenPrivacyTest {
    private static int checks;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Screen/notification privacy check " + (checks+1));
        checks++;
    }

    private static void notifications() {
        for (String[] fields : new String[][]{
                {"SMS", "Код для входа 321"}, {"Код подтверждения", "Новая почта", "Введите 1.2.3.4"},
                {"SMS", "Код входа: 1234"}, {"Telegram", "Пароль для входа: 0912"},
                {"WhatsApp", "123-456 — ваш код подтверждения"}, {"Signal", "Никому не сообщайте 82 01"},
                {"Почта", "Подтвердите вход: ９ ８ ７ ６"}, {"Browser", "One-time password: 123\u00a0456"},
                {"OTP", "Тест 1\u200B2\u200B3\u200B4"}, {"Code", "Your login uses ٥٠٠٤"},
                {"SMS", "0012"}, {"Telegram", "121234"}, {"Код", "Для сервиса 1010"},
                {"SMS", "0123 — ваш код"}, {"Мессенджер", "Обновление", "Your code is 9320"},
                {"SMS", "первый фрагмент", "код подтверждения 123–456"},
                {"Уведомление", "Текст длиннее лимита. Текст длиннее лимита. Текст длиннее лимита. Текст длиннее лимита. "
                        + "Текст длиннее лимита. Текст длиннее лимита. Код: 1010"}}) {
            check(VerificationCodes.sensitive(fields));
        }
        for(String allowed:new String[]{"Созвон завтра в 10:20", "Встреча 22.12.2026 в офисе, кабинет 123",
                "Я буду через 15 минут", "Подтверждаю встречу на 07:45", "Домофон сломан",
                "Пришли исходный код", "Материалы за 2026 год"}) {
            check(!VerificationCodes.sensitive("Сообщение", allowed));
        }
    }

    private static final String SAMPLE="<hierarchy><node package=\"ru.example\" text=\"Сеть &amp; связь\"/>"
            +"<node text=\"Код: 48 79\"/><node text=\"9981\"/><node text=\"Токен\" password=\"true\"/>"
            +"<node text=\"&#49;&#50;&#51;&#52;\"/><node text=\"Сеть &amp; связь\"/></hierarchy>";
    private static final byte[] FRAME=(SAMPLE+"\nMINT_UI_DONE\n").getBytes(StandardCharsets.UTF_8);

    private static Path requestFile(Path dir, String command) throws IOException {
        check(command.matches("screencap [0-9a-f]{32}"));
        Path file=dir.resolve("screen-"+command.substring(10));
        check(Files.size(file)==0);
        check(PosixFilePermissions.toString(Files.getPosixFilePermissions(file)).equals("rw-------"));
        return file;
    }

    private static void empty(Path dir) throws IOException {
        try (java.util.stream.Stream<Path> stream=Files.list(dir)) { check(!stream.findAny().isPresent()); }
    }

    private static FutureTask<Void> simulate(Path file, byte[] bytes) throws IOException {
        // Match the helper's pre-opened writer. Reopening after unlink is not allowed.
        FileChannel out=FileChannel.open(file,StandardOpenOption.WRITE,StandardOpenOption.APPEND);
        FutureTask<Void> writer=new FutureTask<>(() -> {
            try (FileChannel handle=out) {
                handle.write(ByteBuffer.wrap("MINT_UI_READY".getBytes(StandardCharsets.US_ASCII)));
                for (int i=0;i<200 && Files.exists(file);i++) Thread.sleep(10);
                if (!Files.notExists(file)) throw new AssertionError("still linked");
                if (handle.size()!=0L) throw new AssertionError("reader did not clear READY");
                ByteBuffer frame=ByteBuffer.wrap(bytes);
                while(frame.hasRemaining()) handle.write(frame);
            }
            return null;
        });
        new Thread(writer).start();
        return writer;
    }

    private static String stream(Path dir, byte[] frame, long timeoutMs) throws Exception {
        java.util.List<FutureTask<Void>> writers=new java.util.ArrayList<>();
        String result=ScreenCaptureFiles.capture(dir, command -> {
            writers.add(simulate(requestFile(dir,command),frame));
            return true;
        }, timeoutMs);
        writers.get(0).get(3,TimeUnit.SECONDS);
        empty(dir);
        return result;
    }

    private static byte[] completed(String xml) {
        return (xml+"\nMINT_UI_DONE\n").getBytes(StandardCharsets.UTF_8);
    }

    private static void pipeCases(Path dir, String expected) throws Exception {
        String status="UI hierchary dumped to: /proc/self/fd/1";
        String prolog="<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>";
        for(String end:new String[]{status, "\r\n"+status+"\n",
                status+" <node text=\"НЕ ПОКАЗЫВАТЬ\"/> " + String.join("",java.util.Collections.nCopies(10,status))}) {
            check(expected.equals(stream(dir,completed(prolog+SAMPLE+end),2000)));
        }
        // Check the entire frame even when the first 128 KiB look like valid content.
        String large=String.join("",java.util.Collections.nCopies(15000,"<node text=\"\"/>"));
        String prefix="<hierarchy>"+large+"<node text=\"Последний пункт\"/>";
        check(stream(dir,completed(prefix+"</hierarchy>"+status),2000).contains("Последний пункт"));
        check(stream(dir,completed(prefix+"<node></hierarchy>"),2000).isEmpty());
        for (String invalid : new String[]{
                "",status,"MINT_UI_READY"+SAMPLE,"<hierarchy><node text=\"Фрагмент\"/>",
                "<other><node text=\"Фрагмент\"/></other></hierarchy>",
                "<!DOCTYPE hierarchy [<!ENTITY x 'тест'>]>"+SAMPLE,
                "<hierarchy><node text=\"Фрагмент\"></hierarchy>"}) {
            check(stream(dir,completed(invalid),2000).isEmpty());
        }
        byte[] bad=completed(SAMPLE);
        bad[0]=(byte)0xFF;
        check(stream(dir,bad,2000).isEmpty());
        check(stream(dir,SAMPLE.getBytes(StandardCharsets.UTF_8),400).isEmpty());
        check(stream(dir,(SAMPLE+"\nMINT_UI_DO").getBytes(StandardCharsets.UTF_8),400).isEmpty());
        check(ScreenCaptureFiles.capture(dir,command -> {throw new AssertionError("sent expired request");},0).isEmpty());
        empty(dir);
        String lateReady=ScreenCaptureFiles.capture(dir,command -> {
            Path file=requestFile(dir,command);
            Files.write(file,"MINT_UI_READY".getBytes(StandardCharsets.US_ASCII));
            try { Thread.sleep(30L); } catch(InterruptedException e) { throw new IOException(e); }
            return true;
        },5);
        check(lateReady.isEmpty());
        empty(dir);
    }

    public static void main(String[] args) throws Exception {
        notifications();
        Path dir=Files.createTempDirectory("mint-ui-");
        try {
            // Exercise the cold SAX parser separately. Host class loading is not part of
            // the 2 s protocol assertion and can stall on a cold, shared build volume.
            String expectedSummary="Приложение на экране: ru.example. Видимый текст: Сеть & связь";
            check(expectedSummary.equals(ScreenCaptureFiles.extractUiSummary(SAMPLE)));
            java.util.List<FutureTask<Void>> tasks=new java.util.ArrayList<>();
            long started=System.nanoTime();
            String summary=ScreenCaptureFiles.capture(dir,command -> {
                tasks.add(simulate(requestFile(dir,command),FRAME));
                return true;
            },2000);
            tasks.get(0).get(3,TimeUnit.SECONDS);
            if (!expectedSummary.equals(summary)) {
                throw new AssertionError("first descriptor transfer: " + summary.length()
                        + " characters in " + TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started) + " ms");
            }
            check(expectedSummary.equals(summary));
            empty(dir);
            pipeCases(dir,summary);
            for(boolean delivered:new boolean[]{true,false}) {
                String missing=ScreenCaptureFiles.capture(dir,command -> {
                    // A stale or named output must never be accepted as fresh.
                    Files.write(requestFile(dir,command),FRAME);
                    return delivered;
                },1);
                check(missing.isEmpty());
                empty(dir);
            }
            try {
                ScreenCaptureFiles.capture(dir,command -> {
                    Files.write(requestFile(dir,command),FRAME);
                    throw new IOException("synthetic send error");
                },1);
                throw new AssertionError("missed failure");
            } catch (IOException expected) { check("synthetic send error".equals(expected.getMessage())); }
            empty(dir);
            final FileChannel[] late=new FileChannel[1];
            String expired=ScreenCaptureFiles.capture(dir,command -> {
                Path file=requestFile(dir,command);
                late[0]=FileChannel.open(file,StandardOpenOption.WRITE);
                return true;
            },1);
            try (FileChannel out=late[0]) { out.write(ByteBuffer.wrap(FRAME)); }
            check(expired.isEmpty());
            empty(dir);
            String broken=ScreenCaptureFiles.capture(dir,command -> {
                tasks.add(simulate(requestFile(dir,command),
                        "<node text=\"Старое\"/>\nMINT_UI_DONE\n".getBytes(StandardCharsets.UTF_8)));
                return true;
            },350);
            tasks.get(1).get(3,TimeUnit.SECONDS);
            check(broken.isEmpty());
            empty(dir);
        } finally {
            Files.delete(dir);
        }
        System.out.println("PASS: "+checks+" screen privacy checks, pre-opened writer, XML/status separation, code filtering, integrity, timeout, late writer and cleanup");
    }
}
