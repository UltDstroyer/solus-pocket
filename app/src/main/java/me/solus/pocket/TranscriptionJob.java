package me.solus.pocket;
import android.app.job.*;
/** Android may defer or stop this job. The queue is persisted separately. */
public class TranscriptionJob extends JobService {
    private JobParameters active;
    @Override public boolean onStartJob(JobParameters p){
        active=p;TranscriptionQueue.start(this,()->{if(active==p){active=null;jobFinished(p,false);}});return true;
    }
    @Override public boolean onStopJob(JobParameters p){if(active==p)active=null;TranscriptionQueue.stopAfterCurrent();return true;}
}
