package io.github.yuntumusic.lr;

// Compile-time signatures only. None of these stub classes are put into the APK.
abstract class PlaybackService extends android.app.Service {
    abstract Track current();
    abstract boolean isPlaying();
    abstract boolean isBluetooth();
    abstract int position();
}
abstract class FloatingPlayer {
    abstract PlaybackService lrService();
    abstract org.json.JSONArray lrRead(Track track);
}
class Track {String id,name,artist;}
