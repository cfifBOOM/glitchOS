package app.contouros.home;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/** Only an acknowledgement may have a name. XML is written after the app unlinks it. */
final class ScreenCaptureFiles {
    private ScreenCaptureFiles() {}

    interface Request { boolean send(String command) throws IOException; }
    private static final byte[] READY = "MINT_UI_READY".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] DONE = "\nMINT_UI_DONE\n".getBytes(StandardCharsets.US_ASCII);
    private static final String END = "</hierarchy>";
    // Bound the entire frame; never pass a truncated prefix to the summary.
    private static final int MAX_FRAME = 2 * 1024 * 1024;

    static String capture(Path dir, Request request, long timeoutMs) throws IOException, InterruptedException {
        if (timeoutMs <= 0) return "";
        long start = System.nanoTime();
        String nonce = UUID.randomUUID().toString().replace("-", "");
        Path file = dir.resolve("screen-" + nonce);
        // CREATE_NEW refuses links and collisions. Never clean up a file we did not create.
        FileChannel input = FileChannel.open(file, EnumSet.of(StandardOpenOption.CREATE_NEW,
                StandardOpenOption.READ, StandardOpenOption.WRITE),
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        boolean detached = false;
        try (FileChannel in = input) {
            if (!request.send("screencap " + nonce)) return "";
            while (true) {
                long remaining = timeoutMs - (System.nanoTime() - start) / 1000000L;
                if (remaining <= 0) return "";
                long size = in.size();
                if (size > MAX_FRAME) return "";
                if (!detached && size == READY.length) {
                    ByteBuffer ack = ByteBuffer.allocate(READY.length);
                    if (!readFully(in, ack, 0L) || !Arrays.equals(ack.array(), READY)) return "";
                    // The helper already holds an append-only writer. Clearing READY
                    // distinguishes a successful handoff from timeout cleanup.
                    in.truncate(0);
                    Files.delete(file);
                    detached = true;
                } else if (detached && size > DONE.length && complete(in, size)) {
                    ByteBuffer data = ByteBuffer.allocate((int)size - DONE.length);
                    if (!readFully(in, data, 0L) || in.size() != size) return "";
                    data.flip();
                    // Reject malformed UTF-8 instead of silently replacing it in sensitive text.
                    String summary;
                    try {
                        summary = extractUiSummary(StandardCharsets.UTF_8.newDecoder().decode(data).toString());
                    } catch (CharacterCodingException invalid) {
                        return "";
                    }
                    return (System.nanoTime() - start) / 1000000L < timeoutMs ? summary : "";
                }
                Thread.sleep(Math.min(80L, remaining));
            }
        } finally {
            // On delivery failure or timeout the helper may not have opened the file yet.
            // It can only open an existing file, never recreate a path after this point.
            if (!detached) Files.deleteIfExists(file);
        }
    }

    private static boolean complete(FileChannel in, long size) throws IOException {
        ByteBuffer trailer = ByteBuffer.allocate(DONE.length);
        return readFully(in, trailer, size - DONE.length) && Arrays.equals(trailer.array(), DONE);
    }

    private static boolean readFully(FileChannel in, ByteBuffer data, long offset) throws IOException {
        while (data.hasRemaining()) {
            if (in.read(data, offset + data.position()) <= 0) return false;
        }
        return true;
    }

    static String extractUiSummary(String frame) {
        // uiautomator prints status to the same pipe, sometimes with no preceding newline.
        int end = frame.indexOf(END);
        if (end < 0) return "";
        String xml = frame.substring(0, end + END.length());
        // The dumper has no declarations beyond the XML header. Disallow DTDs,
        // entity definitions and CDATA before parsing on either Android or the JVM.
        if (xml.contains("<!")) return "";
        Summary handler = new Summary();
        try {
            SAXParserFactory.newInstance().newSAXParser().parse(new InputSource(new StringReader(xml)), handler);
        } catch (ParserConfigurationException | SAXException | IOException invalid) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        if (handler.pkg != null) result.append("Приложение на экране: ").append(handler.pkg).append(". ");
        if (!handler.lines.isEmpty()) result.append("Видимый текст: ").append(String.join(" | ", handler.lines));
        return result.toString();
    }

    private static final class Summary extends DefaultHandler {
        final Set<String> lines = new LinkedHashSet<>();
        String pkg;
        boolean root;

        @Override public void startElement(String uri, String local, String name, Attributes attrs)
                throws SAXException {
            if (!root) {
                if (!"hierarchy".equals(name)) throw new SAXException();
                root = true;
                return;
            }
            if (!"node".equals(name)) throw new SAXException();
            String app = attrs.getValue("package");
            if (pkg == null && app != null && app.matches("[a-zA-Z0-9_.]{1,255}")) pkg = app;
            if (lines.size() >= 18 || "true".equalsIgnoreCase(attrs.getValue("password"))) return;
            String text = attrs.getValue("text");
            if (text == null || text.length() > 90) return;
            text = text.trim();
            if (text.length() >= 2 && !text.contains("&#") && !VerificationCodes.screenSensitive(text))
                lines.add(text);
        }
    }
}
