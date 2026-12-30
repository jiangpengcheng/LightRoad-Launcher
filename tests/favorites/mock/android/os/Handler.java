package android.os;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** The test thread controls both UI callbacks and virtual time. */
public final class Handler {
    private final LinkedBlockingQueue<Runnable> queue=new LinkedBlockingQueue<>();
    private Runnable timeout;

    public void post(Runnable r) { queue.add(r); }
    public void postDelayed(Runnable r,long ms) {
        assert timeout==null && ms==8000;
        timeout=r;
    }
    public void removeCallbacks(Runnable r) { if(timeout==r)timeout=null; }
    public void expire() { timeout.run(); }
    public void dispatch() throws InterruptedException {
        Runnable r=queue.poll(5,TimeUnit.SECONDS);
        if(r==null)throw new AssertionError("Missing UI result");
        r.run();
        assert timeout==null;
    }
    public void idle() { assert queue.isEmpty() && timeout==null; }
}
