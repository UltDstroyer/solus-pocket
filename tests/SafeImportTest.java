package me.solus.pocket;
import java.io.*;
import java.util.*;
import java.nio.*;
import java.security.*;
final class SafeImportTest{
    static int n;
    interface Check{void run()throws Exception;}
    static void check(boolean b,String name){n++;if(!b)throw new AssertionError(name);}
    static void rejects(Check c)throws Exception{n++;try{c.run();throw new AssertionError("Expected import rejection");}catch(IOException expected){}}
    static String model(byte[] b,int kind,String sha)throws IOException{return SafeImport.model(new ByteArrayInputStream(b),new ByteArrayOutputStream(),kind,sha);}
    static byte[] wav(){
        ByteBuffer b=ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(40).put("WAVEfmt ".getBytes()).putInt(16).putShort((short)1).putShort((short)1).putInt(16000).putInt(32000).putShort((short)2).putShort((short)16).put("data".getBytes()).putInt(4).putInt(13);
        return b.array();
    }
    static byte[] copyWav(byte[] b)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();SafeImport.wav(new ByteArrayInputStream(b),out);return out.toByteArray();}
    public static void main(String[] args)throws Exception{
        byte[] model=new byte[80];System.arraycopy("GGUF".getBytes(),0,model,0,4);model[4]=3;
        String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(model));
        check(model(model,0,digest.toUpperCase(Locale.ROOT)).equals(digest),"exact optional hash");
        rejects(()->model(model,0,"0".repeat(64)));
        rejects(()->model(model,0,"not a hash"));
        rejects(()->model(model,1,""));
        byte[] invalid=model.clone();invalid[4]=10;rejects(()->model(invalid,0,""));
        rejects(()->model(Arrays.copyOf(model,6),0,""));
        byte[] tiny=model.clone();System.arraycopy("lmgg".getBytes(),0,tiny,0,4);
        check(model(tiny,1,"").length()==64,"whisper format and digest");
        byte[] wave=wav();check(Arrays.equals(wave,copyWav(wave)),"validated WAV byte round trip");
        rejects(()->copyWav(Arrays.copyOf(wave,45)));
        rejects(()->copyWav(Arrays.copyOf(wave,49)));
        byte[] rate=wave.clone();rate[24]=0;rejects(()->copyWav(rate));
        byte[] oversized=wave.clone();ByteBuffer.wrap(oversized).order(ByteOrder.LITTLE_ENDIAN).putInt(40,Integer.MAX_VALUE-1);rejects(()->copyWav(oversized));
        System.out.println("PASS: "+n+" import-security assertions");
    }
}
