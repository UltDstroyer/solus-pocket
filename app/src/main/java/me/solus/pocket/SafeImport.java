package me.solus.pocket;

import java.io.*;
import java.security.*;
import java.util.Locale;

/** Bounded local imports; checks format and optional independently obtained digest. */
final class SafeImport {
    static final long MAX_LLM=4L*1024*1024*1024,MAX_STT=512L*1024*1024;
    static final long MAX_WAV=16000L*2*60*30+44;
    static String model(InputStream source,OutputStream out,int kind,String expected)throws IOException{
        if(kind!=0&&kind!=1)throw new IOException("Unknown model type");
        String digest=expected==null?"":expected.trim().toLowerCase(Locale.ROOT);
        if(!digest.isEmpty()&&!digest.matches("[0-9a-f]{64}"))throw new IOException("SHA-256 must be exactly 64 hexadecimal characters");
        DataInputStream in=new DataInputStream(new BufferedInputStream(source));
        byte[] header=new byte[8];in.readFully(header);
        String magic=new String(header,0,4,java.nio.charset.StandardCharsets.US_ASCII);
        if(kind==0&&(!magic.equals("GGUF")||(u32(header,4)!=2&&u32(header,4)!=3)))throw new IOException("Select a supported GGUF v2/v3 language model");
        if(kind==1&&!magic.equals("lmgg")&&!magic.equals("ggml"))throw new IOException("Select a compatible whisper.cpp model");
        MessageDigest md;
        try{md=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IOException("SHA-256 unavailable",e);}
        md.update(header);out.write(header);
        byte[] buf=new byte[65536];long total=header.length,max=kind==0?MAX_LLM:MAX_STT;int n;
        while((n=in.read(buf))!=-1){total+=n;if(total>max)throw new IOException("Model exceeds the supported import size");out.write(buf,0,n);md.update(buf,0,n);}
        if(total<64)throw new IOException("Truncated model");
        StringBuilder hex=new StringBuilder();for(byte x:md.digest())hex.append(String.format(Locale.ROOT,"%02x",x&255));
        String result=hex.toString();
        if(!digest.isEmpty()&&!result.equals(digest))throw new IOException("SHA-256 mismatch; previous model kept");
        return result;
    }
    static long u32(byte[] b,int off){return (b[off]&255L)|((b[off+1]&255L)<<8)|((b[off+2]&255L)<<16)|((b[off+3]&255L)<<24);}
    static int u16(byte[] b,int off){return (b[off]&255)|((b[off+1]&255)<<8);}
    static boolean ascii(byte[] b,int off,String s){for(int i=0;i<s.length();i++)if(b[off+i]!=(byte)s.charAt(i))return false;return true;}
    static void wav(InputStream source,OutputStream target)throws IOException{
        DataInputStream in=new DataInputStream(new BufferedInputStream(source));byte[] h=new byte[44];in.readFully(h);
        long payload=u32(h,40),limit=payload+44;
        if(!ascii(h,0,"RIFF")||!ascii(h,8,"WAVEfmt ")||!ascii(h,36,"data")||u32(h,16)!=16||u16(h,20)!=1||u16(h,22)!=1||
           u32(h,24)!=16000||u32(h,28)!=32000||u16(h,32)!=2||u16(h,34)!=16||
           payload==0||payload%2!=0||limit>MAX_WAV||u32(h,4)!=payload+36)
            throw new IOException("Invalid or oversized Solus WAV recording");
        target.write(h);
        byte[] b=new byte[65536];long remaining=payload;
        while(remaining>0){int n=in.read(b,0,(int)Math.min(b.length,remaining));if(n<0)throw new IOException("Truncated WAV");target.write(b,0,n);remaining-=n;}
        if(in.read()!=-1)throw new IOException("Unexpected data after WAV payload");
    }
}
