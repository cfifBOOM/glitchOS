package app.contouros.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;

final class NoteSettings {
    private static final String[] MODES={"Выключена","По просьбе","По просьбе и по привычкам"};
    private final Activity host;
    private final NoteStore store;
    NoteSettings(Activity activity) {
        host=activity;
        store=new NoteStore(host.getNoBackupFilesDir());
    }

    private void failure() {
        Toast.makeText(host,"Не удалось проверить память. Изменения не подтверждены.",Toast.LENGTH_LONG).show();
    }

    private void change(int mode, PersonalNotes.Entry remove, boolean clear) {
        try {
            PersonalNotes n=store.read();
            if(mode>=0) n.mode=mode;
            if(clear) n.entries.clear();
            if(remove!=null) {
                PersonalNotes.Entry current=n.entries.get(remove.key);
                if(current==null || current.time!=remove.time || !current.quote.equals(remove.quote)) {
                    Toast.makeText(host,"Запись изменилась. Проверь её ещё раз.",Toast.LENGTH_SHORT).show();
                    show();return;
                }
                n.entries.remove(remove.key);
            }
            DialogSession.get(host).cancelSilent();
            store.write(n);
            show();
        } catch (IOException|RuntimeException e) { failure(); }
    }

    void show() {
        try {
            PersonalNotes n=store.read();
            ArrayList<PersonalNotes.Entry> rows=new ArrayList<>(n.entries.values());
            ArrayList<String> labels=new ArrayList<>();
            labels.add("Режим · "+MODES[n.mode]);
            labels.add("Как я запоминаю");
            for(PersonalNotes.Entry e:rows) labels.add(AgeProfile.filterOutput(host,e.key+" · "+e.value));
            if(!rows.isEmpty()) labels.add("Очистить личную память");
            new AlertDialog.Builder(host).setTitle("Мята · Личная память")
                .setItems(labels.toArray(new String[0]),(d,i)->{
                    if(i==0) {
                        new AlertDialog.Builder(host).setTitle("Что запоминать")
                            .setSingleChoiceItems(MODES,n.mode,(b,k)->{ b.dismiss(); change(k,null,false); })
                            .setNegativeButton("Назад",(b,w)->show()).show();
                    } else if (i==1) {
                        new AlertDialog.Builder(host).setTitle("Только на этом устройстве")
                            .setMessage("«Запомни, любимый цвет — мятный». Повтори с новым цветом, чтобы меня поправить. "
                                +"Спроси «Что ты помнишь обо мне?», затем «Вспомни любимый цвет» или «Забудь любимый цвет».\n\n"
                                +"В режиме привычек я также замечаю прямые фразы о дороге на работу, сборах, длине ответов и любимом цвете. "
                                +"Не учусь из чужих сообщений и своих догадок.\n\n"
                                +"До 48 записей. Сохраняю исходную фразу и дату. Не присылай секреты. "
                                +"Для ответа по записи использую только телефон. Эти обращения не входят в экспорт чата. "
                                +"Выключение оставляет записи на месте. Очистка не затрагивает обычную историю и старые экспорты.")
                            .setPositiveButton("Назад",(b,w)->show()).show();
                    } else if (i-2<rows.size()) {
                        PersonalNotes.Entry e=rows.get(i-2);
                        new AlertDialog.Builder(host).setTitle(AgeProfile.filterOutput(host,e.key))
                            .setMessage(AgeProfile.filterOutput(host,e.source()))
                            .setPositiveButton("Забыть",(b,w)->change(-1,e,false))
                            .setNegativeButton("Назад",(b,w)->show()).show();
                    } else {
                        new AlertDialog.Builder(host).setTitle("Забыть все записи?")
                            .setMessage("Восстановить их из памяти Мяты не получится. Обычная история и прежние экспорты останутся.")
                            .setPositiveButton("Очистить",(b,w)->change(-1,null,true))
                            .setNegativeButton("Назад",(b,w)->show()).show();
                    }
                }).setNegativeButton("Закрыть",null).show();
        } catch(IOException|RuntimeException e) { failure(); }
    }
}
