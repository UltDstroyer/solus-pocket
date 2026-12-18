package me.solus.pocket;
import java.io.IOException;
import java.util.Arrays;
final class VaultSession {
    private static String tree="";
    private static byte[] key,meta;
    private static boolean ready;
    private static long epoch;
    static synchronized void open(String t,byte[] k,byte[] m){lock();tree=t;key=k.clone();meta=m.clone();}
    static synchronized boolean authenticated(String t){return key!=null&&tree.equals(t);}
    static synchronized boolean ready(String t){return authenticated(t)&&ready;}
    static synchronized void activate(String t)throws IOException{if(!authenticated(t))throw new IOException("Vault locked");ready=true;}
    static synchronized byte[] key(String t)throws IOException{if(!authenticated(t))throw new IOException("Unlock your vault first");return key.clone();}
    static synchronized byte[] meta(String t)throws IOException{if(!authenticated(t))throw new IOException("Vault locked");return meta.clone();}
    static synchronized void update(String t,byte[] m)throws IOException{if(!authenticated(t))throw new IOException("Vault locked");meta=m.clone();}
    static synchronized long epoch(){return epoch;}
    static synchronized void lock(){if(key!=null)Arrays.fill(key,(byte)0);key=null;meta=null;tree="";ready=false;epoch++;}
}
