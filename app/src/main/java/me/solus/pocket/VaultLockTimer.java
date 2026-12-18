package me.solus.pocket;

/** Monotonic idle/away deadline, independent of wall clock changes. */
final class VaultLockTimer {
    static final int DEFAULT_MINUTES=10;
    static final int[] OPTIONS={0,1,5,10,15,30,60};
    private long deadline=-1;
    static int validMinutes(int value){
        for(int n:OPTIONS)if(n==value)return n;
        return DEFAULT_MINUTES;
    }
    static String label(int value){
        int n=validMinutes(value);
        return n==0?"Immediately when leaving":n==1?"1 minute":n+" minutes";
    }
    void reset(long now,int minutes,boolean away){
        int n=validMinutes(minutes);
        deadline=n==0&&!away?-1:now+n*60_000L;
    }
    void clear(){deadline=-1;}
    boolean expired(long now){return deadline>=0&&now>=deadline;}
    long remaining(long now){return deadline<0?-1:Math.max(0,deadline-now);}
}
