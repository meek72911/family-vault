package local.family.vault;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public final class CommitChecks {
    static int n;
    static void yes(boolean ok){if(!ok)throw new AssertionError("Check "+(n+1));n++;}
    public static void main(String[] args)throws Exception{
        CommitToken before=new CommitToken(true);
        yes(!before.cancel());
        try{before.publish(()->{throw new AssertionError("Canceled move ran");});throw new AssertionError("Accepted canceled move");}catch(InterruptedIOException expected){yes(true);}
        yes(before.consumesInput&&!before.committed());
        CommitToken after=new CommitToken(false);
        AtomicInteger calls=new AtomicInteger();
        after.publish(()->calls.incrementAndGet());
        yes(after.committed()&&after.cancel()&&calls.get()==1&&!after.consumesInput);
        CommitToken failed=new CommitToken(false);
        try{failed.publish(()->{throw new IOException("Move failure");});throw new AssertionError();}catch(IOException expected){yes(!failed.committed());}
        // Race test: cancel and commit may win; there is never a publication after cancel wins.
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try{
            for(int i=0;i<500;i++){
                CommitToken t=new CommitToken(true);
                AtomicInteger writes=new AtomicInteger();
                CountDownLatch start=new CountDownLatch(1);
                Future<Boolean> moved=pool.submit(()->{start.await();try{t.publish(()->writes.incrementAndGet());return true;}catch(InterruptedIOException canceled){return false;}});
                Future<Boolean> cancelled=pool.submit(()->{start.await();return t.cancel();});
                start.countDown();
                boolean published=moved.get(), alreadyCommitted=cancelled.get();
                yes(published==alreadyCommitted && writes.get()==(published?1:0));
            }
        }finally{pool.shutdownNow();}
        AtomicBoolean cancel=new AtomicBoolean();
        try{Bounded.read(new InputStream(){
            public int read(){return -1;}
            public int read(byte[] b){cancel.set(true);b[0]=1;return 1;}
        },-1,cancel);throw new AssertionError();}catch(InterruptedIOException expected){yes(true);}
        // A known declared length mismatch must be rejected, even if provider returns extra data.
        try{Bounded.read(new ByteArrayInputStream(new byte[3]),2,new AtomicBoolean());throw new AssertionError();}catch(IOException expected){yes(true);}
        System.out.println(n+" commit/cancellation checks passed (500 concurrent races).");
    }
}
