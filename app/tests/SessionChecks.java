package local.family.vault;
public class SessionChecks{
    static int n;
    static void yes(boolean b){if(!b)throw new AssertionError("Session check "+(n+1));n++;}
    public static void main(String[] args)throws Exception{
        SessionWindow w=new SessionWindow();
        yes(!w.active()&&!w.valid(1000)&&w.remaining(1000)==0);
        w.begin(1000);
        yes(w.valid(1000)&&w.remaining(1000)==270000);
        w.leave(2000,true);yes(w.valid(181999)&&w.enter(181999));
        yes(w.remaining(181999)==89001);
        w.leave(182000,true);yes(w.enter(270999)&&w.remaining(270999)==1);
        yes(!w.valid(271000)&&!w.enter(271000)&&!w.active());
        w.begin(1000);w.leave(11000,false);
        yes(w.valid(130999)&&w.enter(130999));
        yes(w.remaining(130999)==140001);
        w.leave(131000,false);yes(w.valid(250999));
        yes(!w.enter(251000)&&!w.active());
        w.begin(1000);w.leave(2000,false);w.leave(5000,true);
        yes(!w.valid(122000)); // a second lifecycle stop cannot extend grace
        w.begin(1000);w.leave(250000,false);
        yes(w.remaining(250000)==21000&&!w.enter(271000));
        w.begin(42);w.clear();yes(!w.active()&&!w.enter(43));
        w.begin(0);yes(w.valid(0)&&w.remaining(0)==270000);
        w.clear();yes(!w.valid(1));
        java.util.concurrent.atomic.AtomicLong clock=new java.util.concurrent.atomic.AtomicLong(1000);
        w.begin(1000);
        CommitToken deadline=new CommitToken(true,clock::get,w.deadline());
        clock.set(271000);
        try{deadline.publish(()->{throw new AssertionError("Expired move ran");});throw new AssertionError("Expired save accepted");}
        catch(java.io.InterruptedIOException expected){yes(!deadline.committed());}
        clock.set(270999);CommitToken fresh=new CommitToken(true,clock::get,w.deadline());
        java.util.concurrent.atomic.AtomicBoolean published=new java.util.concurrent.atomic.AtomicBoolean();
        fresh.publish(()->published.set(true));yes(published.get()&&fresh.committed());
        System.out.println(n+" session-window checks passed (picker, grace, deadline, repeat stop, explicit clear).");
    }
}
