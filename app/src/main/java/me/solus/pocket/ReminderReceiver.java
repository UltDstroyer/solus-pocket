package me.solus.pocket;
import android.app.*;
import android.content.*;
import android.os.SystemClock;
public class ReminderReceiver extends BroadcastReceiver{
    @Override public void onReceive(Context c,Intent i){
        String a=i.getAction();
        if("DONE".equals(a)){HomeMonitor.done(c);return;}
        if("SNOOZE".equals(a)){
            c.getSystemService(NotificationManager.class).cancel(HomeMonitor.REMINDER_ID);
            AlarmManager am=c.getSystemService(AlarmManager.class);
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,SystemClock.elapsedRealtime()+30*60*1000L,HomeMonitor.action(c,"SNOOZED",33));return;
        }
        if("SNOOZED".equals(a))HomeMonitor.check(c,true);
    }
}
