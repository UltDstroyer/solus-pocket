package me.solus.pocket;
import java.util.*;
import java.util.regex.Pattern;

/** Cheap, explainable topic suggestions. Derived in memory; never modifies source text. */
final class AutoTags {
    private static final String THERAPY="therapy|therapies|therapists?|psychotherapy|psychotherapists?|counsel(?:l?ing|l?ors?)";
    private static final Pattern FICTION=Pattern.compile("(?iu)\\b(?:my (?:book|novel|story)|(?:book|novel|story|plot|character) ideas?|world[ -]?building|plot twist|protagonists?|antagonists?|magic system|story arc|story concept|fiction|characters?|villains?|narrator|chapter|plot|scene|fantasy setting)\\b");
    private static final Pattern IDEA=Pattern.compile("(?iu)\\b(?:ideas?|what if|could|should|would|imagine|perhaps|maybe|concepts?|plan(?:ning)?|thinking|inspiration|develop(?:ing)?|introduc(?:e|ing)|writ(?:e|ing)|invent(?:ed|ing)?|design(?:ed|ing)?|want to|going to)\\b");
    private static final Pattern READING=Pattern.compile("(?iu)\\b(?:read(?:ing)? (?:a|the|this|that|another) (?:book|novel|chapter)|finished (?:a|the|this|that) (?:book|novel)|book review)\\b");
    private static boolean has(String text,String regex){return Pattern.compile("(?iu)\\b(?:"+regex+")\\b").matcher(text).find();}
    static String canonical(String raw){
        String s=raw.toLowerCase(Locale.ROOT).trim().replaceAll("[\\s_]+","-").replaceAll("-+","-");
        if(s.matches("(?:book|novel|story|fiction|writing|plot)[-]ideas?")||s.equals("story-concept"))return "book-idea";
        if(s.equals("world-building"))return "worldbuilding";
        if(s.matches("(?:"+THERAPY+")|therapy-sessions?"))return "therapy";
        if(s.length()>80||!s.matches("[\\p{L}\\p{N}][\\p{L}\\p{N}-]*"))return "";
        return s;
    }
    static Set<String> classify(String text){
        Set<String> tags=new TreeSet<>();
        if(text.trim().isEmpty()||text.equals("[Audio not transcribed]"))return tags;
        boolean fiction=FICTION.matcher(text).find(),idea=IDEA.matcher(text).find();
        if(fiction&&(!READING.matcher(text).find()||idea)){
            tags.add("writing");
            if(idea)tags.add("book-idea");
            if(has(text,"world[ -]?building|magic system|fantasy setting|lore|world|kingdoms?"))tags.add("worldbuilding");
            if(has(text,"plot|plot twist|story arc|scene|ending|chapter"))tags.add("plot");
            if(has(text,"characters?|protagonists?|antagonists?|villains?|narrator"))tags.add("character");
        }
        if(has(text,"what if|new idea|idea for|story concept|imagine if"))tags.add("creative-idea");
        if(has(text,"research|experiment(?:s|al)?|hypothesis|study results|dataset|paper submission"))tags.add("research");
        if(has(text,"algorithm|programming|code|software|repository|github|debugging|api|compiler|neural network"))tags.add("software");
        if(has(text,"exam|finals|class|homework|coursework|assignment|lecture|studying"))tags.add("academics");
        if(has(text,"appointment|doctor|psychiatrist|therapist|medication|pharmacy"))tags.add("health");
        if(therapyQuery(text)){tags.add("therapy");tags.add("health");}
        if(has(text,"job application|interview|resume|cv|employer|work permit|job offer"))tags.add("career");
        if(has(text,"book review|reading|read a book|finished the book"))tags.add("reading");
        return tags;
    }
    static boolean bookQuery(String q){
        return has(q,"books?|novels?|story|stories|fiction|writing|plot|world[ -]?building")&&has(q,"ideas?|concepts?|plots?|developed|come up with|thought of");
    }
    static boolean therapyQuery(String q){return has(q,THERAPY);}
    static Set<String> therapyKeys(){return Collections.singleton("therapy");}
    static Set<String> therapyWords(){return new HashSet<>(Arrays.asList("therapy","therapies","therapist","therapists","psychotherapy","psychotherapist","psychotherapists","counseling","counselling","counselor","counsellor"));}
    // A generic creative-idea tag alone is not evidence of a book idea.
    static Set<String> bookKeys(){return new HashSet<>(Arrays.asList("book-idea","worldbuilding","plot","character","writing"));}
}
