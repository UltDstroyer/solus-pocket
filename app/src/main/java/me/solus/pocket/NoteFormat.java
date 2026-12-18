package me.solus.pocket;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.*;

/** Markdown format shared by capture, recovery and memory retrieval. */
final class NoteFormat {
    static final String PENDING = "_Transcription pending._";
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final Pattern AUDIO_NAME = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})_(\\d{2})-(\\d{2})-\\d{2}_\\d{3}_[A-Za-z0-9-]+\\.wav$");
    private static final Pattern HEADING = Pattern.compile("(?m)^## (\\d{2}:\\d{2})(?::\\d{2})?(?: — (?:Voice memo|Text entry))?[\\t ]*$");
    private static final Pattern META = Pattern.compile("(?m)^<!-- (?:entry:[a-f0-9-]{36}|voice:\\d+|\\d{4}-\\d{2}-\\d{2}T[^\\n]*?) -->[\\t ]*\\n?");
    private static final Pattern AUDIO_LINK = Pattern.compile("(?m)^\\[Audio\\]\\(\\.\\./Audio/\\d{4}-\\d{2}-\\d{2}/[^\\n)]+\\)[\\t ]*\\n?");
    private static final Pattern DATE_HEADING = Pattern.compile("(?m)^# \\d{4}-\\d{2}-\\d{2}[\\t ]*\\n?");

    static String timestamp(ZonedDateTime time) { return CLOCK.format(time); }
    static String header(ZonedDateTime time) { return "## " + timestamp(time) + "\n"; }
    static String entryHeader(ZonedDateTime time) { return header(time)+"<!-- entry:"+UUID.randomUUID()+" -->\n"; }
    static String audioLink(LocalDate day,String filename) { return "[Audio](../Audio/" + day + "/" + filename + ")"; }
    static String append(String note,String entry) {
        if (note.trim().isEmpty()) return entry.trim()+"\n";
        return note.replaceAll("\\s+$","")+"\n\n"+entry.trim()+"\n";
    }
    static boolean knownAudio(LocalDate day,String name) {
        Matcher m=AUDIO_NAME.matcher(name);
        return m.matches() && day.toString().equals(m.group(1));
    }
    static String audioHeader(LocalDate day,String name) {
        Matcher m=AUDIO_NAME.matcher(name);
        if(!m.matches() || !day.toString().equals(m.group(1))) throw new IllegalArgumentException("Unrecognized audio filename");
        return "## "+m.group(2)+":"+m.group(3)+"\n";
    }
    private static int linkEnd(String raw,LocalDate day,String name) {
        Matcher m=Pattern.compile("(?m)^"+Pattern.quote(audioLink(day,name))+"[\\t ]*(?=\\r?$)").matcher(raw);
        return m.find()?m.end():-1;
    }
    private static int sectionEnd(String raw,int from) {
        Matcher m=HEADING.matcher(raw);
        return m.find(from)?m.start():raw.length();
    }
    static boolean needsTranscript(String raw,LocalDate day,String name) {
        int at=linkEnd(raw,day,name);
        if(at<0)return true;
        String body=raw.substring(at,sectionEnd(raw,at)).trim();
        return body.isEmpty() || body.equals(PENDING) || body.startsWith(PENDING+"\n") || body.startsWith(PENDING+"\r\n");
    }
    static String ensureAudio(String raw,LocalDate day,String name) {
        if(linkEnd(raw,day,name)>=0)return raw;
        return append(raw,audioHeader(day,name)+audioLink(day,name)+"\n\n"+PENDING);
    }
    /** Insert only into this recording's own block. Existing transcripts and unrelated notes survive. */
    static String insertTranscript(String raw,LocalDate day,String name,String text) {
        String transcript=text.trim();
        if(transcript.isEmpty())throw new IllegalArgumentException("No speech detected");
        raw=ensureAudio(raw,day,name);
        int at=linkEnd(raw,day,name), end=sectionEnd(raw,at);
        if(!needsTranscript(raw,day,name))return raw;
        String body=raw.substring(at,end).trim();
        String rest=body.startsWith(PENDING)?body.substring(PENDING.length()).trim():"";
        return raw.substring(0,at)+"\n\n"+transcript+"\n"+(!rest.isEmpty()?"\n"+rest+"\n":"")+(end<raw.length()?"\n":"")+raw.substring(end);
    }
    /** Remove storage-only metadata BEFORE applying the retrieval budget. */
    static String compact(String raw) {
        String result=raw.replace("\r\n","\n");
        result=META.matcher(result).replaceAll("");
        result=AUDIO_LINK.matcher(result).replaceAll("");
        result=DATE_HEADING.matcher(result).replaceAll("");
        result=HEADING.matcher(result).replaceAll("$1");
        return result.replaceAll("(?m)^_Transcription pending\\._[\\t ]*$","[Audio not transcribed]")
            .replaceAll("\\n{3,}","\n\n").trim();
    }
}
