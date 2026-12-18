package me.solus.pocket;
import java.io.*;
import java.time.*;
import java.util.*;
final class NoteEditsTest {
    static int n;
    static void check(boolean b,String s){n++;if(!b)throw new AssertionError(s);}
    static void rejects(Check c)throws Exception{n++;try{c.run();throw new AssertionError("Expected conflict/validation error");}catch(IOException expected){}}
    interface Check{void run()throws Exception;}
    public static void main(String[] args)throws Exception{
        LocalDate d=LocalDate.parse("2026-12-16");
        String name="2026-12-16_09-12-00_000_a.wav",link=NoteFormat.audioLink(d,name);
        String raw="# "+d+"\n\n## 09:12\n<!-- voice:1234 -->\n"+link+"\n\nI talked to rows.\nPeople: Rose\n\n## 09:12\nOther text.\n";
        List<MemoryCatalog.Record> records=MemoryCatalog.parse(d,raw);
        check(records.size()==2,"entry list");
        NoteEdits.Entry first=records.get(0).edit;
        check(first.editable.equals("I talked to rows.\nPeople: Rose"),"editor hides storage metadata");
        String corrected=NoteEdits.replace(raw,raw,first,"I talked to Rose.\nPeople: Rose");
        check(corrected.contains(link)&&corrected.contains("<!-- voice:1234 -->"),"preserved audio and identifier");
        check(corrected.contains("## 09:12\nOther text.\n"),"other same-minute edit stays unchanged");
        check(!corrected.contains("rows.")&&MemoryCatalog.parse(d,corrected).get(0).text.contains("I talked to Rose."),"corrected searchable text");
        check(!NoteFormat.needsTranscript(corrected,d,name),"corrected transcript not pending");
        String markdown=NoteEdits.replace(raw,raw,first,"### Corrected note\nText");
        check(!NoteFormat.needsTranscript(markdown,d,name),"Markdown heading in correction is not mistaken for pending audio");
        check(NoteFormat.insertTranscript(corrected,d,name,"Incorrect auto-text").equals(corrected),"auto transcript cannot overwrite correction");
        String appended=NoteFormat.append(raw,"## 17:00\nNew entry.");
        String concurrent=NoteEdits.replace(appended,raw,first,"I corrected this.");
        check(concurrent.contains("New entry.")&&concurrent.contains("Other text."),"concurrent append preserved");
        String tailChanged=raw.replace("Other text.","Other corrected text.");
        check(NoteEdits.replace(tailChanged,raw,first,"Fixed").contains("Other corrected text."),"unrelated external edit preserved");
        rejects(()->NoteEdits.replace(raw.replace("rows.","someone else."),raw,first,"Rose"));
        rejects(()->NoteEdits.replace(raw,raw,first,"## 17:00\ntext"));
        rejects(()->NoteEdits.replace(raw,raw,first,link+"\ntext"));
        rejects(()->NoteEdits.replace(raw,raw,first," "));
        String duplicate="# "+d+"\n\n## 09:12\nSame\n\n## 09:12\nSame\n";
        NoteEdits.Entry second=MemoryCatalog.parse(d,duplicate).get(1).edit;
        check(NoteEdits.replace(duplicate,duplicate,second,"Different").contains("Same\n\n## 09:12\n\nDifferent"),"select exact duplicate when unchanged");
        rejects(()->NoteEdits.replace(duplicate+"\n## 17:00\nNew",duplicate,second,"Different"));
        String pending="# "+d+"\n\n## 09:12\n"+link+"\n\n"+NoteFormat.PENDING+"\n";
        NoteEdits.Entry pe=MemoryCatalog.parse(d,pending).get(0).edit;
        check(!NoteFormat.needsTranscript(NoteEdits.replace(pending,pending,pe,"Manual transcription"),d,name),"manual pending correction");
        rejects(()->NoteEdits.replace(NoteFormat.insertTranscript(pending,d,name,"New background transcript"),pending,pe,"Manual transcription"));
        String legacy="# "+d+"\r\n\r\n## 09:12:00 — Voice memo\r\n<!-- 2026-12-16T09:12:00-05:00 -->\r\n"+link+"\r\n\r\nOld\r\n";
        String edit=NoteEdits.replace(legacy,legacy,MemoryCatalog.parse(d,legacy).get(0).edit,"New");
        check(edit.contains("## 09:12:00 — Voice memo\r\n")&&edit.contains("New\r\n")&&edit.contains(link),"legacy CRLF and metadata");
        String intro="# "+d+"\n\nThe introduction\n\n## 09:00\nLater\n";
        String changed=NoteEdits.replace(intro,intro,MemoryCatalog.parse(d,intro).get(0).edit,"Edited introduction");
        check(changed.startsWith("# "+d+"\n")&&changed.contains("Later")&&changed.contains("Edited introduction"),"untimed notes and date kept");
        System.out.println("PASS: "+n+" entry-edit and conflict assertions");
    }
}
