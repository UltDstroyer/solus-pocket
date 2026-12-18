package me.solus.pocket;
import android.media.*;
import java.io.*;

final class WavRecorder {
    private AudioRecord audio; private volatile boolean running; private Thread worker; private volatile IOException error;
    private File file;
    void start(File f)throws IOException{
        file=f;error=null;int min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(min<=0)throw new IOException("Microphone format unavailable");
        audio=new AudioRecord(MediaRecorder.AudioSource.MIC,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,8192));
        if(audio.getState()!=AudioRecord.STATE_INITIALIZED){audio.release();throw new IOException("Microphone unavailable");}
        try{audio.startRecording();}catch(Exception e){audio.release();throw new IOException("Microphone unavailable",e);}
        running=true;worker=new Thread(()->{
            try(RandomAccessFile out=new RandomAccessFile(file,"rw")){
                out.setLength(0);out.write(new byte[44]);short[] pcm=new short[2048];byte[] bytes=new byte[4096];
                while(running){int n=audio.read(pcm,0,pcm.length);if(n<0){if(running)throw new IOException("Audio capture stopped");break;}for(int i=0;i<n;i++){bytes[2*i]=(byte)pcm[i];bytes[2*i+1]=(byte)(pcm[i]>>8);}out.write(bytes,0,n*2);}
                long size=out.length()-44;out.seek(0);out.writeBytes("RIFF");le(out,(int)size+36,4);out.writeBytes("WAVEfmt ");le(out,16,4);le(out,1,2);le(out,1,2);le(out,16000,4);le(out,32000,4);le(out,2,2);le(out,16,2);out.writeBytes("data");le(out,(int)size,4);
                out.getFD().sync();
            }catch(IOException e){error=e;}finally{running=false;}
        },"solus-audio");worker.start();
    }
    boolean active(){return running;}
    File stop()throws IOException{
        running=false;try{audio.stop();}catch(Exception ignored){}
        try{worker.join(4000);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
        if(worker.isAlive())throw new IOException("Recording still being finalized");
        audio.release();if(error!=null)throw error;if(file.length()<=44)throw new IOException("No audio captured");return file;
    }
    static void le(RandomAccessFile f,int n,int count)throws IOException{for(int i=0;i<count;i++)f.write(n>>(i*8)&255);}
}
