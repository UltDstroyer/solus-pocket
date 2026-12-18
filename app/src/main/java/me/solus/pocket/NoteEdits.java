package me.solus.pocket;

import java.io.IOException;
import java.util.*;
import java.util.regex.*;

/** Edits one dated entry without touching its audio link or neighbouring entries. */
final class NoteEdits {
    private static final Pattern HEADER=Pattern.compile("(?m)^## (\\d{2}:\\d{2})(?::\\d{2})?(?: — (?:Voice memo|Text entry))?[\\t ]*(?=\\r?$)");
    private static final Pattern META=Pattern.compile("^\\s*(?:# \\d{4}-\\d{2}-\\d{2}|<!-- (?:entry:[a-f0-9-]{36}|voice:\\d+|\\d{4}-\\d{2}-\\d{2}T[^\\r\\n]*?) -->|\\[Audio\\]\\(\\.\\./Audio/\\d{4}-\\d{2}-\\d{2}/[^\\r\\n)]+\\))[\\t ]*$");
    static final class Entry {
        final int start,end;
        final String time,section,body,metadata,editable,newline;
        Entry(String source,int start,int end,int headerEnd,String time) {
            this.start=start;this.end=end;this.time=time;section=source.substring(start,end);
            newline=section.contains("\r\n")?"\r\n":"\n";
            body=source.substring(headerEnd,end);
            StringBuilder meta=new StringBuilder(source.substring(start,headerEnd));
            StringBuilder content=new StringBuilder();
            for(String line:body.split("\\r?\\n",-1)){
                if(META.matcher(line).matches()){
                    if(meta.length()>0&&!meta.toString().endsWith("\n"))meta.append(newline);
                    meta.append(line).append(newline);
                }else content.append(line).append(newline);
            }
            metadata=meta.toString().trim();editable=content.toString().trim();
        }
        String identity(){return section.trim();}
    }
    static List<Entry> entries(String raw){
        List<Entry> out=new ArrayList<>();Matcher m=HEADER.matcher(raw);
        int start=0,headerEnd=0;String time="";
        while(m.find()){
            if(m.start()>start)out.add(new Entry(raw,start,m.start(),headerEnd,time));
            start=m.start();headerEnd=m.end();time=m.group(1);
        }
        if(raw.length()>start)out.add(new Entry(raw,start,raw.length(),headerEnd,time));
        return out;
    }
    static String replace(String current,String baseline,Entry target,String corrected)throws IOException {
        String value=corrected.trim();
        if(value.isEmpty())throw new IOException("Enter text; use Edit Markdown to delete an entry.");
        if(value.contains(NoteFormat.PENDING))throw new IOException("Please remove the pending-transcription marker.");
        for(String line:value.split("\\r?\\n",-1)){
            if(META.matcher(line).matches()||HEADER.matcher(line).matches())
                throw new IOException("Entry timestamps and audio links are maintained automatically.");
        }
        if(value.equals(target.editable))return current;
        Entry match=null;
        for(Entry e:entries(current)){
            if(!e.identity().equals(target.identity()))continue;
            if(current.equals(baseline)&&e.start!=target.start)continue;
            if(match!=null)throw new IOException("Duplicate entries changed on disk. Reopen the note before editing.");
            match=e;
        }
        if(match==null)throw new IOException("This entry changed on disk. Your edits have not overwritten it. Reopen to compare.");
        String nl=match.newline;
        String replacement=(match.metadata.isEmpty()?"":match.metadata+nl+nl)+value.replace("\r\n","\n").replace("\n",nl)+nl;
        if(match.end<current.length())replacement+=nl;
        return current.substring(0,match.start)+replacement+current.substring(match.end);
    }
}
