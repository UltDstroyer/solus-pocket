package me.solus.pocket;
final class UnlockPromptPolicyTest {
    static int checks;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    public static void main(String[] args){
        UnlockPromptPolicy p=new UnlockPromptPolicy();
        check(!p.claim(false,true,true),"password was last");
        check(!p.claim(true,false,true),"biometric unavailable");
        check(!p.claim(true,true,false),"screen not visible");
        check(p.claim(true,true,true),"automatic fingerprint prompt");
        check(!p.claim(true,true,true),"cancellation/focus never loops");
        p.reset();check(p.claim(true,true,true),"next vault lock can prompt");
        p.reset();p.manual();check(!p.claim(true,true,true),"manual unlock suppresses automatic prompt");
        p.reset();check(!p.claim(false,true,true),"successful password changes method");
        check(p.claim(true,true,true),"successful fingerprint changes method");
        System.out.println("PASS: "+checks+" unlock-prompt policy assertions");
    }
}
