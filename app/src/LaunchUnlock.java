package local.family.vault;
/** One initial system prompt, consumed before starting authentication. Never auto-retries cancellation. */
final class LaunchUnlock {
    private boolean waiting;
    void arm(boolean pickerPending){waiting=!pickerPending;}
    boolean pending(){return waiting;}
    boolean take(boolean resumed,boolean focused,boolean stopped,boolean authInProgress,boolean sessionActive,boolean vaultOpen,boolean pickerPending){
        if(!waiting||!resumed||!focused||stopped||authInProgress||sessionActive||vaultOpen||pickerPending)return false;
        waiting=false;return true;
    }
    void cancel(){waiting=false;}
    static boolean protectCapture(boolean secret,boolean resumed,boolean stopped,boolean vaultOpen,boolean validSession){
        return secret||!resumed||stopped||!vaultOpen||!validSession;
    }
}
