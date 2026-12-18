package me.solus.pocket;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class MemoryShortcutsTest {
    static int count;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);count++;}
    interface Attempt{void run()throws IOException;}
    static void rejected(Attempt a,String name)throws Exception{
        try{a.run();}catch(IOException e){count++;return;}throw new AssertionError(name);
    }
    public static void main(String[] args)throws Exception{
        String[] defaults=MemoryShortcuts.defaults();
        check(defaults.length==4&&defaults[1].equals("What have I been interested in recently?"),"four current defaults");
        defaults[0]="changed";check(!MemoryShortcuts.defaults()[0].equals("changed"),"defaults are independent copies");
        String[] prompts={"  List my writing ideas  ","Research 🧠","Plans\nfor next week","Recent notes about friends"};
        String[] expected={"List my writing ideas","Research 🧠","Plans\nfor next week","Recent notes about friends"};
        check(Arrays.equals(MemoryShortcuts.normalize(prompts),expected),"order and Unicode preserved");
        rejected(()->MemoryShortcuts.normalize(new String[]{"one"}),"wrong count");
        rejected(()->MemoryShortcuts.normalize(new String[]{" ","two","three","four"}),"blank prompt");
        rejected(()->MemoryShortcuts.normalize(new String[]{null,"two","three","four"}),"null prompt");
        String[] tooLong=expected.clone();char[] chars=new char[501];Arrays.fill(chars,'a');tooLong[0]=new String(chars);
        rejected(()->MemoryShortcuts.normalize(tooLong),"oversized prompt");
        byte[] key=VaultCrypto.random(32),id=VaultCrypto.random(16);
        byte[] meta=VaultCrypto.wrap("test password 123".toCharArray(),key,id,1);
        String name=MemoryShortcuts.fileName(meta);
        check(name.matches("memory-shortcuts-[0-9a-f]{32}\\.solus"),"safe filename");
        byte[] changed=VaultCrypto.wrap("another password".toCharArray(),key,id,2);
        check(name.equals(MemoryShortcuts.fileName(changed)),"password changes retain shortcut identity");
        byte[] other=VaultCrypto.wrap("another password".toCharArray(),key,VaultCrypto.random(16),1);
        check(!name.equals(MemoryShortcuts.fileName(other)),"different vault has independent shortcuts");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        MemoryShortcuts.write(out,prompts,key,name);byte[] cipher=out.toByteArray();
        check(!new String(cipher,StandardCharsets.ISO_8859_1).contains("List my writing ideas"),"no plaintext prompt");
        check(Arrays.equals(MemoryShortcuts.read(new ByteArrayInputStream(cipher),key,name),expected),"encrypted round trip and ordering");
        check(Arrays.equals(MemoryShortcuts.read(new ByteArrayInputStream(cipher),VaultCrypto.unwrap("another password".toCharArray(),changed),name),expected),"new password retains prompts");
        rejected(()->MemoryShortcuts.read(new ByteArrayInputStream(cipher),VaultCrypto.random(32),name),"wrong key");
        rejected(()->MemoryShortcuts.read(new ByteArrayInputStream(cipher),key,MemoryShortcuts.fileName(other)),"wrong vault filename");
        byte[] tampered=cipher.clone();tampered[40]^=1;
        rejected(()->MemoryShortcuts.read(new ByteArrayInputStream(tampered),key,name),"edited ciphertext");
        rejected(()->MemoryShortcuts.read(new ByteArrayInputStream(Arrays.copyOf(cipher,cipher.length-1)),key,name),"truncated ciphertext");
        out.reset();MemoryShortcuts.write(out,MemoryShortcuts.defaults(),key,name);
        check(Arrays.equals(MemoryShortcuts.read(new ByteArrayInputStream(out.toByteArray()),key,name),MemoryShortcuts.defaults()),"reset defaults persists");
        System.out.println("PASS: "+count+" encrypted shortcut assertions");
    }
}
