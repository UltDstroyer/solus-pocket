package me.solus.pocket;
import java.time.*;
import java.util.*;
final class CatalogSummaryTest {
    static int n;
    static void check(boolean condition,String name){n++;if(!condition)throw new AssertionError(name);}
    public static void main(String[] args)throws Exception{
        LocalDate date=LocalDate.of(2026,12,15);
        String raw="# "+date+"\n## 19:03\nI decided to study Rust.\nTopics: programming\n\n## 08:01:23 — Voice memo\n<!-- 2026-12-15T08:01:23-05:00 -->\n[Audio](../Audio/"+date+"/2026-12-15_08-01-23_000_abcd1234.wav)\n\nTalked to Rose.\nPeople: Rose\n\n## 08:01\nSecond memory. #research\n";
        List<MemoryCatalog.Record> entries=MemoryCatalog.parse(date,raw);
        check(entries.size()==3,"all entries");
        check(entries.get(0).time.equals("08:01")&&entries.get(1).time.equals("08:01")&&entries.get(2).time.equals("19:03"),"chronological stable same-minute sort");
        check(entries.get(0).audio.endsWith("abcd1234.wav"),"original audio preserved");
        MemoryCatalog cat=new MemoryCatalog();cat.add(date,entries);
        LocalDate next=date.plusDays(1);
        cat.add(next,MemoryCatalog.parse(next,"# "+next+"\n## 11:00\nReviewed paper with @Rose and #research.\n"));
        cat.linkLiteralMentions();
        check(cat.people.get("rose").size()==2,"explicit people index");
        check(cat.topics.get("research").size()==2&&cat.topics.containsKey("programming"),"topic index");
        check(cat.decisions.size()==1&&cat.decisions.get(0).day.equals(date),"decision candidates");
        check(cat.matching(Collections.singleton("rust")).equals(Collections.singleton(date)),"term index");
        check(!MemoryCatalog.text(entries,"morning",false).contains("Rust"),"period membership");
        check(!MemoryCatalog.text(entries,"",true).contains("Rose"),"decision-only");
        final Map<String,String> cache=new HashMap<>();final int[] calls={0};
        SummaryEngine.Cache c=new SummaryEngine.Cache(){
            public String get(String name,String fp){return cache.get(name+"|"+fp);}
            public void put(String name,String fp,String s){cache.put(name+"|"+fp,s);}
        };
        SummaryEngine.Generate gen=p->{calls[0]++;check(p.length()<6500,"bounded model prompt");return "Recorded summary.";};
        SummaryEngine.Result first=SummaryEngine.daily(cat,date,"model-A",c,gen);
        check(!first.cached&&first.sources.equals(Collections.singletonList(date))&&calls[0]==1,"daily generation");
        check(SummaryEngine.daily(cat,date,"model-A",c,gen).cached&&calls[0]==1,"daily cached");
        SummaryEngine.Result week=SummaryEngine.weekly(cat,date.minusDays(1),"model-A",c,gen);
        check(week.sources.size()==2&&calls[0]==3,"weekly reuses completed daily summary");
        check(SummaryEngine.weekly(cat,date.minusDays(1),"model-A",c,gen).cached&&calls[0]==3,"weekly cached");
        cat.add(date.plusDays(2),MemoryCatalog.parse(date.plusDays(2),"# "+date.plusDays(2)+"\n## 09:00\n"+"Long note. ".repeat(1800)));
        SummaryEngine.daily(cat,date.plusDays(2),"model-A",c,gen);
        check(calls[0]>4,"long note chunked and reduced");
        check(!SummaryEngine.daily(cat,date,"model-B",c,gen).cached,"model change invalidates");
        check(SummaryEngine.previousWeekStart(LocalDate.of(2026,12,17)).equals(LocalDate.of(2026,12,7)),"last calendar week");
        check(SummaryEngine.daily(cat,date.minusYears(1),"model-A",c,gen).sources.isEmpty(),"no invented empty-day summary");
        check(SummaryEngine.daily(cat,date,"model-A",c,null).text.contains("No language model"),"no-model fallback labeled");
        System.out.println("PASS: "+n+" catalog/summary assertions");
    }
}
