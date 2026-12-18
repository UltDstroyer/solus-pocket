package me.solus.pocket;

import android.app.job.*;
import android.content.*;
import android.os.*;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Durable, single-consumer queue. WAVs and pending note blocks survive process death. */
final class TranscriptionQueue {
    static final int JOB_ID=904;
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static final Object lock=new Object();
    private static final ArrayList<Runnable> callbacks=new ArrayList<>();
    private static volatile boolean running, stop;
    private static volatile String status="";
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("transcription_queue",0);}
    static boolean running(){return running;}
    private static Set<String> get(Context c){return new HashSet<>(prefs(c).getStringSet("items",Collections.emptySet()));}
    private static String key(String tree,LocalDate day,String name){return tree+"\n"+day+"\n"+name;}
    private static String[] split(String k){return k.split("\n",3);}
    private static String tree(Context c){return HomeMonitor.prefs(c).getString("tree","");}
    static int count(Context c){synchronized(lock){int n=0;String prefix=tree(c)+"\n";for(String k:get(c))if(k.startsWith(prefix))n++;return n;}}
    static String label(Context c){int n=count(c);if(n>0)return n+" queued"+(running?" • transcribing offline":!new File(c.getFilesDir(),"speech.bin").exists()?" • speech model needed":" • waiting");return status;}
    private static void persist(Context c,Set<String> items)throws IOException{if(!prefs(c).edit().putStringSet("items",items).commit())throw new IOException("Could not save transcription queue; audio remains available");}
    static void enqueue(Context c,LocalDate day,String name)throws IOException{
        Context app=c.getApplicationContext();if(!NoteFormat.knownAudio(day,name))throw new IOException("Unknown recording format");
        String root=tree(app);if(root.isEmpty())throw new IOException("Choose notes folder");
        synchronized(lock){Set<String> items=get(app);items.add(key(root,day,name));persist(app,items);}
        wake(app);
    }
    static void wake(Context c){
        Context app=c.getApplicationContext();
        if(!new NoteStore(app).ready()||count(app)==0||!NativeAI.STT||!new File(app.getFilesDir(),"speech.bin").isFile())return;
        JobScheduler js=app.getSystemService(JobScheduler.class);
        if(js!=null&&js.getPendingJob(JOB_ID)==null)
            js.schedule(new JobInfo.Builder(JOB_ID,new ComponentName(app,TranscriptionJob.class)).setPersisted(true).setMinimumLatency(1000).build());
        start(app,null);
    }
    static void start(Context c,Runnable completion){
        Context app=c.getApplicationContext();
        synchronized(lock){
            if(completion!=null)callbacks.add(completion);
            stop=false;if(running)return;
            running=true;
        }
        worker.execute(()->drain(app));
    }
    static void stopAfterCurrent(){stop=true;}
    private static String next(Context c){
        synchronized(lock){String prefix=tree(c)+"\n";return get(c).stream().filter(k->k.startsWith(prefix)).sorted().findFirst().orElse(null);}
    }
    private static void remove(Context c,String key)throws IOException{
        synchronized(lock){Set<String> items=get(c);items.remove(key);persist(c,items);}
    }
    private static void drain(Context c){
        File model=new File(c.getFilesDir(),"speech.bin");
        try{
            while(!stop&&NativeAI.STT&&model.isFile()){
                String k=next(c);if(k==null)break;String[] parts=split(k);
                if(parts.length!=3){remove(c,k);continue;}
                NoteStore store=new NoteStore(c);if(!store.ready())break;
                LocalDate day=LocalDate.parse(parts[1]);String name=parts[2];File temp=null;
                try{
                    if(!parts[0].equals(tree(c)))break;
                    if(!NoteFormat.needsTranscript(store.readDate(day),day,name)){remove(c,k);continue;}
                    store.updateForTree(parts[0],day,raw->NoteFormat.ensureAudio(raw,day,name));
                    temp=File.createTempFile("queued-",".wav",c.getCacheDir());
                    store.copyAudioTo(day,name,temp);
                    try(InputStream in=new FileInputStream(temp)){SafeImport.wav(in,new OutputStream(){public void write(int b){}public void write(byte[] b,int off,int len){}});}
                    String transcript=NativeAI.transcribe(model.getAbsolutePath(),temp.getAbsolutePath()).trim();
                    if(transcript.isEmpty())throw new IOException("No speech detected");
                    store.updateForTree(parts[0],day,raw->NoteFormat.insertTranscript(raw,day,name,transcript));
                    remove(c,k);status="Transcription saved";
                }catch(Exception e){
                    if(!parts[0].equals(tree(c))||!store.ready())break;
                    // Keep the WAV and pending marker; a failed item must not block later ones.
                    remove(c,k);status="Recording retained • retry pending transcript from its timeline";
                }finally{if(temp!=null)temp.delete();}
            }
        }catch(Exception e){status="Queue paused • audio retained";}
        finally{
            List<Runnable> done;
            synchronized(lock){running=false;done=new ArrayList<>(callbacks);callbacks.clear();}
            Handler main=new Handler(Looper.getMainLooper());for(Runnable r:done)main.post(r);
            // Close the empty-queue/enqueue race without spinning on unavailable storage or models.
            if(!stop&&new NoteStore(c).ready()&&model.isFile()&&count(c)>0) {
                JobScheduler js=c.getSystemService(JobScheduler.class);
                if(js!=null)js.schedule(new JobInfo.Builder(JOB_ID,new ComponentName(c,TranscriptionJob.class)).setMinimumLatency(30000).setPersisted(true).build());
            }
        }
    }
}
