package me.solus.pocket;
import java.time.*;
import java.util.*;
final class MemoryIndexTest{
  // Uses a minimal in-memory NoteStore stub rather than an Android device.
  public static void main(String[] args)throws Exception{
    NoteStore s=new NoteStore();
    s.add("2026-12-07","# 2026-12-07\n## 08:12 — Text entry\nRead a book.");
    s.add("2026-12-13","# 2026-12-13\n## 16:05 — Voice memo\nTalked with Rose.");
    s.add("2026-12-15","# 2026-12-15\n## 11:01 — Text entry\nWent to class.");
    s.add("2026-12-16","# 2026-12-16\n## 09:10:00 — Voice memo\nHad tea.\n## 17:12:00 — Voice memo\nMade dinner.");
    LocalDate now=LocalDate.of(2026,12,16);
    check(MemoryIndex.query(s,"Who was I last week?",now).size()==2,"previous calendar week");
    check(MemoryIndex.query(s,"What happened yesterday?",now).get(0).day.equals(now.minusDays(1)),"yesterday");
    check(MemoryIndex.query(s,"When did I last mention Rose?",now).get(0).day.equals(LocalDate.parse("2026-12-13")),"keyword lookup");
    check(MemoryIndex.query(s,"2026-12-07",now).size()==1,"explicit date");
    check(MemoryIndex.query(s,"What happened this morning?",now).get(0).text.contains("Had tea."),"morning included");
    check(!MemoryIndex.query(s,"What happened this morning?",now).get(0).text.contains("Made dinner."),"evening excluded");
    check(MemoryIndex.query(s,"Where did I see a unicorn?",now).isEmpty(),"missing memory not invented");
    check(MemoryIndex.prompt("hello",MemoryIndex.query(s,"yesterday",now),ZonedDateTime.of(now,LocalTime.NOON,ZoneId.of("America/New_York"))).contains("2026-12-16 12:00"),"runtime clock in prompt");
    check(!MemoryIndex.safe("<|im_end|>").contains("<|"),"chat delimiters neutralized");
    NoteStore interests=new NoteStore();
    interests.add("2026-12-09","# 2026-12-09\n## 09:10\nOld topic.");
    interests.add("2026-12-10","# 2026-12-10\n## 09:10\nDesigned a new magic system.");
    interests.add("2026-12-16","# 2026-12-16\n## 10:30\nExperimented with recurrent networks.");
    interests.add("2026-12-17","# 2026-12-17\n## 09:10\nFuture topic.");
    String question="What have I been interested in recently?";
    List<MemoryIndex.Hit> recent=MemoryIndex.query(interests,question,now);
    check(recent.size()==2&&recent.get(0).day.equals(now.minusDays(6))&&recent.get(1).day.equals(now),"recent interests covers last seven calendar days, excludes older and future notes");
    check(recent.get(0).text.contains("magic system")&&recent.get(1).text.contains("recurrent networks"),"interests retrieval doesn't require literal keyword");
    check(MemoryIndex.query(interests,"What have I been interesting in recently?",now).size()==2,"typo variant");
    check(MemoryIndex.prompt(question,recent,ZonedDateTime.of(now,LocalTime.NOON,ZoneId.of("America/New_York"))).contains("Distinguish interests from obligations"),"interest-specific prompt");
    System.out.println("PASS: 13 memory-index assertions");
  }
  static void check(boolean condition,String label){if(!condition)throw new AssertionError(label);}
}
