package me.solus.pocket;

import java.time.*;
import java.util.*;

/** Pure calendar and location-edge logic; no GPS, network, or Android dependencies. */
final class ReminderPlan {
    static final int ALL_DAYS=127;
    static boolean onDay(int mask,LocalDate day){return (mask&(1<<(day.getDayOfWeek().getValue()-1)))!=0;}
    static ZonedDateTime at(LocalDate date,int minute,ZoneId zone){
        return ZonedDateTime.of(date,LocalTime.of(minute/60,minute%60),zone);
    }
    static long next(Instant now,ZoneId zone,int minute,int days,String oneDate,String lastDay) {
        if(minute<0||minute>=1440)return -1;
        if(oneDate!=null&&!oneDate.isEmpty()){
            LocalDate date=LocalDate.parse(oneDate);
            if(date.toString().equals(lastDay))return -1;
            return at(date,minute,zone).toInstant().toEpochMilli();
        }
        if((days&ALL_DAYS)==0)return -1;
        LocalDate start=now.atZone(zone).toLocalDate();
        for(int i=0;i<=8;i++){
            LocalDate d=start.plusDays(i);if(!onDay(days,d)||d.toString().equals(lastDay))continue;
            Instant due=at(d,minute,zone).toInstant();
            if(due.isAfter(now))return due.toEpochMilli();
        }
        return -1;
    }
    static final class Edges {
        final Set<String> entered,left;
        final Set<String> next;
        Edges(Set<String> e,Set<String> l,Set<String> n){entered=e;left=l;next=n;}
    }
    /** null is unknown, not evidence that the phone left a location. */
    static Edges edges(Set<String> previous,Set<String> observed) {
        if(observed==null)return new Edges(Collections.emptySet(),Collections.emptySet(),previous);
        Set<String> next=new HashSet<>(observed);
        if(previous==null)return new Edges(Collections.emptySet(),Collections.emptySet(),next);
        Set<String> entered=new HashSet<>(next);entered.removeAll(previous);
        Set<String> left=new HashSet<>(previous);left.removeAll(next);
        return new Edges(entered,left,next);
    }
}
