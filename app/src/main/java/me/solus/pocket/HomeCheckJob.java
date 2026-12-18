package me.solus.pocket;
import android.app.job.*;
public class HomeCheckJob extends JobService{
    @Override public boolean onStartJob(JobParameters p){Reminders.deliverDue(this);HomeMonitor.check(this,false);return false;}
    @Override public boolean onStopJob(JobParameters p){return false;}
}
