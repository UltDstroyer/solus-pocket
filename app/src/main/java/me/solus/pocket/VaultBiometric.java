package me.solus.pocket;
import android.app.Activity;
import android.content.*;
import android.hardware.biometrics.*;
import android.os.*;
import android.security.keystore.*;
import android.util.Base64;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.util.Arrays;

/** Strong biometrics authorize an Android Keystore operation, not merely a UI gate. */
final class VaultBiometric {
    interface Result {void complete(byte[] key,Exception error);}
    static String alias(byte[] meta)throws Exception{
        byte[] id=VaultCrypto.id(meta);
        StringBuilder b=new StringBuilder("solus.vault.");for(byte x:id)b.append(String.format(java.util.Locale.ROOT,"%02x",x&255));return b.toString();
    }
    static String fingerprint(byte[] m)throws Exception{return Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(m),Base64.NO_WRAP);}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("vault_biometric",0);}
    static boolean supported(Context c){return Build.VERSION.SDK_INT>=30&&c.getSystemService(BiometricManager.class).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)==BiometricManager.BIOMETRIC_SUCCESS;}
    static boolean enabled(Context c,byte[] m){try{return supported(c)&&prefs(c).getString(alias(m)+".fp","").equals(fingerprint(m));}catch(Exception e){return false;}}
    static boolean lastFingerprint(Context c,byte[] m){try{return prefs(c).getBoolean(alias(m)+".lastFingerprint",false);}catch(Exception e){return false;}}
    static void rememberMethod(Context c,byte[] m,boolean fingerprint){try{prefs(c).edit().putBoolean(alias(m)+".lastFingerprint",fingerprint).commit();}catch(Exception ignored){}}
    static KeyStore keys()throws Exception{KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);return ks;}
    static void disable(Context c,byte[] meta)throws Exception{String a=alias(meta);prefs(c).edit().remove(a+".fp").remove(a+".iv").remove(a+".ct").remove(a+".lastFingerprint").commit();keys().deleteEntry(a);}
    static CancellationSignal prompt(Activity a,byte[] meta,byte[] enrollmentKey,Result result)throws Exception{
        if(!supported(a))throw new IllegalStateException("Strong fingerprint authentication is not available");
        String alias=alias(meta);boolean enroll=enrollmentKey!=null;
        KeyStore ks=keys();Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        if(enroll){
            disable(a,meta);KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            gen.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUserAuthenticationRequired(true).setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG)
                .setInvalidatedByBiometricEnrollment(true).build());
            cipher.init(Cipher.ENCRYPT_MODE,gen.generateKey());
        }else{
            if(!enabled(a,meta))throw new IllegalStateException("Fingerprint unlock is not configured");
            cipher.init(Cipher.DECRYPT_MODE,(SecretKey)ks.getKey(alias,null),new GCMParameterSpec(128,Base64.decode(prefs(a).getString(alias+".iv",""),Base64.NO_WRAP)));
        }
        CancellationSignal cancel=new CancellationSignal();
        BiometricPrompt prompt=new BiometricPrompt.Builder(a).setTitle(enroll?"Enable fingerprint unlock":"Unlock Solus")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButton("Use password",a.getMainExecutor(),(d,w)->{}).build();
        prompt.authenticate(new BiometricPrompt.CryptoObject(cipher),cancel,a.getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult auth){
                try{
                    Cipher c=auth.getCryptoObject().getCipher();c.updateAAD(meta);
                    if(enroll){
                        byte[] ct=c.doFinal(enrollmentKey);
                        if(!prefs(a).edit().putString(alias+".fp",fingerprint(meta)).putString(alias+".iv",Base64.encodeToString(c.getIV(),Base64.NO_WRAP)).putString(alias+".ct",Base64.encodeToString(ct,Base64.NO_WRAP)).commit())throw new IllegalStateException("Could not save fingerprint unlock");
                        result.complete(null,null);
                    }else result.complete(c.doFinal(Base64.decode(prefs(a).getString(alias+".ct",""),Base64.NO_WRAP)),null);
                }catch(Exception e){result.complete(null,e);}
                finally{if(enroll)Arrays.fill(enrollmentKey,(byte)0);}
            }
            @Override public void onAuthenticationError(int code,CharSequence message){if(enroll)Arrays.fill(enrollmentKey,(byte)0);result.complete(null,new IllegalStateException("Fingerprint cancelled or unavailable; use your password"));}
        });return cancel;
    }
}
