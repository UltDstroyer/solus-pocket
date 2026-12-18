package me.solus.pocket;
import java.time.*;
import java.util.*;
import java.util.regex.*;

/** Date and term hash indexes; no identity inference or cloud embeddings. */
final class MemoryCatalog {
    private static final Pattern HEADER=Pattern.compile("(?m)^## (\\d{2}:\\d{2})(?::\\d{2})?(?: — (?:Voice memo|Text entry))?[\\t ]*$");
    private static final Pattern AUDIO=Pattern.compile("(?m)^\\[Audio\\]\\(\\.\\./Audio/\\d{4}-\\d{2}-\\d{2}/([^\\n)]+)\\)");
    private static final Pattern TAG=Pattern.compile("(?m)(?<![\\p{L}\\p{N}])([@#])([\\p{L}\\p{N}_-]{2,40})");
    private static final Pattern FIELD=Pattern.compile("(?im)^(People|Topics|Tags):[ \\t]*(.+)$");
    private static final Pattern DECISION=Pattern.compile("(?i)\\b(?:decision:|I decided\\b|I chose\\b|I have decided\\b|my decision\\b)");
    static class Record {
        final LocalDate day;final String time,audio,text;final Set<String> people=new TreeSet<>(),topics=new TreeSet<>();final boolean decision; NoteEdits.Entry edit;
        Record(LocalDate day,String time,String audio,String raw){
            this.day=day;this.time=time;this.audio=audio;this.text=NoteFormat.compact(raw);
            Matcher tags=TAG.matcher(text);while(tags.find())(tags.group(1).equals("@")?people:topics).add(tags.group(2).toLowerCase(Locale.ROOT));
            Matcher f=FIELD.matcher(text);while(f.find())for(String x:f.group(2).split(",")){
                String t=x.trim().toLowerCase(Locale.ROOT);if(!t.isEmpty()&&t.length()<=80)(f.group(1).equalsIgnoreCase("People")?people:topics).add(t);
            }
            decision=DECISION.matcher(text).find();
        }
        String plain(){return (time.isEmpty()?"":time+"\n")+text;}
        boolean pending(){return text.isEmpty()||text.contains("[Audio not transcribed]");}
    }
    final NavigableMap<LocalDate,List<Record>> dates=new TreeMap<>();
    final Map<String,Set<LocalDate>> terms=new HashMap<>();
    final Map<String,List<Record>> people=new TreeMap<>(),topics=new TreeMap<>();
    final List<Record> decisions=new ArrayList<>();
    static List<Record> parse(LocalDate day,String raw){
        ArrayList<Record> records=new ArrayList<>();
        for(NoteEdits.Entry part:NoteEdits.entries(raw)){
            Record r=record(day,part.time,part.body);
            r.edit=part;
            if(!r.text.isEmpty()||!r.audio.isEmpty())records.add(r);
        }
        // Stable sorting retains capture order for two entries recorded in the same minute.
        records.sort(Comparator.comparing(r->r.time));return records;
    }
    private static Record record(LocalDate day,String time,String raw){Matcher m=AUDIO.matcher(raw);String name=m.find()?m.group(1):"";return new Record(day,time,NoteFormat.knownAudio(day,name)?name:"",raw);}
    void add(LocalDate date,List<Record> records){
        dates.put(date,records);
        for(Record r:records){
            for(String word:words(r.text))terms.computeIfAbsent(word,k->new HashSet<>()).add(date);
            for(String tag:r.people)people.computeIfAbsent(tag,k->new ArrayList<>()).add(r);
            for(String tag:r.topics)topics.computeIfAbsent(tag,k->new ArrayList<>()).add(r);
            if(r.decision)decisions.add(r);
        }
    }
    /** Once a user labels a name/topic, find literal mentions in other records too. */
    void linkLiteralMentions(){
        for(Map.Entry<String,List<Record>> e:people.entrySet())link(e.getKey(),e.getValue());
        for(Map.Entry<String,List<Record>> e:topics.entrySet())link(e.getKey(),e.getValue());
    }
    private void link(String label,List<Record> hits){
        Pattern boundary=Pattern.compile("(?iU)(?<![\\p{L}\\p{N}])"+Pattern.quote(label)+"(?![\\p{L}\\p{N}])");
        Set<Record> seen=new HashSet<>(hits);
        for(List<Record> day:dates.values())for(Record r:day)if(!seen.contains(r)&&boundary.matcher(r.text).find()){hits.add(r);seen.add(r);}
    }
    static Set<String> words(String raw){Set<String> out=new HashSet<>();for(String w:raw.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))if(w.length()>2&&!w.matches("\\d+"))out.add(w);return out;}
    Set<LocalDate> matching(Set<String> keys){
        Set<LocalDate> out=new HashSet<>();for(String k:keys){Set<LocalDate> hits=terms.get(k);if(hits!=null)out.addAll(hits);}return out;
    }
    static String text(List<Record> records,String period,boolean decisionOnly){
        StringBuilder b=new StringBuilder();
        for(Record r:records){
            if(decisionOnly&&!r.decision)continue;
            if(!period.isEmpty()){
                if(r.time.isEmpty())continue;int h=Integer.parseInt(r.time.substring(0,2));
                if(!(period.equals("morning")?h<12:period.equals("afternoon")?h>=12&&h<17:h>=17&&h<24))continue;
            }
            if(b.length()>0)b.append("\n\n");b.append(r.plain());
        }
        return b.toString().trim();
    }
}
