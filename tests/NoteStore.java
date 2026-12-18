package me.solus.pocket;
import java.util.*;
import java.time.*;
final class NoteStore {
    static final class Entry {final String name,uri;Entry(String n){name=n+".md";uri=n;}}
    private final Map<String,String> fixture=new HashMap<>();
    void add(String d,String s){fixture.put(d,s);}
    List<Entry> notes(){ArrayList<Entry> out=new ArrayList<>();for(String d:fixture.keySet())out.add(new Entry(d));out.sort((a,b)->b.name.compareTo(a.name));return out;}
    MemoryCatalog catalog(){MemoryCatalog c=new MemoryCatalog();for(String day:fixture.keySet()){LocalDate d=LocalDate.parse(day);c.add(d,MemoryCatalog.parse(d,fixture.get(day)));}c.linkLiteralMentions();return c;}
    String read(String uri){return fixture.get(uri);}
}
