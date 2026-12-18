package me.solus.pocket;
import java.time.*;
import java.util.*;
import java.util.regex.*;

/** In-memory entry-level inverted indexes; decrypted content is never persisted by this class. */
final class MemoryCatalog {
    private static final Pattern AUDIO=Pattern.compile("(?m)^\\[Audio\\]\\(\\.\\./Audio/\\d{4}-\\d{2}-\\d{2}/([^\\n)]+)\\)");
    private static final Pattern TAG=Pattern.compile("(?m)(?<![\\p{L}\\p{N}])([@#])([\\p{L}\\p{N}_-]{2,40})");
    private static final Pattern FIELD=Pattern.compile("(?im)^(People|Topics|Tags):[ \\t]*(.+)$");
    private static final Pattern DECISION=Pattern.compile("(?i)\\b(?:decision:|I decided\\b|I chose\\b|I have decided\\b|my decision\\b)");
    private static final Pattern ID=Pattern.compile("(?m)^<!-- entry:([a-f0-9-]{36}) -->[\\t ]*$");
    static class Record {
        final LocalDate day;final String time,audio,text;final Set<String> people=new TreeSet<>(),topics=new TreeSet<>(),autoTags,keywords;final boolean decision; NoteEdits.Entry edit;
        String id="";
        Record(LocalDate day,String time,String audio,String raw){
            this.day=day;this.time=time;this.audio=audio;this.text=NoteFormat.compact(raw);
            Matcher tags=TAG.matcher(text);while(tags.find())(tags.group(1).equals("@")?people:topics).add(tags.group(2).toLowerCase(Locale.ROOT));
            Matcher f=FIELD.matcher(text);while(f.find())for(String x:f.group(2).split(",")){
                String t=x.trim().toLowerCase(Locale.ROOT);if(!t.isEmpty()&&t.length()<=80)(f.group(1).equalsIgnoreCase("People")?people:topics).add(t);
            }
            decision=DECISION.matcher(text).find();autoTags=Collections.unmodifiableSet(AutoTags.classify(text));keywords=Collections.unmodifiableSet(words(text));
        }
        // Restored entries keep already-derived metadata; no text tokenization or tagging.
        Record(LocalDate day,String time,String audio,String text,String id,Set<String> people,Set<String> topics,Set<String> autoTags,Set<String> keywords,boolean decision){
            this.day=day;this.time=time;this.audio=audio;this.text=text;this.id=id;this.decision=decision;
            this.people.addAll(people);this.topics.addAll(topics);
            this.autoTags=Collections.unmodifiableSet(new TreeSet<>(autoTags));this.keywords=Collections.unmodifiableSet(new HashSet<>(keywords));
        }
        String plain(){return (time.isEmpty()?"":time+"\n")+text;}
        boolean pending(){return text.isEmpty()||text.contains("[Audio not transcribed]");}
        Set<String> tagKeys(){Set<String> out=new HashSet<>(autoTags);for(String t:topics){String k=AutoTags.canonical(t);if(!k.isEmpty())out.add(k);}return out;}
    }
    final NavigableMap<LocalDate,List<Record>> dates=new TreeMap<>();
    final Map<String,Record> byId=new HashMap<>();
    final Map<String,Set<String>> terms=new HashMap<>(),tags=new HashMap<>();
    final Map<String,List<Record>> people=new TreeMap<>(),topics=new TreeMap<>(),automatic=new TreeMap<>();
    final List<Record> decisions=new ArrayList<>();
    MemoryCatalog(){}
    /** Snapshot copy preserves previously published readers; postings for unchanged records need no retokenization. */
    MemoryCatalog(MemoryCatalog previous){
        dates.putAll(previous.dates);byId.putAll(previous.byId);copyPosts(previous.terms,terms);copyPosts(previous.tags,tags);
    }
    private static void copyPosts(Map<String,Set<String>> from,Map<String,Set<String>> to){
        for(Map.Entry<String,Set<String>> e:from.entrySet())to.put(e.getKey(),new HashSet<>(e.getValue()));
    }
    static List<Record> parse(LocalDate day,String raw){
        ArrayList<Record> records=new ArrayList<>();Map<String,Integer> seen=new HashMap<>();
        for(NoteEdits.Entry part:NoteEdits.entries(raw)){
            Matcher m=AUDIO.matcher(part.body);String name=m.find()?m.group(1):"";
            Record r=new Record(day,part.time,NoteFormat.knownAudio(day,name)?name:"",part.body);
            r.edit=part;if(r.text.isEmpty()&&r.audio.isEmpty())continue;
            Matcher marker=ID.matcher(part.body);
            String base=day+"/"+(!r.audio.isEmpty()?"audio:"+r.audio:marker.find()?"entry:"+marker.group(1):"legacy:"+r.time);
            int n=seen.getOrDefault(base,0);seen.put(base,n+1);r.id=base+(n==0?"":"#"+n);
            records.add(r);
        }
        records.sort(Comparator.comparing(r->r.time));return records;
    }
    private static void post(Map<String,Set<String>> map,String key,String id,boolean add){
        if(add){map.computeIfAbsent(key,k->new HashSet<>()).add(id);return;}
        Set<String> old=map.get(key);if(old!=null){old.remove(id);if(old.isEmpty())map.remove(key);}
    }
    void remove(LocalDate date){
        List<Record> old=dates.remove(date);if(old==null)return;
        for(Record r:old){byId.remove(r.id);for(String w:r.keywords)post(terms,w,r.id,false);for(String t:r.tagKeys())post(tags,t,r.id,false);}
    }
    void add(LocalDate date,List<Record> records){
        remove(date);dates.put(date,Collections.unmodifiableList(new ArrayList<>(records)));
        for(Record r:records){
            byId.put(r.id,r);for(String w:r.keywords)post(terms,w,r.id,true);for(String t:r.tagKeys())post(tags,t,r.id,true);
        }
        // Views stay available for callers constructing a catalog incrementally.
        rebuildViews(false);
    }
    void addBatch(Map<LocalDate,List<Record>> replacements,Set<LocalDate> removed){
        for(LocalDate d:removed)remove(d);
        for(Map.Entry<LocalDate,List<Record>> e:replacements.entrySet()){
            remove(e.getKey());dates.put(e.getKey(),Collections.unmodifiableList(new ArrayList<>(e.getValue())));
            for(Record r:e.getValue()){byId.put(r.id,r);for(String w:r.keywords)post(terms,w,r.id,true);for(String t:r.tagKeys())post(tags,t,r.id,true);}
        }
        rebuildViews(true);
    }
    void linkLiteralMentions(){rebuildViews(true);}
    private void rebuildViews(boolean link){
        people.clear();topics.clear();automatic.clear();decisions.clear();
        for(List<Record> day:dates.values())for(Record r:day){
            for(String t:r.people)people.computeIfAbsent(t,k->new ArrayList<>()).add(r);
            for(String t:r.topics)topics.computeIfAbsent(t,k->new ArrayList<>()).add(r);
            for(String t:r.autoTags)automatic.computeIfAbsent(t,k->new ArrayList<>()).add(r);
            if(r.decision)decisions.add(r);
        }
        if(link){for(Map.Entry<String,List<Record>> e:people.entrySet())link(e.getKey(),e.getValue());for(Map.Entry<String,List<Record>> e:topics.entrySet())link(e.getKey(),e.getValue());}
    }
    private void link(String label,List<Record> hits){
        Pattern boundary=Pattern.compile("(?iU)(?<![\\p{L}\\p{N}])"+Pattern.quote(label)+"(?![\\p{L}\\p{N}])");
        Set<Record> seen=new HashSet<>(hits);Set<String> keys=words(label);
        Collection<Record> scan;
        if(keys.isEmpty())scan=byId.values();else scan=matchEntries(keys,false);
        for(Record r:scan)if(!seen.contains(r)&&boundary.matcher(r.text).find()){hits.add(r);seen.add(r);}
    }
    static Set<String> words(String raw){
        Set<String> out=new HashSet<>();
        for(String w:raw.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))if(w.length()>2&&!w.matches("\\d+")){
            out.add(w);
            // Limited plural normalization, not an English stemmer.
            if(w.length()>4&&w.endsWith("ies"))out.add(w.substring(0,w.length()-3)+"y");
            else if(w.length()>3&&w.endsWith("s")&&!w.endsWith("ss")&&!w.endsWith("us"))out.add(w.substring(0,w.length()-1));
        }
        return out;
    }
    Set<Record> matchEntries(Set<String> keys,boolean tagOnly){
        Set<Record> out=new LinkedHashSet<>();for(String k:keys){
            if(!tagOnly){Set<String> ids=terms.get(k);if(ids!=null)for(String id:ids){Record r=byId.get(id);if(r!=null)out.add(r);}}
            String tag=AutoTags.canonical(k);Set<String> ids=tags.get(tag);if(ids!=null)for(String id:ids){Record r=byId.get(id);if(r!=null)out.add(r);}
        }return out;
    }
    Set<LocalDate> matching(Set<String> keys){Set<LocalDate> out=new HashSet<>();for(Record r:matchEntries(keys,false))out.add(r.day);return out;}
    static String text(List<Record> records,String period,boolean decisionOnly){
        StringBuilder b=new StringBuilder();
        for(Record r:records){if(!eligible(r,period,decisionOnly))continue;if(b.length()>0)b.append("\n\n");b.append(r.plain());}
        return b.toString().trim();
    }
    static boolean eligible(Record r,String period,boolean decisionOnly){
        if(decisionOnly&&!r.decision)return false;
        if(!period.isEmpty()){if(r.time.isEmpty())return false;int h=Integer.parseInt(r.time.substring(0,2));return period.equals("morning")?h<12:period.equals("afternoon")?h>=12&&h<17:h>=17&&h<24;}return true;
    }
}
