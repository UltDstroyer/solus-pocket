package me.solus.pocket;
import java.io.*;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Versioned authenticated formats. Every chunk, including the end marker, is authenticated. */
final class VaultCrypto {
    static final int CHUNK=65536, ROUNDS=600000, META=104;
    static final SecureRandom RNG=new SecureRandom();
    static byte[] random(int size){byte[] b=new byte[size];RNG.nextBytes(b);return b;}
    static byte[] derive(char[] pass,byte[] salt)throws GeneralSecurityException {
        PBEKeySpec spec=new PBEKeySpec(pass,salt,ROUNDS,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}
        finally{spec.clearPassword();}
    }
    static byte[] crypt(int mode,byte[] key,byte[] nonce,byte[] aad,byte[] input)throws GeneralSecurityException {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
        cipher.updateAAD(aad);return cipher.doFinal(input);
    }
    static byte[] wrap(char[] pass,byte[] key,byte[] id,long generation)throws IOException {
        if(pass.length<12||pass.length>256)throw new IOException("Choose a password of 12–256 characters");
        byte[] salt=random(16),nonce=random(12),k=null;
        byte[] header=ByteBuffer.allocate(56).putInt(0x53564b31).putLong(generation).put(id).put(salt).put(nonce).array();
        try{k=derive(pass,salt);return ByteBuffer.allocate(META).put(header).put(crypt(Cipher.ENCRYPT_MODE,k,nonce,header,key)).array();}
        catch(GeneralSecurityException e){throw new IOException("Vault encryption unavailable",e);}
        finally{if(k!=null)Arrays.fill(k,(byte)0);}
    }
    static long generation(byte[] meta)throws IOException{
        if(meta.length!=META||ByteBuffer.wrap(meta).getInt()!=0x53564b31)throw new IOException("Invalid vault header");
        long g=ByteBuffer.wrap(meta,4,8).getLong();if(g<1)throw new IOException("Invalid vault generation");return g;
    }
    static byte[] id(byte[] meta)throws IOException{generation(meta);return Arrays.copyOfRange(meta,12,28);}
    static byte[] unwrap(char[] pass,byte[] meta)throws IOException{
        generation(meta);if(pass.length>256)throw new IOException("Password too long");
        byte[] k=null;try{k=derive(pass,Arrays.copyOfRange(meta,28,44));return crypt(Cipher.DECRYPT_MODE,k,Arrays.copyOfRange(meta,44,56),Arrays.copyOf(meta,56),Arrays.copyOfRange(meta,56,META));}
        catch(GeneralSecurityException e){throw new IOException("Incorrect password or damaged vault header",e);}
        finally{if(k!=null)Arrays.fill(k,(byte)0);}
    }
    static byte[] aad(byte[] id,String path,long i,int len){
        byte[] p=path.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(16+8+4+p.length).put(id).putLong(i).putInt(len).put(p).array();
    }
    static void encrypt(InputStream in,OutputStream target,byte[] key,String path,long max)throws IOException{
        DataOutputStream out=new DataOutputStream(target);byte[] id=random(16),buf=new byte[CHUNK];out.writeInt(0x53564631);out.write(id);
        long i=0,total=0;
        try{while(true){int n=0,r;while(n<buf.length&&(r=in.read(buf,n,buf.length-n))>0)n+=r;
            total+=n;if(total>max)throw new IOException("File exceeds vault size limit");
            byte[] nonce=random(12);out.writeInt(n);out.write(nonce);out.write(crypt(Cipher.ENCRYPT_MODE,key,nonce,aad(id,path,i++,n),Arrays.copyOf(buf,n)));if(n==0)break;}
            out.flush();
        }catch(GeneralSecurityException e){throw new IOException("Encryption failed",e);}
        finally{Arrays.fill(buf,(byte)0);}
    }
    static void decrypt(InputStream source,OutputStream out,byte[] key,String path,long max)throws IOException{
        DataInputStream in=new DataInputStream(source);if(in.readInt()!=0x53564631)throw new IOException("Not an encrypted Solus file");
        byte[] id=new byte[16];in.readFully(id);long i=0,total=0;
        try{while(true){int n=in.readInt();if(n<0||n>CHUNK||(total+=n)>max)throw new IOException("Invalid encrypted file length");
            byte[] nonce=new byte[12],ct=new byte[n+16];in.readFully(nonce);in.readFully(ct);
            byte[] plain=crypt(Cipher.DECRYPT_MODE,key,nonce,aad(id,path,i++,n),ct);
            try{if(n==0){if(in.read()!=-1)throw new IOException("Unexpected encrypted file data");break;}out.write(plain);}finally{Arrays.fill(plain,(byte)0);}
        }}catch(GeneralSecurityException e){throw new IOException("Encrypted file failed authentication",e);}
    }
}
