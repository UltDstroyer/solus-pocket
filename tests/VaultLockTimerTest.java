package me.solus.pocket;
final class VaultLockTimerTest {
    static int count;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);count++;}
    public static void main(String[] args){
        VaultLockTimer t=new VaultLockTimer();
        check(t.remaining(0)==-1&&!t.expired(1),"locked/no timer");
        check(VaultLockTimer.DEFAULT_MINUTES==10&&VaultLockTimer.validMinutes(-1)==10&&VaultLockTimer.validMinutes(999)==10,"ten minute default and invalid values");
        t.reset(1000,10,false);
        check(t.remaining(1000)==600000,"ten minute idle session");
        check(!t.expired(600999)&&t.remaining(600999)==1,"valid until deadline");
        check(t.expired(601000)&&t.remaining(601001)==0,"deadline inclusive");
        t.reset(500000,10,false);
        check(!t.expired(601000)&&t.expired(1100000),"activity extends deadline");
        t.reset(510000,10,true);
        check(!t.expired(1109999)&&t.expired(1110000),"ten minutes away");
        t.reset(111000,0,false);
        check(!t.expired(900000)&&t.remaining(900000)==-1,"immediate mode foreground");
        t.reset(112000,0,true);
        check(t.expired(112000),"immediate mode background");
        t.reset(2000,5,false);
        check(t.expired(302000)&&!t.expired(301999),"custom delay");
        t.clear();check(!t.expired(Long.MAX_VALUE),"manual lock clears deadline");
        System.out.println("PASS: "+count+" auto-lock timer assertions");
    }
}
