package me.solus.pocket;

import android.Manifest;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.*;
import android.net.wifi.*;
import android.os.*;
import org.json.*;
import java.time.LocalDate;
import java.util.*;

public class HomeMonitor extends Service {
    static final int SERVICE_ID=902, REMINDER_ID=903;
    static final String SERVICE_CHANNEL="home_monitor", REMINDER_CHANNEL="daily_reminders";
    private ConnectivityManager manager; private ConnectivityManager.NetworkCallback callback;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable delayed=()->check(this,false);
    static volatile boolean running, foregroundVisible;
    static boolean shouldRun(Context c){return prefs(c).getBoolean("monitor",false)||Reminders.hasLocationRule(c);}
    private void networkChanged(){handler.post(()->{check(this,false);handler.removeCallbacks(delayed);handler.postDelayed(delayed,20000);});}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("solus",0);}
    static JSONArray locations(Context c){
        try{
            JSONArray array=new JSONArray(prefs(c).getString("homes","[]"));boolean changed=false;
            for(int i=0;i<array.length();i++){JSONObject o=array.optJSONObject(i);if(o!=null&&o.optString("id").isEmpty()){
                o.put("id",UUID.nameUUIDFromBytes((i+"|"+o.optString("name")+"|"+o.optString("ssids")).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());changed=true;
            }}
            if(changed)prefs(c).edit().putString("homes",array.toString()).commit();
            return array;
        }catch(Exception e){return new JSONArray();}
    }
    static void saveLocations(Context c,JSONArray array){
        prefs(c).edit().putString("homes",array.toString()).commit();
        Reminders.resetBaseline(c);if(Reminders.hasLocationRule(c))Reminders.baselineIfMissing(c);
    }
    static boolean configured(Context c){JSONArray arr=locations(c);for(int i=0;i<arr.length();i++){JSONObject o=arr.optJSONObject(i);if(o!=null&&o.optBoolean("enabled",true)&&o.optJSONArray("ssids")!=null&&o.optJSONArray("ssids").length()>0)return true;}return false;}
    static String ssid(Context c){
        try{
            WifiManager w=(WifiManager)c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            String s=w.getConnectionInfo().getSSID();if(s==null||s.equals("<unknown ssid>"))return "";
            if(s.length()>1&&s.startsWith("\"")&&s.endsWith("\""))s=s.substring(1,s.length()-1);return s;
        }catch(Exception e){return "";}
    }
    /** null means location visibility is unknown; an empty set is a known disconnect/unlisted Wi-Fi. */
    static Set<String> observedLocations(Context c){
        if(c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)return null;
        if(Build.VERSION.SDK_INT>=29&&!foregroundVisible&&!running&&c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)!=PackageManager.PERMISSION_GRANTED)return null;
        try{
            android.location.LocationManager lm=c.getSystemService(android.location.LocationManager.class);
            if(lm==null||!lm.isLocationEnabled())return null;
            String ssid=ssid(c);
            if(ssid.isEmpty()){
                WifiManager wifi=(WifiManager)c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
                if(wifi==null||cm==null)return null;
                if(!wifi.isWifiEnabled())return Collections.emptySet();
                for(Network n:cm.getAllNetworks()){NetworkCapabilities caps=cm.getNetworkCapabilities(n);if(caps!=null&&caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))return null;}
                return Collections.emptySet();
            }
            Set<String> matched=new HashSet<>();JSONArray arr=locations(c);
            for(int i=0;i<arr.length();i++){
                JSONObject o=arr.optJSONObject(i);if(o==null||!o.optBoolean("enabled",true))continue;
                JSONArray names=o.optJSONArray("ssids");if(names!=null)for(int j=0;j<names.length();j++)if(ssid.equals(names.optString(j)))matched.add(o.optString("id"));
            }
            return matched;
        }catch(Exception e){return null;}
    }
    static String matching(Context c,String ssid){
        if(ssid.isEmpty())return "";
        JSONArray arr=locations(c);for(int i=0;i<arr.length();i++){JSONObject o=arr.optJSONObject(i);if(o==null||!o.optBoolean("enabled",true))continue;JSONArray names=o.optJSONArray("ssids");if(names!=null)for(int j=0;j<names.length();j++)if(ssid.equals(names.optString(j)))return o.optString("name","Home");}return "";
    }
    static void channels(Context c){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(SERVICE_CHANNEL,"Home Wi-Fi monitoring",NotificationManager.IMPORTANCE_MIN));
        nm.createNotificationChannel(new NotificationChannel(REMINDER_CHANNEL,"Daily memory reminders",NotificationManager.IMPORTANCE_DEFAULT));
    }
    static PendingIntent open(Context c){Intent i=new Intent(c,MainActivity.class).setAction("me.solus.pocket.CAPTURE").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);return PendingIntent.getActivity(c,30,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    static PendingIntent action(Context c,String action,int code){return PendingIntent.getBroadcast(c,code,new Intent(c,ReminderReceiver.class).setAction(action),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    static void check(Context c,boolean snooze){
        if(Reminders.hasLocationRule(c))Reminders.observe(c,observedLocations(c));
        if(!prefs(c).getBoolean("monitor",false))return;
        String place=matching(c,ssid(c));if(place.isEmpty())return;
        String day=LocalDate.now().toString();SharedPreferences p=prefs(c);
        if(day.equals(p.getString("reviewed","")))return;
        if(!snooze&&day.equals(p.getString("last_reminder","")))return;
        if(android.os.Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return;
        channels(c);
        Notification n=new Notification.Builder(c,REMINDER_CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle("Time for today's note").setContentText("You're home. Record a short reflection.").setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open(c)).setAutoCancel(true)
            .addAction(new Notification.Action.Builder(null,"Snooze 30 min",action(c,"SNOOZE",31)).build()).addAction(new Notification.Action.Builder(null,"Done today",action(c,"DONE",32)).build()).build();
        c.getSystemService(NotificationManager.class).notify(REMINDER_ID,n);
        p.edit().putString("last_reminder",day).apply();
    }
    static void done(Context c){prefs(c).edit().putString("reviewed",LocalDate.now().toString()).apply();c.getSystemService(NotificationManager.class).cancel(REMINDER_ID);}
    static void schedule(Context c){
        JobScheduler j=c.getSystemService(JobScheduler.class);
        if(j!=null&&j.getPendingJob(903)==null)j.schedule(new JobInfo.Builder(903,new ComponentName(c,HomeCheckJob.class)).setPersisted(true).setPeriodic(15*60*1000L).build());
    }
    static void cancel(Context c){JobScheduler j=c.getSystemService(JobScheduler.class);if(j!=null)j.cancel(903);}
    static void updateJob(Context c){if(shouldRun(c)||Reminders.hasTimeRule(c))schedule(c);else cancel(c);}
    @Override public void onCreate(){
        super.onCreate();channels(this);
        if(!shouldRun(this)){stopSelf();return;}
        Notification n=new Notification.Builder(this,SERVICE_CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle("Solus location reminders").setContentText("Watching Wi-Fi connections only").setOngoing(true).setContentIntent(open(this)).setVisibility(Notification.VISIBILITY_PRIVATE).build();
        try{startForeground(SERVICE_ID,n);running=true;}catch(Exception e){stopSelf();return;}
        manager=getSystemService(ConnectivityManager.class);
        callback=Build.VERSION.SDK_INT>=31?new ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
            @Override public void onAvailable(Network network){networkChanged();}
            @Override public void onCapabilitiesChanged(Network network,NetworkCapabilities caps){networkChanged();}
            @Override public void onLost(Network network){networkChanged();}
        }:new ConnectivityManager.NetworkCallback(){
            @Override public void onAvailable(Network n){networkChanged();}
            @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities caps){networkChanged();}
            @Override public void onLost(Network n){networkChanged();}
        };
        try{manager.registerNetworkCallback(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),callback);}catch(Exception ignored){}
        networkChanged();
    }
    @Override public int onStartCommand(Intent i,int flags,int startId){if(!shouldRun(this)){stopSelf();return START_NOT_STICKY;}networkChanged();return START_STICKY;}
    @Override public void onDestroy(){running=false;handler.removeCallbacksAndMessages(null);if(manager!=null&&callback!=null)try{manager.unregisterNetworkCallback(callback);}catch(Exception ignored){}super.onDestroy();}
    @Override public IBinder onBind(Intent i){return null;}
}
