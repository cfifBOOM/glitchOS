package app.contouros.home;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** In the main process, scoped to the current user's private credential-encrypted noBackup directory. */
final class NoteStore {
    private final File file;
    // Immutable entries may be reused across sends. An externally changed file is revalidated.
    private static File cachedFile;
    private static String cachedJson;
    private static PersonalNotes cached;
    private static void remember(File f,String json,PersonalNotes snapshot) {
        cachedFile=f;
        cachedJson=json;
        cached=snapshot.copy();
    }
    private static final int MAX_BYTES=96*1024;
    NoteStore(File directory) { file=new File(directory, "myata_notes_v1.json"); }

    PersonalNotes read() throws IOException {
        if (!file.exists()) {
            if (file.equals(cachedFile)) { cachedFile=null; cachedJson=null; cached=null; }
            return new PersonalNotes();
        }
        if (!file.isFile() || file.length()>MAX_BYTES) throw new IOException("invalid note store");
        try {
            String json=new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);
            if (file.equals(cachedFile) && json.equals(cachedJson)) return cached.copy();
            PersonalNotes result=PersonalNotes.decode(json);
            remember(file,json,result);
            return result;
        } catch (RuntimeException e) { throw new IOException("invalid notes",e); }
    }

    void write(PersonalNotes notes) throws IOException {
        String json=notes.encode();
        byte[] bytes=json.getBytes(StandardCharsets.UTF_8);
        PersonalNotes verified=PersonalNotes.decode(json);
        if(bytes.length>MAX_BYTES) throw new IOException("note limit");
        File temp=new File(file.getParentFile(),file.getName()+".tmp");
        try {
            try(FileOutputStream stream=new FileOutputStream(temp)) {
                stream.write(bytes);
                stream.getFD().sync();
            }
            Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            remember(file,json,verified);
        } finally {
            if(temp.exists()) temp.delete();
        }
    }

    PersonalNotes.Decision process(String text, PersonalNotes.Entry previous, long now) throws IOException {
        PersonalNotes notes=read();
        PersonalNotes.Decision d=notes.decide(text,previous,now);
        if(d!=null && d.changed) write(notes);
        return d;
    }
}
