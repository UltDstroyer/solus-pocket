package me.solus.pocket;
import java.time.*;
import java.util.*;
final class ReminderPlanTest{
    static int n;
    static void check(boolean v,String label){n++;if(!v)throw new AssertionError(label);}
    static ZonedDateTime local(long t,ZoneId zone){return Instant.ofEpochMilli(t).atZone(zone);}
    static Set<String> set(String... values){return new HashSet<>(Arrays.asList(values));}
    public static void main(String[] args){
        ZoneId zone=ZoneId.of("America/New_York");
        Instant morning=ZonedDateTime.of(2026,12,17,8,0,0,0,zone).toInstant();
        long breakfast=ReminderPlan.next(morning,zone,9*60,127,"","");
        long dinner=ReminderPlan.next(morning,zone,19*60,127,"","");
        check(local(breakfast,zone).getHour()==9&&local(dinner,zone).getHour()==19&&breakfast!=dinner,"multiple same-day times");
        check(local(ReminderPlan.next(morning,zone,7*60,127,"",""),zone).toLocalDate().equals(LocalDate.parse("2026-12-18")),"past daily time rolls forward");
        check(local(ReminderPlan.next(morning,zone,9*60,96,"",""),zone).getDayOfWeek()==DayOfWeek.SATURDAY,"weekends");
        check(local(ReminderPlan.next(morning,zone,9*60,1,"",""),zone).getDayOfWeek()==DayOfWeek.MONDAY,"single weekday");
        check(ReminderPlan.next(morning,zone,9*60,0,"","")==-1,"no weekdays invalid");
        check(local(ReminderPlan.next(morning,zone,8*60+30,127,"","2026-12-17"),zone).toLocalDate().equals(LocalDate.parse("2026-12-18")),"no same-day duplicate");
        check(local(ReminderPlan.next(morning,zone,10*60,127,"2026-12-25",""),zone).toLocalDate().equals(LocalDate.parse("2026-12-25")),"one-time date");
        check(ReminderPlan.next(morning,zone,10*60,127,"2026-12-25","2026-12-25")==-1,"one-time already delivered");
        check(ReminderPlan.at(LocalDate.of(2027,3,14),2*60+30,zone).getHour()==3,"spring DST gap");
        check(ReminderPlan.at(LocalDate.of(2027,11,7),90,zone).getHour()==1,"fall overlap");
        check(ReminderPlan.edges(null,set("home")).entered.isEmpty(),"initial baseline does not falsely enter");
        check(ReminderPlan.edges(set("home"),null).left.isEmpty(),"unknown SSID not exit");
        check(ReminderPlan.edges(set("home"),set("home")).entered.isEmpty(),"same location no duplicate");
        ReminderPlan.Edges away=ReminderPlan.edges(set("home"),set());check(away.left.equals(set("home"))&&away.entered.isEmpty(),"actual departure");
        ReminderPlan.Edges switchPlace=ReminderPlan.edges(set("home"),set("campus"));check(switchPlace.entered.equals(set("campus"))&&switchPlace.left.equals(set("home")),"switch triggers both edges");
        check(ReminderPlan.edges(set("home","campus"),set("home")).left.equals(set("campus")),"multiple overlapping saved places");
        System.out.println("PASS: "+n+" reminder-calendar and transition assertions");
    }
}
