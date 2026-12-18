package me.solus.pocket;
import java.nio.charset.StandardCharsets;

final class NativeAI {
    static final boolean LLM, STT;
    static {boolean l=false,s=false;try{System.loadLibrary("solus_llm");l=true;}catch(LinkageError e){}try{System.loadLibrary("solus_stt");s=true;}catch(LinkageError e){}LLM=l;STT=s;}
    static native byte[] askNative(String model,byte[] prompt);
    static native byte[] transcribeNative(String model,String wav);
    static synchronized String ask(String model,String prompt){if(!LLM)throw new IllegalStateException("Language model runtime not installed");return new String(askNative(model,prompt.getBytes(StandardCharsets.UTF_8)),StandardCharsets.UTF_8);}
    static synchronized String transcribe(String model,String wav){if(!STT)throw new IllegalStateException("Speech runtime not installed");return new String(transcribeNative(model,wav),StandardCharsets.UTF_8);}
}
