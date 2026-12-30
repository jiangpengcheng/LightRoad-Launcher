package io.github.yuntumusic.qq;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.*;
import org.json.JSONObject;

/** Compile-time signatures only. Implementations come from rc.4. */
final class Track {
    String id, name, artist, cover, album;
    static native java.util.ArrayList<Track> parse(org.json.JSONArray items) throws org.json.JSONException;
}

final class BackendTrust {
    static native javax.net.ssl.X509TrustManager system();
    static native javax.net.ssl.X509TrustManager withExtraRoot(javax.net.ssl.X509TrustManager original,
            java.io.InputStream root);
}

final class MainActivity extends android.app.Activity {
    PlaybackService service;
    java.util.ArrayList<Track> fmItems;
    MusicPage musicPage;
    int pageVersion;
    boolean liked, likeBusy;
    String displayedId;
    boolean compact, scrubbing;
    LinearLayout content;
    PlayerViews.Art albumArt, miniArt;
    PlayerViews.Icon play, likeButton, mode, saveButton, queueButton;
    PlayerViews.Progress bottomProgress;
    TextView nowTitle, nowState, time, elapsed, total, songTitle, songArtist, playerStatus;
    PlayerViews.Lyrics lyricsView;
    SeekBar seek;
    String section, navSection, coverUrl, lyricEmpty;
    native void changed();
    native void clearPage();
    native void choosePlaylist();
    native void loadPresentation(Track track);
    native void nowPlaying();
    native void playlists();
    native void fm();
    native void search();
    native void queue();
    native void renderLyrics();
    native void togglePlayback();
    native void toggleLike();
    native String clock(int ms);
}

final class PlayerViews {
    static class Icon extends android.view.View {
        Icon(Context c, String kind, String name, Runnable action) { super(c); }
        boolean active, bare;
    }
    static class Art extends android.view.View {
        Art(Context c, boolean logo) { super(c); }
        native void bitmap(android.graphics.Bitmap value);
    }
    static class Progress extends android.view.View {
        Progress(Context c) { super(c); }
    }
    static class Lyrics extends android.view.View {
        Lyrics(Context c) { super(c); }
    }
}

final class ArtworkLoader {
    static native void load(PlayerViews.Art view, String url, int size);
}

class QQTransport {}

class NativeApi {
    static final class Session {
        Session(JSONObject credential, long generation) {}
    }
    static final class Failure extends java.io.IOException {
        Failure(int code, String message, String name) { super(message); }
    }
    NativeApi(Context context, QQTransport transport) {}
    native JSONObject request(String method, String path) throws Exception;
    static native JSONObject track(JSONObject raw) throws org.json.JSONException;
    native JSONObject radarPage(Session session, JSONObject params) throws Exception;
    static native NativeApi get(Context context);
    native void cancelQr();
}

final class ConnectionFailure {
    static native boolean retryable(String method, int status, Throwable error);
    static native String message(Throwable error);
}

final class BluetoothSource {
    volatile boolean closed;
    volatile int epoch, controlVersion;
    android.os.Handler worker, main;
    android.os.IBinder remote, callback;
    Context context;
    android.content.ServiceConnection connection;
    boolean bound;
    String peer;
    native Object call(int code, Object arg, boolean cleanup) throws android.os.RemoteException;
    native boolean ready();
    native boolean usesOriginalPlayer();
}

abstract class PlaybackService extends android.app.Service {
    interface Listener { void changed(); }
    Listener listener;
    android.media.AudioManager audio;
    boolean hasFocus, resumeOnFocus;
    BluetoothSource bluetooth;
    boolean bluetoothFocusSuppressed;
    long lastProgressAt;
    abstract boolean acquireFocus();
    abstract void releaseFocus();
    abstract void onAudioFocusChange(int change);
    int generation;
    int heartTicket, index, pageOffset, queueRevision, skippedFmBatches;
    boolean fm, playing, pendingUnavailable;
    String pagePath, state;
    java.util.ArrayList<Track> queue;
    java.util.HashSet<String> unavailableTracks;
    abstract void changed();
    abstract void resetUnavailable();
    abstract void failed(String message);
    abstract void releasePlayer();
    abstract void load();
    abstract void loadContinuation();
    abstract String mode();
    abstract String queueStatus();
    abstract boolean queueLoading();
    abstract java.util.ArrayList<Track> tracks();
    abstract void select(int index);
    MusicFrame channel;
    boolean ready, wantsPlay, stopped;
    android.os.Handler handler;
    Runnable mediaTick, stallCheck;
    AsyncPlayer player;
    abstract Track current();
    abstract boolean isPlaying();
    abstract boolean isBluetooth();
    abstract void selectSource(boolean bluetooth);
    abstract int position();
    abstract int duration();
    abstract void play();
    abstract void playQueue(java.util.ArrayList<Track> items, int index, boolean fm,
            String pagePath, int pageOffset, boolean pageMore);
    abstract void startAfterLaunch();
    abstract void pause();
    abstract void toggle();
    abstract void previous();
    abstract void next(boolean manual);
    abstract void seek(int ms);
    abstract void stopPlayback();
    abstract void clearQueue();
    abstract void reloadCloudQueue();
    abstract void cycleMode();
    abstract void startupSettingsChanged();
}

final class AsyncPlayer {
    native void start();
    android.os.Handler worker;
    Runnable poll;
    volatile boolean closed;
}

final class Api {
    interface Callback { void done(JSONObject result, String error); }
    static java.util.concurrent.ExecutorService POOL;
    static native javax.net.ssl.SSLSocketFactory tls(Context context) throws Exception;
    static native SharedPreferences prefs(Context ctx);
    static native int fmCount(Context ctx);
    static native String encode(String id);
    static native void request(Context ctx, String method, String path, Callback callback);
    static native void qqRequest(Context ctx, String method, String path, Callback callback);
}
