package me.solus.pocket;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.*;
import java.time.LocalDate;
import java.util.*;

/** Disposable, authenticated, versioned per-day index snapshots. No plaintext file is written. */
final class PersistentMemoryIndex {
    // Bump whenever entry parsing, normalization or automatic tag rules change.
    static final int VERSION=1, MAGIC=0x534d4931, HEADER_BYTES=20;
    static final int MAX_BYTES=32*1024*1024, MAX_TEXT=8*1024*1024, MAX_RECORDS=65536, MAX_KEYS=500000;
    static final String EXT=".idx.solus";

    static final class Stamp {
        final String document;
        final long modified,size;
        final byte[] header;
        Stamp(String document,long modified,long size,byte[] header){
            this.document=document;this.modified=modified;this.size=size;this.header=header==null?null:header.clone();
        }
        boolean reliable(){return modified>0&&size>=HEADER_BYTES&&!document.isEmpty();}
        boolean sameMetadata(Stamp other){return other!=null&&reliable()&&other.reliable()&&modified==other.modified&&size==other.size&&document.equals(other.document);}
        Stamp withHeader(byte[] value){return new Stamp(document,modified,size,value);}
    }
    static final class Day {
        final LocalDate date;final Stamp stamp;final List<MemoryCatalog.Record> records;
        Day(LocalDate date,Stamp stamp,List<MemoryCatalog.Record> records){
            this.date=date;this.stamp=stamp;this.records=Collections.unmodifiableList(new ArrayList<>(records));
        }
    }
    interface Access {
        Day restore()throws IOException;
        byte[] sourceHeader()throws IOException;
        Day rebuild()throws IOException;
        void persist(Day day)throws IOException;
    }
    // Warm hits do not open documents. Cold hits additionally compare the encrypted source file ID.
    // Failed cache reads/writes never prevent authoritative note retrieval.
    static Day resolve(Stamp source,Day memory,Access access)throws IOException{
        if(memory!=null&&memory.stamp.sameMetadata(source))return memory;
        if(source.reliable()){
            try{
                Day disk=access.restore();
                if(disk!=null&&disk.stamp.sameMetadata(source)&&validHeader(disk.stamp.header)
                    &&Arrays.equals(disk.stamp.header,access.sourceHeader()))return disk;
            }catch(IOException|RuntimeException ignored){}
        }
        Day fresh=access.rebuild();
        if(fresh.stamp.reliable()&&validHeader(fresh.stamp.header)){
            try{access.persist(fresh);}catch(IOException|RuntimeException ignored){}
        }
        return fresh;
    }
    static boolean validHeader(byte[] h){return h!=null&&h.length==HEADER_BYTES&&ByteBuffer.wrap(h).getInt()==0x53564631;}
    static byte[] header(InputStream in)throws IOException{
        byte[] h=new byte[HEADER_BYTES];new DataInputStream(in).readFully(h);
        if(!validHeader(h))throw new IOException("Invalid encrypted source header");return h;
    }
    static String scope(byte[] meta,String tree)throws IOException{
        try{
            MessageDigest d=MessageDigest.getInstance("SHA-256");d.update(VaultCrypto.id(meta));
            byte[] bytes=d.digest(tree.getBytes(StandardCharsets.UTF_8));
            StringBuilder name=new StringBuilder();
            for(byte b:bytes)name.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
            return name.toString();
        }catch(NoSuchAlgorithmException e){throw new IOException("Index identity unavailable",e);}
    }
    static String path(String scope,LocalDate date){return "MemoryIndex/"+scope+"/"+date+EXT;}
    private static void writeString(DataOutputStream out,String s,int max)throws IOException{
        byte[] b=s.getBytes(StandardCharsets.UTF_8);try{if(b.length>max)throw new IOException("Index field too large");out.writeInt(b.length);out.write(b);}finally{Arrays.fill(b,(byte)0);}
    }
    private static String readString(DataInputStream in,int max)throws IOException{
        int len=in.readInt();if(len<0||len>max||len>in.available())throw new IOException("Invalid index field length");
        byte[] b=new byte[len];try{in.readFully(b);return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString();}finally{Arrays.fill(b,(byte)0);}
    }
    private static void writeSet(DataOutputStream out,Set<String> set)throws IOException{
        if(set.size()>MAX_KEYS)throw new IOException("Too many index keys");
        out.writeInt(set.size());for(String s:new TreeSet<>(set))writeString(out,s,MAX_TEXT);
    }
    private static Set<String> readSet(DataInputStream in)throws IOException{
        int n=in.readInt();if(n<0||n>MAX_KEYS||n>in.available()/4)throw new IOException("Invalid index key count");
        Set<String> out=new HashSet<>();for(int i=0;i<n;i++)if(!out.add(readString(in,MAX_TEXT)))throw new IOException("Duplicate index key");
        return out;
    }
    // Bounded writer prevents a very large day from exhausting storage or memory during serialization.
    private static final class Bounded extends OutputStream {
        final ByteArrayOutputStream data=new ByteArrayOutputStream();
        private void check(int n)throws IOException{if(n<0||n>MAX_BYTES-data.size())throw new IOException("Index day exceeds cache limit");}
        @Override public void write(int b)throws IOException{check(1);data.write(b);}
        @Override public void write(byte[] b,int off,int n)throws IOException{check(n);data.write(b,off,n);}
    }
    static void write(OutputStream target,Day day,byte[] key,String scope)throws IOException{
        if(!day.stamp.reliable()||!validHeader(day.stamp.header)||day.records.size()>MAX_RECORDS)throw new IOException("Uncacheable source metadata");
        Bounded bytes=new Bounded();DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(MAGIC);out.writeInt(VERSION);out.writeLong(day.date.toEpochDay());
        writeString(out,day.stamp.document,16384);out.writeLong(day.stamp.modified);out.writeLong(day.stamp.size);out.write(day.stamp.header);
        out.writeInt(day.records.size());
        for(MemoryCatalog.Record r:day.records){
            if(!r.day.equals(day.date))throw new IOException("Index record date mismatch");
            writeString(out,r.id,1024);writeString(out,r.time,16);writeString(out,r.audio,1024);writeString(out,r.text,MAX_TEXT);
            out.writeBoolean(r.decision);writeSet(out,r.people);writeSet(out,r.topics);writeSet(out,r.autoTags);writeSet(out,r.keywords);
        }
        out.flush();byte[] plain=bytes.data.toByteArray();
        try{VaultCrypto.encrypt(new ByteArrayInputStream(plain),target,key,path(scope,day.date),MAX_BYTES);}
        finally{Arrays.fill(plain,(byte)0);}
    }
    static Day read(InputStream source,byte[] key,String scope,LocalDate date)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        VaultCrypto.decrypt(source,bytes,key,path(scope,date),MAX_BYTES);
        byte[] plain=bytes.toByteArray();
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(plain))){
            if(in.readInt()!=MAGIC||in.readInt()!=VERSION||in.readLong()!=date.toEpochDay())throw new IOException("Unsupported or misplaced memory index");
            String doc=readString(in,16384);long modified=in.readLong(),size=in.readLong();byte[] h=header(in);
            Stamp stamp=new Stamp(doc,modified,size,h);if(!stamp.reliable())throw new IOException("Unreliable cached metadata");
            int n=in.readInt();if(n<0||n>MAX_RECORDS||n>in.available()/20)throw new IOException("Invalid index record count");
            List<MemoryCatalog.Record> records=new ArrayList<>();Set<String> ids=new HashSet<>();
            for(int i=0;i<n;i++){
                String id=readString(in,1024),time=readString(in,16),audio=readString(in,1024),text=readString(in,MAX_TEXT);
                if(!id.startsWith(date+"/")||!ids.add(id)||!time.matches("(?:[0-9]{2}:[0-9]{2})?")||(!audio.isEmpty()&&!NoteFormat.knownAudio(date,audio)))throw new IOException("Invalid cached entry");
                boolean decision=in.readBoolean();
                records.add(new MemoryCatalog.Record(date,time,audio,text,id,readSet(in),readSet(in),readSet(in),readSet(in),decision));
            }
            if(in.read()!=-1)throw new IOException("Unexpected index data");
            return new Day(date,stamp,records);
        }finally{Arrays.fill(plain,(byte)0);}
    }
}
