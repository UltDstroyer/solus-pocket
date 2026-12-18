package me.solus.pocket;

import java.io.*;
import java.util.Arrays;

/** Four ordered, bounded, vault-encrypted shortcut prompts; no plaintext settings. */
final class MemoryShortcuts {
    static final int COUNT=4, MAX_CHARS=500, MAX_BYTES=8192;
    private static final int MAGIC=0x53534331; // SSC1
    static String[] defaults(){
        return new String[]{"What happened yesterday?","What have I been interested in recently?","What book ideas have I come up with?","What decisions have I made recently?"};
    }
    static String[] normalize(String[] prompts)throws IOException{
        if(prompts==null||prompts.length!=COUNT)throw new IOException("Exactly four shortcuts are required");
        String[] result=new String[COUNT];
        for(int i=0;i<COUNT;i++){
            if(prompts[i]==null)throw new IOException("Shortcut "+(i+1)+" cannot be empty");
            String prompt=prompts[i].trim();
            if(prompt.isEmpty()||prompt.length()>MAX_CHARS)throw new IOException("Shortcut "+(i+1)+" needs 1–"+MAX_CHARS+" characters");
            result[i]=prompt;
        }
        return result;
    }
    static String fileName(byte[] meta)throws IOException{
        StringBuilder s=new StringBuilder("memory-shortcuts-");
        for(byte b:VaultCrypto.id(meta)){
            s.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
        }
        return s.append(".solus").toString();
    }
    static void write(OutputStream out,String[] prompts,byte[] key,String name)throws IOException{
        String[] valid=normalize(prompts);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream data=new DataOutputStream(bytes);
        data.writeInt(MAGIC);
        for(String p:valid)data.writeUTF(p);
        byte[] plain=bytes.toByteArray();
        try{VaultCrypto.encrypt(new ByteArrayInputStream(plain),out,key,"Shortcuts/"+name,MAX_BYTES);}
        finally{Arrays.fill(plain,(byte)0);}
    }
    static String[] read(InputStream in,byte[] key,String name)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        VaultCrypto.decrypt(in,bytes,key,"Shortcuts/"+name,MAX_BYTES);
        byte[] plain=bytes.toByteArray();
        try(DataInputStream data=new DataInputStream(new ByteArrayInputStream(plain))){
            if(data.readInt()!=MAGIC)throw new IOException("Unsupported shortcut format");
            String[] prompts=new String[COUNT];
            for(int i=0;i<COUNT;i++)prompts[i]=data.readUTF();
            if(data.read()!=-1)throw new IOException("Unexpected shortcut data");
            return normalize(prompts);
        }finally{Arrays.fill(plain,(byte)0);}
    }
}
