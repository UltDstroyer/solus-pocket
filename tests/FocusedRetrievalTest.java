package me.solus.pocket;
import java.time.*;
import java.util.*;

final class FocusedRetrievalTest {
    static int checks;
    static final LocalDate TODAY=LocalDate.of(2026,12,18);
    static void check(boolean good,String name){if(!good)throw new AssertionError(name);checks++;}
    static List<MemoryCatalog.Record> day(LocalDate date,String... entries){
        return MemoryCatalog.parse(date,"# "+date+"\n"+String.join("\n\n",entries));
    }
    public static void main(String[] args){
        MemoryCatalog catalog=new MemoryCatalog();
        Map<LocalDate,List<MemoryCatalog.Record>> samples=new HashMap<>();
        for(int i=2;i<=401;i++){
            LocalDate d=TODAY.minusDays(i);
            samples.put(d,day(d,"## 08:00\nI wanted to talk about my gardening plan and a new idea. I need to discuss it tomorrow."));
        }
        samples.put(TODAY,day(TODAY,
            "## 08:00\nI wanted to discuss the layout of my website.",
            "## 08:10\nFor therapy, I want to discuss my sleep routine.",
            "## 08:20\nAn appointment with a dentist.",
            "## 08:30\nWhat if I designed an app for plants?",
            "## 08:40\nMy novel might include a garden where the protagonist can speak to plants.",
            "## 09:00\nI decided to bring a list of questions to my therapist.",
            "## 09:10\nI decided to plant tomatoes.",
            "## 09:20\nThe counselor's office was closed."));
        LocalDate yesterday=TODAY.minusDays(1);
        samples.put(yesterday,day(yesterday,
            "## 10:00\nQuestions about setting boundaries.\nTags: therapy-session",
            "## 11:00\nI wanted to talk about a garden.",
            "## 12:00\nI met my counselor."));
        catalog.addBatch(samples,Collections.emptySet());
        String question="What did I want to talk about in therapy?";
        MemoryIndex.SearchResult result=MemoryIndex.search(catalog,question,TODAY);
        check(MemoryIndex.queryKeys(question).equals(Collections.singleton("therapy")),"query filler removed, therapy is the anchor");
        check(result.indexed&&result.total==5&&result.hits.size()==5,"therapy postings exclude 400+ distractors");
        check(result.hits.stream().allMatch(h->!h.time.isEmpty()&&!h.id.isEmpty()),"entry-level sources with timestamps");
        check(result.hits.stream().noneMatch(h->h.text.contains("gardening")||h.text.contains("website")||h.text.contains("dentist")),"distractors absent");
        check(result.hits.stream().anyMatch(h->h.text.contains("counselor")),"counselor alias");
        check(result.hits.stream().anyMatch(h->h.text.contains("therapist")),"therapist alias");
        check(result.hits.stream().anyMatch(h->h.text.contains("setting boundaries")),"manual therapy-session tag");
        check(result.hits.get(0).text.contains("sleep routine"),"explicit agenda outranks routine mention");
        check(MemoryIndex.search(catalog,"What issues did I want to bring up with my therapist?",TODAY).total==5,"therapy synonyms and weak nouns");
        check(MemoryIndex.search(catalog,"What therapy topics did I want to discuss yesterday?",TODAY).total==2,"date restriction");
        check(MemoryIndex.search(catalog,"When did I see an orthodontist?",TODAY).hits.isEmpty(),"no expansion when an indexed query fails");
        check(MemoryIndex.search(catalog,"What did I want to talk about?",TODAY).needsSubject,"subjectless query asks for clarification");
        check(MemoryIndex.search(catalog,"What did I want to talk about yesterday?",TODAY).hits.get(0).day.equals(yesterday),"explicit date overview allowed");
        check(MemoryIndex.search(catalog,"What decisions have I made recently?",TODAY).total==2,"decision index preserves all recent decision candidates");
        MemoryIndex.SearchResult decisions=MemoryIndex.search(catalog,"What decisions did I make about therapy?",TODAY);
        check(decisions.total==1&&decisions.hits.get(0).text.contains("therapist"),"decision queries retain topic restriction");
        check(MemoryIndex.search(catalog,"What book ideas have I come up with?",TODAY).total==1,"unrelated creative project excluded from book ideas");
        MemoryIndex.SearchResult general=MemoryIndex.search(catalog,"What did I want to talk about regarding the website?",TODAY);
        check(general.total==1&&general.hits.get(0).text.contains("website"),"generic natural-language lookup uses subject");
        check(MemoryIndex.search(catalog,"What book ideas did I want to discuss in therapy?",TODAY).total==0,"combined topic constraints");
        String prompt=MemoryIndex.prompt(question,result.hits,ZonedDateTime.of(TODAY,LocalTime.NOON,ZoneId.of("UTC")));
        check(!prompt.contains("gardening")&&!prompt.contains("website"),"unrelated source text absent from actual model prompt");
        check(prompt.contains("silently omit unrelated")&&prompt.contains("recorded intentions")&&prompt.contains("using 'you' and 'your'"),"answer relevance and grounding instructions");
        String batch=MemoryIndex.topicPrompt("List all mentions of therapists",result.hits,ZonedDateTime.of(TODAY,LocalTime.NOON,ZoneId.of("UTC")));
        check(batch.contains("No relevant items in this batch.")&&!batch.contains("Focus on topics the notes explicitly"),"batch instructions do not change non-agenda query intent");
        check(AutoTags.canonical("counselling").equals("therapy")&&AutoTags.classify("Meeting a psychotherapist.").contains("therapy"),"therapy taxonomy aliases");
        check(!AutoTags.classify("I wanted to talk about a website.").contains("therapy"),"no inferred therapy tag from vague language");
        System.out.println("PASS: "+checks+" focused indexed-retrieval assertions");
    }
}
