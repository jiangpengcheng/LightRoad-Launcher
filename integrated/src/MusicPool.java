package io.github.yuntumusic.qq;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** The launcher can stay alive for a whole trip. Retire unused music worker threads. */
final class MusicPool {
    static ExecutorService create(int max) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(max, max, 15L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }
}
