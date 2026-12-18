package me.solus.pocket;
import android.content.*;
public class ReminderAlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){
        String action=i.getAction();
        if(Reminders.ALARM.equals(action)){Reminders.deliverDue(c);return;}
        boolean clock=Intent.ACTION_TIMEZONE_CHANGED.equals(action)||Intent.ACTION_TIME_CHANGED.equals(action);
        Reminders.schedule(c,clock);
        if(HomeMonitor.shouldRun(c)){
            HomeMonitor.schedule(c);
            if(Intent.ACTION_BOOT_COMPLETED.equals(action)&&
                c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED&&
                (android.os.Build.VERSION.SDK_INT<29||c.checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED)){
                try{c.startForegroundService(new Intent(c,HomeMonitor.class));}catch(Exception ignored){}
            }
        }
    }
}
