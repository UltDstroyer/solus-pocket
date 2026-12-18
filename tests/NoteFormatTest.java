package me.solus.pocket;
import java.time.*;
import java.util.*;
final class NoteFormatTest {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        LocalDate d=LocalDate.parse("2026-12-16");
        String a="2026-12-16_09-12-00_000_aaaa1111.wav";
        String b="2026-12-16_09-12-15_000_bbbb2222.wav";
        String c="2026-12-16_18-33-00_000_cccc3333.wav";
        String raw="# "+d+"\n## 09:12:00 — Voice memo\n<!-- 2026-12-16T09:12:00-05:00 -->\n<!-- voice:1234 -->\n"+NoteFormat.audioLink(d,a)+"\n\nFirst memory.\n\n## 10:00 — Text entry\nTyped note.\n";
        check(!NoteFormat.needsTranscript(raw,d,a),"existing transcript");
        check(NoteFormat.needsTranscript(raw,d,b),"orphan audio found");
        String both=NoteFormat.ensureAudio(raw,d,b);
        check(NoteFormat.needsTranscript(both,d,b),"pending recording");
        both=NoteFormat.insertTranscript(both,d,b,"Second memory.");
        check(both.contains("First memory.")&&both.contains("Second memory.")&&both.contains("Typed note."),"retain all entries despite same-minute time");
        String all=NoteFormat.insertTranscript(both,d,c,"Third memory.");
        check(all.contains("Third memory.")&&all.contains("First memory.")&&all.contains("Second memory."),"recover missing link and transcript");
        check(all.equals(NoteFormat.insertTranscript(all,d,c,"Do not replace")),"retry is idempotent");
        check(all.equals(NoteFormat.ensureAudio(all,d,c)),"no duplicate links");
        String pending="# "+d+"\n## 09:12\n"+NoteFormat.audioLink(d,b)+"\n\n"+NoteFormat.PENDING+"\n\nMy own followup.\n\n## 11:00\nDon't erase.\n";
        pending=NoteFormat.insertTranscript(pending,d,b,"Recovered.");
        check(pending.contains("Recovered.")&&pending.contains("My own followup.")&&pending.contains("Don't erase."),"preserve text adjacent to pending marker");
        String compact=NoteFormat.compact(all);
        check(compact.contains("09:12")&&compact.contains("18:33")&&!compact.contains("09:12:00")&&!compact.contains("Voice memo"),"minute-only headings");
        check(!compact.contains("<!--")&&!compact.contains(".wav")&&!compact.contains("# "+d),"strip storage metadata");
        check(compact.contains("First memory.")&&compact.contains("Second memory.")&&compact.contains("Third memory."),"keep transcript content");
        check(NoteFormat.header(ZonedDateTime.parse("2026-12-16T19:04:30-05:00")).equals("## 19:04\n"),"new note timestamp");
        check(NoteFormat.compact(compact).equals(compact),"compaction idempotent");
        System.out.println("PASS: 13 note-format and recovery assertions");
    }
}
