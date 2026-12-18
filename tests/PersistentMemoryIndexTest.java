package me.solus.pocket;
import java.io.*;
import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

final class PersistentMemoryIndexTest {
    static int checks;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    interface Attempt{void run()throws IOException;}
    static void rejects(Attempt a,String name)throws IOException{try{a.run();throw new AssertionError(name);}catch(IOException expected){checks++;}}
    static byte[] header(int id){byte[] h=new byte[20];h[0]='S';h[1]='V';h[2]='F';h[3]='1';h[19]=(byte)id;return h;}
    static class Fake implements PersistentMemoryIndex.Access{
        PersistentMemoryIndex.Day disk,fresh;byte[] header;int restores,reads,builds,writes;boolean corrupt,writeError,sourceError;
        Fake(PersistentMemoryIndex.Day day){disk=fresh=day;header=day.stamp.header;}
        public PersistentMemoryIndex.Day restore()throws IOException{restores++;if(corrupt)throw new IOException("corrupt");return disk;}
        public byte[] sourceHeader(){reads++;return header;}
        public PersistentMemoryIndex.Day rebuild()throws IOException{builds++;if(sourceError)throw new IOException("source");return fresh;}
        public void persist(PersistentMemoryIndex.Day day)throws IOException{writes++;if(writeError)throw new IOException("storage");disk=day;}
    }
    public static void main(String[] args)throws Exception{
        LocalDate date=LocalDate.of(2026,12,18),other=date.minusDays(1);
        String text="# "+date+"\n## 09:00\nI decided to discuss sleep in therapy. @Alex #wellness Café.\n\n## 10:00\nNovel idea: a protagonist grows plants.\n";
        List<MemoryCatalog.Record> records=MemoryCatalog.parse(date,text);
        byte[] key=new byte[32];Arrays.fill(key,(byte)42);
        PersistentMemoryIndex.Stamp stamp=new PersistentMemoryIndex.Stamp("content://example/day",4,900,header(1));
        PersistentMemoryIndex.Day day=new PersistentMemoryIndex.Day(date,stamp,records);
        ByteArrayOutputStream out=new ByteArrayOutputStream();PersistentMemoryIndex.write(out,day,key,"test");byte[] encrypted=out.toByteArray();
        check(!new String(encrypted,StandardCharsets.UTF_8).contains("discuss sleep"),"no cleartext journal");
        PersistentMemoryIndex.Day cached=PersistentMemoryIndex.read(new ByteArrayInputStream(encrypted),key,"test",date);
        check(cached.stamp.sameMetadata(stamp)&&Arrays.equals(cached.stamp.header,stamp.header),"source identity preserved");
        check(cached.records.size()==records.size(),"record count");
        for(int i=0;i<records.size();i++){MemoryCatalog.Record a=records.get(i),b=cached.records.get(i);
            check(a.id.equals(b.id)&&a.time.equals(b.time)&&a.text.equals(b.text)&&a.audio.equals(b.audio)&&a.decision==b.decision,"record fields");
            check(a.people.equals(b.people)&&a.topics.equals(b.topics)&&a.autoTags.equals(b.autoTags)&&a.keywords.equals(b.keywords)&&b.edit==null,"precomputed fields");
        }
        MemoryCatalog before=new MemoryCatalog(),after=new MemoryCatalog();before.add(date,records);after.add(date,cached.records);
        check(before.terms.equals(after.terms)&&before.tags.equals(after.tags),"same postings");
        check(MemoryIndex.search(after,"What did I want to talk about in therapy?",date).total==1,"focused retrieval restored");
        after.addBatch(Collections.emptyMap(),Collections.singleton(date));check(after.terms.isEmpty()&&after.tags.isEmpty()&&after.byId.isEmpty(),"deleted day removed");
        byte[] tampered=encrypted.clone();tampered[tampered.length/2]^=1;
        rejects(()->PersistentMemoryIndex.read(new ByteArrayInputStream(tampered),key,"test",date),"tampering");
        rejects(()->PersistentMemoryIndex.read(new ByteArrayInputStream(Arrays.copyOf(encrypted,encrypted.length-2)),key,"test",date),"truncation");
        rejects(()->PersistentMemoryIndex.read(new ByteArrayInputStream(encrypted),new byte[32],"test",date),"wrong key");
        rejects(()->PersistentMemoryIndex.read(new ByteArrayInputStream(encrypted),key,"different",date),"wrong vault scope");
        rejects(()->PersistentMemoryIndex.read(new ByteArrayInputStream(encrypted),key,"test",other),"wrong date");
        Fake f=new Fake(cached);
        check(PersistentMemoryIndex.resolve(stamp,null,f)==cached&&f.restores==1&&f.reads==1&&f.builds==0,"cold cache avoids note parse");
        check(PersistentMemoryIndex.resolve(stamp,cached,f)==cached&&f.restores==1&&f.reads==1&&f.builds==0,"warm cache avoids file reads");
        PersistentMemoryIndex.Stamp edited=new PersistentMemoryIndex.Stamp(stamp.document,5,900,header(2));
        f.fresh=new PersistentMemoryIndex.Day(date,edited,MemoryCatalog.parse(date,"## 09:00\nI decided to discuss gardening."));
        check(PersistentMemoryIndex.resolve(edited,cached,f)==f.fresh&&f.builds==1&&f.writes==1,"edit rebuilds changed day");
        after.add(date,f.fresh.records);check(MemoryIndex.search(after,"therapy",date).hits.isEmpty(),"stale therapy postings removed");
        f=new Fake(cached);f.header=header(3);check(PersistentMemoryIndex.resolve(stamp,null,f)==f.fresh&&f.builds==1,"changed source ID rebuild");
        f=new Fake(cached);f.corrupt=true;check(PersistentMemoryIndex.resolve(stamp,null,f)==cached&&f.builds==1&&f.writes==1,"corrupt cache rebuild");
        f=new Fake(cached);f.writeError=true;f.corrupt=true;check(PersistentMemoryIndex.resolve(stamp,null,f)==cached,"failed cache write recoverable");
        f=new Fake(cached);f.fresh=new PersistentMemoryIndex.Day(date,new PersistentMemoryIndex.Stamp(stamp.document,0,-1,header(1)),records);
        check(PersistentMemoryIndex.resolve(f.fresh.stamp,cached,f)==f.fresh&&f.restores==0&&f.builds==1&&f.writes==0,"missing metadata reread without persisting");
        final Fake broken=new Fake(cached);broken.corrupt=true;broken.sourceError=true;
        rejects(()->PersistentMemoryIndex.resolve(stamp,null,broken),"source failures not hidden");
        System.out.println("PASS: "+checks+" persistent encrypted-index assertions");
    }
}
