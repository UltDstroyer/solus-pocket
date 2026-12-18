package me.solus.pocket;
import java.io.*;
import java.util.Arrays;
final class VaultCryptoTest {
    static int checks;
    static void check(boolean b){checks++;if(!b)throw new AssertionError("Vault check "+checks);}
    interface Op{void call()throws Exception;}
    static void rejected(Op x)throws Exception{boolean yes=false;try{x.call();}catch(IOException e){yes=true;}check(yes);}
    static byte[] encrypt(byte[] p,byte[] key,String path)throws Exception{ByteArrayOutputStream o=new ByteArrayOutputStream();VaultCrypto.encrypt(new ByteArrayInputStream(p),o,key,path,1000000);return o.toByteArray();}
    static byte[] decrypt(byte[] p,byte[] key,String path)throws Exception{ByteArrayOutputStream o=new ByteArrayOutputStream();VaultCrypto.decrypt(new ByteArrayInputStream(p),o,key,path,1000000);return o.toByteArray();}
    public static void main(String[] args)throws Exception{
        byte[] key=VaultCrypto.random(32),id=VaultCrypto.random(16);
        char[] p="old password long enough".toCharArray(),q="new password long enough".toCharArray();
        byte[] m=VaultCrypto.wrap(p,key,id,1);
        check(m.length==VaultCrypto.META);check(Arrays.equals(key,VaultCrypto.unwrap(p,m)));check(Arrays.equals(id,VaultCrypto.id(m)));
        rejected(()->VaultCrypto.unwrap(q,m));rejected(()->VaultCrypto.wrap("short".toCharArray(),key,id,1));
        byte[] next=VaultCrypto.wrap(q,key,id,2);check(VaultCrypto.generation(next)==2);check(Arrays.equals(key,VaultCrypto.unwrap(q,next)));rejected(()->VaultCrypto.unwrap(p,next));
        byte[] altered=m.clone();altered[12]^=1;rejected(()->VaultCrypto.unwrap(p,altered));
        for(int n:new int[]{0,1,65535,65536,65537,200000}){
            byte[] bytes=VaultCrypto.random(n),ct=encrypt(bytes,key,"Daily/today.md");
            check(Arrays.equals(bytes,decrypt(ct,key,"Daily/today.md")));
            check(!Arrays.equals(ct,encrypt(bytes,key,"Daily/today.md")));
            rejected(()->decrypt(ct,key,"Daily/yesterday.md"));
            rejected(()->decrypt(Arrays.copyOf(ct,ct.length-1),key,"Daily/today.md"));
            rejected(()->decrypt(Arrays.copyOf(ct,ct.length+1),key,"Daily/today.md"));
            byte[] tamper=ct.clone();tamper[tamper.length-1]^=1;rejected(()->decrypt(tamper,key,"Daily/today.md"));
        }
        VaultSession.open("tree",key,m);check(!VaultSession.ready("tree"));VaultSession.activate("tree");check(VaultSession.ready("tree"));check(!VaultSession.ready("other"));VaultSession.lock();rejected(()->VaultSession.key("tree"));
        System.out.println("Vault cryptography/session: "+checks+" checks passed");
    }
}
