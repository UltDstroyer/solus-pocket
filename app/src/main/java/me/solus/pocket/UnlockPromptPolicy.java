package me.solus.pocket;

/** Auto prompt at most once per locked screen cycle; cancellation never loops. */
final class UnlockPromptPolicy {
    private boolean attempted;
    boolean claim(boolean lastFingerprint,boolean available,boolean visible){
        if(attempted||!lastFingerprint||!available||!visible)return false;
        attempted=true;return true;
    }
    void manual(){attempted=true;}
    void reset(){attempted=false;}
}
