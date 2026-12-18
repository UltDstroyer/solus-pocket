package me.solus.pocket;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import org.json.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Local reminder rules, one next-alarm for all rules, private notifications. */
final class Reminders {
    static final String TIME="time", ENTER="enter", LEAVE="leave";
    static final String ALARM="me.solus.pocket.REMINDER_ALARM", CHANNEL="custom_reminders";
    private static final String RULES="rules", BASELINE="location_baseline", CANDIDATE="location_candidate", SINCE="location_candidate_since";
    static final class Rule {
        String id=UUID.randomUUID().toString(), title="", message="", trigger=TIME, location="", once="", lastDay="";
        boolean enabled=true;
        int minute=9*60,days=ReminderPlan.ALL_DAYS;
        long due=-1,lastFired=0;
        String result="";
        Rule(){}
        Rule(JSONObject o){
            id=o.optString("id",id);title=o.optString("title");message=o.optString("message");
            trigger=o.optString("trigger",TIME); location=o.optString("location");once=o.optString("once");
            lastDay=o.optString("lastDay");enabled=o.optBoolean("enabled",true);
            minute=o.optInt("minute",540);days=o.optInt("days",127);due=o.optLong("due",-1);
            lastFired=o.optLong("lastFired",0);result=o.optString("result");
        }
        JSONObject json()throws JSONException{return new JSONObject().put("id",id).put("title",title).put("message",message)
            .put("trigger",trigger).put("location",location).put("once",once).put("lastDay",lastDay).put("enabled",enabled)
            .put("minute",minute).put("days",days).put("due",due).put("lastFired",lastFired).put("result",result);}
    }
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("custom_reminders",0);}
    static synchronized List<Rule> list(Context c){
        ArrayList<Rule> rules=new ArrayList<>();try{
            JSONArray a=new JSONArray(prefs(c).getString(RULES,"[]"));
            for(int i=0;i<a.length();i++){JSONObject o=a.optJSONObject(i);if(o!=null)rules.add(new Rule(o));}
        }catch(Exception ignored){}return rules;
    }
    private static void save(Context c,List<Rule> rules){
        JSONArray array=new JSONArray();try{for(Rule r:rules)array.put(r.json());}catch(JSONException e){throw new IllegalStateException(e);}
        if(!prefs(c).edit().putString(RULES,array.toString()).commit())throw new IllegalStateException("Could not save reminders");
    }
    static boolean notifications(Context c){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        return nm!=null&&nm.areNotificationsEnabled()&&(Build.VERSION.SDK_INT<33||c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED);
    }
    static boolean exact(Context c){AlarmManager a=c.getSystemService(AlarmManager.class);return a!=null&&(Build.VERSION.SDK_INT<31||a.canScheduleExactAlarms());}
    static JSONObject location(Context c,String id){
        JSONArray a=HomeMonitor.locations(c);for(int i=0;i<a.length();i++){JSONObject o=a.optJSONObject(i);if(o!=null&&id.equals(o.optString("id")))return o;}return null;
    }
    static String locationName(Context c,String id){JSONObject o=location(c,id);return o==null?"Deleted location":o.optString("name","Location");}
    static boolean hasLocationRule(Context c){for(Rule r:list(c))if(r.enabled&&!TIME.equals(r.trigger)){JSONObject o=location(c,r.location);if(o!=null&&o.optBoolean("enabled",true))return true;}return false;}
    static boolean hasTimeRule(Context c){for(Rule r:list(c))if(r.enabled&&TIME.equals(r.trigger))return true;return false;}
    static synchronized void upsert(Context c,Rule rule){
        boolean hadLocation=hasLocationRule(c);List<Rule> all=list(c);int i=0;for(;i<all.size();i++)if(all.get(i).id.equals(rule.id))break;
        Rule previous=i<all.size()?all.get(i):null;
        if(rule.enabled&&TIME.equals(rule.trigger)){
            boolean unchanged=previous!=null&&previous.enabled&&TIME.equals(previous.trigger)&&previous.minute==rule.minute&&previous.days==rule.days&&previous.once.equals(rule.once);
            if(unchanged){rule.due=previous.due;rule.lastDay=previous.lastDay;rule.lastFired=previous.lastFired;rule.result=previous.result;}
            else{rule.lastDay="";rule.due=ReminderPlan.next(Instant.now(),ZoneId.systemDefault(),rule.minute,rule.days,rule.once,"");rule.result="";}
        }else rule.due=-1;
        if(i<all.size())all.set(i,rule);else all.add(rule);
        save(c,all);
        if(!hasLocationRule(c))resetBaseline(c);
        else if(!hadLocation){resetBaseline(c);baselineIfMissing(c);}
        else if(rule.enabled&&!TIME.equals(rule.trigger)&&(previous==null||!previous.enabled||!previous.location.equals(rule.location)||!previous.trigger.equals(rule.trigger)))baselineIfMissing(c);
        schedule(c,false);
    }
    static synchronized void delete(Context c,String id){
        List<Rule> all=list(c);all.removeIf(r->r.id.equals(id));save(c,all);if(!hasLocationRule(c))resetBaseline(c);
        c.getSystemService(NotificationManager.class).cancel("reminder:"+id,0);
        schedule(c,false);
    }
    private static PendingIntent alarm(Context c){
        Intent i=new Intent(c,ReminderAlarmReceiver.class).setAction(ALARM).setData(Uri.parse("solus://reminders/next"));
        return PendingIntent.getBroadcast(c,0,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    /** All concurrent due rules get delivered in one alarm callback; schedule next absolute instant. */
    static synchronized void schedule(Context c,boolean clockChanged){
        List<Rule> all=list(c);long soon=Long.MAX_VALUE;boolean dirty=false;Instant now=Instant.now();ZoneId zone=ZoneId.systemDefault();
        for(Rule r:all)if(r.enabled&&TIME.equals(r.trigger)){
            if(clockChanged||r.due<0){
                long due=ReminderPlan.next(now,zone,r.minute,r.days,r.once,r.lastDay);
                if(due!=r.due){r.due=due;dirty=true;}if(due<0){r.enabled=false;dirty=true;continue;}
            }
            soon=Math.min(soon,r.due);
        }
        if(dirty)save(c,all);
        HomeMonitor.updateJob(c);
        AlarmManager am=c.getSystemService(AlarmManager.class);if(am==null)return;
        PendingIntent p=alarm(c);am.cancel(p);if(soon==Long.MAX_VALUE)return;
        long at=Math.max(soon,System.currentTimeMillis()+500);
        if(exact(c))try{am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,p);return;}catch(SecurityException ignored){}
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,p);
    }
    static synchronized void deliverDue(Context c){
        long now=System.currentTimeMillis();ZoneId zone=ZoneId.systemDefault();List<Rule> all=list(c);List<Rule> ready=new ArrayList<>();
        boolean allowed=notifications(c);
        for(Rule r:all)if(r.enabled&&TIME.equals(r.trigger)&&r.due>0&&r.due<=now){
            r.lastDay=Instant.ofEpochMilli(r.due).atZone(zone).toLocalDate().toString();r.lastFired=now;
            r.result=allowed?"Delivered":"Notifications blocked";ready.add(r);
            if(!r.once.isEmpty()){r.enabled=false;r.due=-1;}
            else r.due=ReminderPlan.next(Instant.ofEpochMilli(now),zone,r.minute,r.days,"",r.lastDay);
        }
        if(!ready.isEmpty())save(c,all);
        if(allowed)for(Rule r:ready)notify(c,r);
        schedule(c,false);
    }
    static void channel(Context c){NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(nm!=null)nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Personal reminders",NotificationManager.IMPORTANCE_DEFAULT));}
    private static void notify(Context c,Rule r){
        if(!notifications(c))return;channel(c);
        Intent i=new Intent(c,MainActivity.class).setAction("me.solus.pocket.SHOW_REMINDERS").setData(Uri.parse("solus://reminders/"+r.id)).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent open=PendingIntent.getActivity(c,0,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        String content=r.message.trim().isEmpty()?(TIME.equals(r.trigger)?"Scheduled reminder":(ENTER.equals(r.trigger)?"Arrived at ":"Left ")+locationName(c,r.location)):r.message;
        Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle(r.title).setContentText(content)
            .setStyle(new Notification.BigTextStyle().bigText(content)).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true).setContentIntent(open).setCategory(Notification.CATEGORY_REMINDER)
            .addAction(new Notification.Action.Builder(null,"Record note",HomeMonitor.open(c)).build()).build();
        c.getSystemService(NotificationManager.class).notify("reminder:"+r.id,0,n);
    }
    static synchronized void resetBaseline(Context c){prefs(c).edit().remove(BASELINE).remove(CANDIDATE).remove(SINCE).commit();}
    static synchronized void baselineIfMissing(Context c){if(!prefs(c).contains(BASELINE)){Set<String> observation=HomeMonitor.observedLocations(c);if(observation!=null)prefs(c).edit().putStringSet(BASELINE,new HashSet<>(observation)).commit();}}
    static synchronized void observe(Context c,Set<String> locations){
        SharedPreferences p=prefs(c);
        if(locations==null){p.edit().remove(CANDIDATE).remove(SINCE).apply();return;}
        if(!hasLocationRule(c)){resetBaseline(c);return;}
        Set<String> previous=p.contains(BASELINE)?p.getStringSet(BASELINE,Collections.emptySet()):null;
        if(previous!=null&&!previous.equals(locations)){
            long now=System.currentTimeMillis(),since=p.getLong(SINCE,0);
            Set<String> candidate=p.getStringSet(CANDIDATE,null);
            if(candidate==null||!candidate.equals(locations)||since<=0||now<since){
                p.edit().putStringSet(CANDIDATE,new HashSet<>(locations)).putLong(SINCE,now).commit();return;
            }
            if(now-since<15000)return;
        }
        ReminderPlan.Edges edges=ReminderPlan.edges(previous,locations);
        if(!p.edit().putStringSet(BASELINE,new HashSet<>(edges.next)).remove(CANDIDATE).remove(SINCE).commit())return;
        if(edges.entered.isEmpty()&&edges.left.isEmpty())return;
        LocalDate today=LocalDate.now();List<Rule> all=list(c),ready=new ArrayList<>();boolean allowed=notifications(c);
        for(Rule r:all)if(r.enabled&&!TIME.equals(r.trigger)&&ReminderPlan.onDay(r.days,today)){
            JSONObject o=location(c,r.location);if(o==null||!o.optBoolean("enabled",true))continue;
            boolean hit=ENTER.equals(r.trigger)?edges.entered.contains(r.location):LEAVE.equals(r.trigger)&&edges.left.contains(r.location);
            if(hit){r.lastFired=System.currentTimeMillis();r.result=allowed?"Delivered":"Notifications blocked";ready.add(r);}
        }
        if(!ready.isEmpty())save(c,all);
        if(allowed)for(Rule r:ready)notify(c,r);
    }
    static String when(Context c,Rule r){
        if(TIME.equals(r.trigger)){
            String time=LocalTime.of(r.minute/60,r.minute%60).format(DateTimeFormatter.ofPattern("HH:mm"));
            return (r.once.isEmpty()?daysLabel(r.days):r.once)+" at "+time;
        }
        JSONObject o=location(c,r.location);
        return (ENTER.equals(r.trigger)?"When entering ":"When leaving ")+locationName(c,r.location)
            +(o==null||!o.optBoolean("enabled",true)?" (unavailable)":"")+" · "+daysLabel(r.days);
    }
    static String daysLabel(int mask){if(mask==127)return "Every day";if(mask==31)return "Weekdays";if(mask==96)return "Weekends";StringJoiner j=new StringJoiner(", ");String[] a={"Mon","Tue","Wed","Thu","Fri","Sat","Sun"};for(int i=0;i<7;i++)if((mask&(1<<i))!=0)j.add(a[i]);return j.toString();}
}
