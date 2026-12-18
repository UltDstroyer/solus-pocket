package me.solus.pocket;
import java.time.*;
import java.util.*;
final class AutoTagsIndexTest {
    static int n;
    static void check(boolean x,String msg){n++;if(!x)throw new AssertionError(msg);}
    static LocalDate day=LocalDate.of(2026,12,18);
    static String note(String... entries){return "# "+day+"\n"+String.join("\n\n",entries)+"\n";}
    static MemoryCatalog one(String raw){MemoryCatalog c=new MemoryCatalog();c.add(day,MemoryCatalog.parse(day,raw));c.linkLiteralMentions();return c;}
    public static void main(String[] args)throws Exception{
        String id="12345678-1234-4234-8234-123456789abc";
        String id2="12345678-1234-4234-8234-123456789abd";
        String raw=note("## 08:00\n<!-- entry:"+id+" -->\nMy novel could have a magic system where memories become titles.",
            "## 08:00\n<!-- entry:"+id2+" -->\nI went to class and ate lunch.",
            "## 09:12\nWhat if the protagonist could remember erased people?",
            "## 10:00\nI read a book today.");
        MemoryCatalog c=one(raw);
        check(c.byId.size()==4,"distinct same-minute entries");
        check(c.automatic.get("book-idea").size()==2,"book ideas suggested independently");
        check(c.automatic.get("worldbuilding").size()==1,"worldbuilding detected");
        check(!AutoTags.classify("I read a book today").contains("book-idea"),"reading not creative writing");
        check(c.byId.get(day+"/entry:"+id).text.indexOf("<!--")<0,"ID excluded from visible text");
        check(c.matchEntries(Collections.singleton("lunch"),false).size()==1,"postings point to entry");
        check(c.matchEntries(Collections.singleton("memory"),false).size()==1,"plurals normalize");
        MemoryIndex.SearchResult result=MemoryIndex.search(c,"What book ideas have I come up with?",day);
        check(result.topic&&result.total==2,"book question tag expansion");
        check(result.hits.stream().noneMatch(h->h.text.contains("lunch")||h.text.contains("read a book")),"unrelated same day not supplied");
        check(result.hits.get(0).label().equals(day+" 08:00"),"minute source");
        check(!MemoryIndex.search(c,"Where did I mention lunch?",day).hits.get(0).text.contains("novel"),"keyword entry granularity");
        check(MemoryIndex.search(c,"What happened today?",day).hits.get(0).text.contains("lunch"),"date overview unchanged");
        MemoryCatalog.Record first=c.byId.get(day+"/entry:"+id);
        String corrected=NoteEdits.replace(raw,raw,first.edit,"Finished an algorithm assignment.");
        check(corrected.contains("<!-- entry:"+id+" -->"),"ID survives editing");
        MemoryCatalog updated=new MemoryCatalog(c);Map<LocalDate,List<MemoryCatalog.Record>> changes=new HashMap<>();changes.put(day,MemoryCatalog.parse(day,corrected));updated.addBatch(changes,Collections.emptySet());
        check(updated.byId.containsKey(day+"/entry:"+id),"typed ID stable");
        check(updated.matchEntries(Collections.singleton("algorithm"),false).size()==1,"new posting");
        check(updated.matchEntries(Collections.singleton("magic"),false).isEmpty(),"stale posting removed");
        check(c.matchEntries(Collections.singleton("magic"),false).size()==1,"old snapshot intact");
        check(MemoryIndex.search(updated,"What book ideas have I come up with?",day).total==1,"reclassification on correction");
        updated.addBatch(Collections.emptyMap(),Collections.singleton(day));
        check(updated.byId.isEmpty()&&updated.terms.isEmpty()&&updated.tags.isEmpty(),"delete removes all postings");
        check(AutoTags.canonical("Novel ideas").equals("book-idea"),"canonical tag aliases");
        check(one(note("## 12:00\nAn unexpected concept.\nTags: novel ideas")).matchEntries(Collections.singleton("book-idea"),true).size()==1,"manual alias indexed");
        check(AutoTags.classify("[Audio not transcribed]").isEmpty(),"pending entry no auto labels");
        MemoryCatalog large=new MemoryCatalog();Map<LocalDate,List<MemoryCatalog.Record>> bulk=new HashMap<>();
        for(int i=0;i<200;i++){LocalDate d=day.minusDays(i);bulk.put(d,MemoryCatalog.parse(d,"# "+d+"\n## 12:00\nMy novel could include a magic system concept "+i+"."));}
        large.addBatch(bulk,Collections.emptySet());
        MemoryIndex.SearchResult all=MemoryIndex.search(large,"What book ideas have I come up with?",day);
        check(all.total==200&&all.hits.size()==200,"no six-day truncation for topic queries");
        int count=0;for(List<MemoryIndex.Hit> batch:MemoryIndex.batches(all.hits,4400)){count+=batch.size();check(batch.stream().mapToInt(h->h.text.length()+h.label().length()+40).sum()<=4400,"bounded batch");}
        check(count==200,"all candidates represented");
        check(MemoryIndex.search(large,"What book ideas have I come up with yesterday?",day).total==1,"date filter with topic");
        String voice="2026-12-18_11-00-00_000_abcd1234.wav";
        MemoryCatalog v=one(note("## 11:00\n"+NoteFormat.audioLink(day,voice)+"\n\nMaybe the protagonist should have a secret."));
        check(v.byId.containsKey(day+"/audio:"+voice),"voice ID from original recording");
        check(v.automatic.containsKey("book-idea"),"transcribed voice text classified");
        System.out.println("PASS: "+n+" auto-tag and entry-index assertions");
    }
}
