package android.content;

import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** In-process fake for the package manager and content resolver. No device I/O. */
public class Context {
    public final Thread main=Thread.currentThread();
    public ProviderInfo info=new ProviderInfo();
    public Cursor rows;
    public Intent sent;
    public int reads,sends;
    public boolean denied;
    private CountDownLatch entered,release;
    private Thread worker;

    public Context getPackageManager() { return this; }
    public Context getApplicationContext() { return this; }
    public Context getContentResolver() { return this; }
    public ProviderInfo resolveContentProvider(String authority,int flags) {
        assert Thread.currentThread()!=main;
        assert "com.autonavi.amapauto.provider.search".equals(authority);
        return info;
    }
    public Cursor query(Uri uri,String[] fields,String selection,String[] args,String order) {
        assert Thread.currentThread()!=main;
        assert uri.toString().equals("content://com.autonavi.amapauto.provider.search/get_fav_poi");
        assert Arrays.equals(fields,new Cursor().fields);
        assert selection==null && args==null && order==null;
        reads++;
        if(denied)throw new SecurityException();
        if(entered!=null) {
            worker=Thread.currentThread();
            entered.countDown();
            try {
                if(!release.await(5,TimeUnit.SECONDS))throw new AssertionError("Worker not released");
            } catch(InterruptedException e) { throw new AssertionError(e); }
        }
        return rows;
    }
    public void blockNextRead() {
        entered=new CountDownLatch(1);
        release=new CountDownLatch(1);
    }
    public void awaitRead() throws InterruptedException {
        if(!entered.await(5,TimeUnit.SECONDS))throw new AssertionError("Missing query");
    }
    public void finishRead() throws InterruptedException {
        release.countDown();
        worker.join(5000);
        assert !worker.isAlive();
        entered=release=null;
    }
    public void sendBroadcast(Intent intent) { sent=intent; sends++; }
}
