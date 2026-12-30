package cn.lightroad.loadtest;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.SystemClock;

public final class Worker extends Service implements Runnable {
    private Thread thread;
    private volatile int result;

    @Override public void onCreate() {
        super.onCreate();
        thread = new Thread(this, "Test load");
        thread.start();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        thread.interrupt();
        super.onDestroy();
    }

    @Override public void run() {
        long end = SystemClock.elapsedRealtime() + 600000L;
        byte[] buffer = new byte[6 * 1024 * 1024];
        for (int p = 0; p < buffer.length; p += 4096) buffer[p] = 1;
        int value = 1;
        while (SystemClock.elapsedRealtime() < end) {
            // Spend about 8 ms of each 100 ms cycle touching the allocated pages.
            long until = System.nanoTime() + 8000000L;
            do {
                for (int p = 0; p < buffer.length; p += 4096)
                    value = 31 * value + buffer[p];
            } while (System.nanoTime() < until);
            result = value;
            try {
                Thread.sleep(92);
            } catch (InterruptedException stopped) {
                return;
            }
        }
        if (!Thread.currentThread().isInterrupted()) stopSelf();
    }
}
