package io.github.yuntumusic.qq;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import java.lang.ref.WeakReference;

/** One main-thread subscription per dashboard. ArtworkLoader owns the shared bitmaps. */
public final class MusicCover {
    private static final int SIZE = 96; // Same URL:size key as the music page's miniArt.
    private String source;
    private WeakReference<Callback> receiver;
    private Target target;
    private long retryAt;

    public interface Callback {
        /** Null selects the dashboard placeholder. Never recycle the shared bitmap. */
        void onCover(Bitmap value);
    }

    /** The caller keeps its callback alive. Progress and lyric updates reuse this request. */
    public void load(Activity home, String url, Callback callback) {
        if (home.isFinishing() || home.isDestroyed()) {
            cancel();
            return;
        }
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) url = "";
        boolean retry = url.equals(source) && receiver.get() == callback;
        // At boot the network may come up after the saved song. Allow one
        // retry on a later player update, without another timer or worker.
        if (retry && (target == null || target.loaded || SystemClock.elapsedRealtime() < retryAt)) return;
        cancel();
        source = url;
        receiver = new WeakReference<>(callback);
        if (url.isEmpty()) {
            callback.onCover(null);
            return;
        }
        // load clears the previous image synchronously, including on a cache miss.
        // A new target per change also distinguishes A -> B -> A with the same URL.
        target = new Target(home.getApplicationContext(), receiver);
        retryAt = retry ? Long.MAX_VALUE : SystemClock.elapsedRealtime() + 20000L;
        ArtworkLoader.load(target, url, SIZE);
    }

    /** Disconnect this page without disturbing any other consumer of the same image. */
    public void cancel() {
        if (receiver != null) receiver.clear();
        if (target != null) target.setTag(null);
        receiver = null;
        target = null;
        source = null;
    }

    // The stock loader holds a weak Art reference and checks its tag on the main thread.
    // No view is attached and no second BitmapShader or image cache is needed.
    private static final class Target extends PlayerViews.Art {
        private final WeakReference<Callback> receiver;
        boolean loaded;

        Target(Context app, WeakReference<Callback> receiver) {
            super(app, false);
            this.receiver = receiver;
        }

        @Override void bitmap(Bitmap value) {
            Callback callback = receiver.get();
            loaded = value != null && !value.isRecycled();
            if (callback != null) callback.onCover(loaded ? value : null);
        }
    }
}
