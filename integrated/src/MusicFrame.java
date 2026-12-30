package io.github.yuntumusic.qq;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import cn.lightroad.home.MusicLink;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/** Main-thread playback state shared with the launcher, using the existing player clock. */
final class MusicFrame implements Runnable, SharedPreferences.OnSharedPreferenceChangeListener {
    private final PlaybackService service;
    final MusicFocus focus;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean stopped = true, destroyed, lastPlaying, lastSeekable, lastMediaKeys;
    private int lastPosition, lastDuration;
    private String lastId = "", lastTitle = "", lastArtist = "", lastLine = "", lastNext = "";
    private String lastCover = "";
    private Presentation presentation;
    private AsyncPlayer observed;
    private boolean polling;
    private FirstRadio firstRadio;

    MusicFrame(PlaybackService service) {
        this.service = service;
        focus = new MusicFocus(service);
        Api.prefs(service).registerOnSharedPreferenceChangeListener(this);
    }

    public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (!destroyed && "autoPlay".equals(key)) service.startupSettingsChanged();
    }

    /** Both views use the same response. Drop the previous track on change or stop. */
    private static final class Presentation implements Api.Callback {
        final MusicFrame owner;
        final String path;
        final ArrayList<Api.Callback> views = new ArrayList<Api.Callback>(1);
        JSONObject value;
        boolean failed;

        Presentation(MusicFrame owner, String path) {
            this.owner = owner;
            this.path = path;
        }

        public void done(JSONObject result, String error) {
            if (!owner.destroyed && owner.presentation == this) {
                failed = error != null || result == null || result.optBoolean("lyricError");
                // Detail artwork can succeed independently of the lyric request.
                if (error == null && result != null) value = result;
                for (Api.Callback callback : views) callback.done(result, error);
                owner.run();
            }
            views.clear();
        }
    }

    private Presentation load(String path, Api.Callback page) {
        Presentation item = presentation;
        if (item == null || !path.equals(item.path) || (item.failed && page != null)) {
            presentation = item = new Presentation(this, path);
            if (page != null) item.views.add(page);
            Api.request(service, "GET", path, item);
        } else if (page != null) {
            if (item.value != null) page.done(item.value, null);
            else item.views.add(page);
        }
        return item;
    }

    static void request(Context source, String method, String path, Api.Callback page) {
        PlaybackService player = ((MainActivity)source).service;
        if (player == null || player.channel == null || player.channel.destroyed) {
            Api.request(source, method, path, page);
            return;
        }
        player.channel.load(path, page);
    }

    boolean loadingRadio() { return firstRadio != null; }

    private void notifyLoading(boolean loading) {
        MusicLink.publish(new Intent("cn.lightroad.home.LYRIC").putExtra("loadingRadio", loading ? MusicRadio.label(service) : null));
        if (service.listener != null) service.listener.changed();
    }

    private void cancelRadio() {
        if (firstRadio == null) return;
        firstRadio = null;
        notifyLoading(false);
    }

    private void loadFirstRadio() {
        if (firstRadio != null) return;
        if (!MusicAccount.signedIn(service)) {
            Toast.makeText(service, "请在音乐设置中扫码登录后收听" + MusicRadio.label(service), Toast.LENGTH_SHORT).show();
            service.stopSelf();
            return;
        }
        firstRadio = new FirstRadio();
        notifyLoading(true);
        MusicRadio.request(service, 0, firstRadio);
    }

    /** Only an explicit Play on an empty online queue can start a recommendation queue. */
    private final class FirstRadio implements Api.Callback {
        final int generation = service.generation;

        public void done(JSONObject response, String error) {
            if (destroyed || firstRadio != this) return;
            firstRadio = null;
            if (service.generation != generation || service.current() != null || service.isBluetooth()) return;
            ArrayList<Track> tracks = null;
            if (error == null && response != null) {
                try {
                    tracks = Track.parse(response.optJSONArray("items"));
                } catch (org.json.JSONException | RuntimeException badData) {
                    error = MusicRadio.label(service) + "响应异常，请重试";
                }
            }
            if (tracks != null && !tracks.isEmpty()) {
                service.playQueue(tracks, 0, true, MusicHeart.PATH, MusicRadio.next(response), false);
                return;
            }
            notifyLoading(false);
            Toast.makeText(service, error == null || error.isEmpty() ? MusicRadio.label(service) + "暂无歌曲，请稍后重试" : error,
                    Toast.LENGTH_LONG).show();
            service.stopSelf();
        }
    }

    private static void preview(PlaybackService player) {
        Track track = player.current();
        MusicLink.publish(track == null ? new Intent("cn.lightroad.home.LYRIC")
                : MusicResume.preview(clean(track.name), clean(track.artist), track.cover));
    }

    static void endResume(PlaybackService player, String reason) {
        if (player.wantsPlay || player.isPlaying() || player.channel.loadingRadio()) return;
        player.stopForeground(true);
        player.stopSelf();
        Toast.makeText(player, reason, Toast.LENGTH_SHORT).show();
    }

    /** Explicit service commands only. There is no exported seek receiver. */
    static int command(PlaybackService player, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        MusicFrame channel = player.channel;
        if ("play".equals(action) || "toggle".equals(action)) MusicSources.align(player);
        if ("resumeQueue".equals(action)) {
            // Sample the setting again when the service is ready. Never request recommendations on boot.
            if (MusicAccount.source(player).equals(intent.getStringExtra("source"))
                    && !player.wantsPlay && !player.isPlaying() && !channel.loadingRadio()) {
                if (!player.isBluetooth()) preview(player);
                if (player.current() != null && Api.prefs(player).getBoolean("autoPlay", false)) {
                    channel.focus.cancel();
                    player.startAfterLaunch();
                    return Service.START_NOT_STICKY;
                }
            }
            if (!channel.loadingRadio() && player.stopped && !player.isBluetooth()) player.stopSelf();
            return Service.START_NOT_STICKY;
        }
        if (("play".equals(action) || "toggle".equals(action))
                && !player.isBluetooth() && player.current() == null) {
            channel.loadFirstRadio();
            return Service.START_NOT_STICKY;
        }
        if ("stop".equals(action) || "pause".equals(action)) channel.cancelRadio();
        if ("play".equals(action)) {
            MusicFocus.manual(player);
            player.play();
        }
        else if ("pause".equals(action)) player.pause();
        else if ("toggle".equals(action)) player.toggle();
        else if ("next".equals(action)) player.next(true);
        else if ("previous".equals(action)) player.previous();
        else if ("stop".equals(action)) player.stopPlayback();
        else if ("selectSource".equals(action)) {
            String target = intent.getStringExtra("source");
            if (target == null && intent.hasExtra("bluetooth"))
                target = intent.getBooleanExtra("bluetooth", false)
                        ? MusicAccount.BLUETOOTH : MusicAccount.QQ;
            String previous = MusicAccount.source(player);
            MusicSources.select(player, target);
            if (!MusicAccount.source(player).equals(previous)) {
                channel.cancelRadio();
                if (!player.isBluetooth()) preview(player);
            }
        } else if ("logout".equals(action)) {
            if (!player.isBluetooth() && MusicAccount.source(player).equals(intent.getStringExtra("source"))) {
                channel.cancelRadio();
                player.clearQueue();
                preview(player);
            }
        }
        else if ("seek".equals(action)) {
            Track track = player.current();
            int position = intent.getIntExtra("position", -1);
            String title = intent.getStringExtra("title");
            if (track != null && !player.isBluetooth() && player.ready && position >= 0
                    && (title == null || clean(track.name).equals(title))) {
                player.seek(Math.min(position, Math.max(0, player.duration())));
            }
        }
        if (action != null && !player.isBluetooth() && !channel.loadingRadio()
                && (player.stopped || player.current() == null)) {
            player.stopForeground(true);
            player.stopSelf();
        }
        return Service.START_NOT_STICKY;
    }

    void update(boolean visible, boolean stopped) {
        if (destroyed) return;
        focus.update(stopped);
        if (firstRadio != null && (service.current() != null || firstRadio.generation != service.generation))
            cancelRadio();
        if (this.stopped && stopped) return;
        this.stopped = stopped;
        if (stopped) presentation = null;
        clocks();
        run();
    }

    /** Suspend the three stock timers on pause, without losing the queued player or lyrics. */
    private void clocks() {
        boolean active = !stopped && (service.wantsPlay || service.isPlaying());
        service.handler.removeCallbacks(service.mediaTick);
        if (active) service.handler.postDelayed(service.mediaTick, 1000L);
        final AsyncPlayer player = service.ready ? service.player : null;
        if (player == null) {
            observed = null;
            return;
        }
        if (observed == player && polling == active) return;
        observed = player;
        polling = active;
        if (service.stallCheck != null) {
            service.handler.removeCallbacks(service.stallCheck);
            if (active) service.handler.postDelayed(service.stallCheck, 1000L);
        }
        // Serialize with any currently running poll on the player thread; it re-posts itself.
        final boolean enable = active;
        if (!player.closed) player.worker.post(new Runnable() {
            public void run() {
                player.worker.removeCallbacks(player.poll);
                if (enable && !player.closed) player.worker.post(player.poll);
            }
        });
    }

    void destroy() {
        focus.destroy();
        Api.prefs(service).unregisterOnSharedPreferenceChangeListener(this);
        cancelRadio();
        update(false, true);
        destroyed = true;
        service.handler.removeCallbacks(service.mediaTick);
        observed = null;
        ui.removeCallbacks(this);
        if (presentation != null) presentation.views.clear();
        presentation = null;
    }

    public void run() {
        ui.removeCallbacks(this);
        if (destroyed) return;
        try {
            refresh();
        } catch (RuntimeException ignored) {
            // A malformed presentation must not interrupt playback.
        }
    }

    private static String clean(String raw) {
        if (raw == null) return "";
        String s = raw.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ').trim();
        if (s.length() <= 200) return s;
        return s.substring(0, Character.isHighSurrogate(s.charAt(199)) ? 199 : 200);
    }

    private static String text(JSONArray lines, int index) {
        JSONObject cue = lines.optJSONObject(index);
        return cue == null ? "" : cue.optString("text", "").trim();
    }

    private void refresh() {
        Track track = stopped ? null : service.current();
        boolean playing = track != null && service.isPlaying();
        boolean cloud = track != null && !service.isBluetooth();
        boolean mediaKeys = playing && !cloud && MusicBluetooth.mediaKeys(service);
        int duration = track == null ? 0 : Math.max(0, service.duration());
        int position = track == null ? 0 : Math.max(0, service.position());
        boolean seekable = cloud && service.ready && duration > 0;
        String id = track == null ? "" : clean(track.id);
        String title = track == null ? "" : clean(track.name);
        String artist = track == null ? "" : clean(track.artist);
        String cover = cloud && track.cover != null ? track.cover : "";
        boolean same = id.equals(lastId) && title.equals(lastTitle) && artist.equals(lastArtist);
        String line = "", next = "";
        if (!playing && track != null && same) {
            line = lastLine;
            next = lastNext;
            if (position == 0 && !service.ready) position = lastPosition;
        } else if (playing && cloud && !id.isEmpty()) {
            String path = "/v1/songs/" + track.id + "/presentation";
            JSONObject data = load(path, null).value;
            JSONArray lines = data == null ? null : data.optJSONArray("lines");
            if (lines != null && lines.length() > 0) {
                int lo = 0, hi = lines.length();
                while (lo < hi) {
                    int mid = (lo + hi) >>> 1;
                    JSONObject cue = lines.optJSONObject(mid);
                    if (cue != null && cue.optLong("time", Long.MAX_VALUE) <= position) lo = mid + 1;
                    else hi = mid;
                }
                if (lo > 0) line = text(lines, lo - 1);
                if (!line.isEmpty()) next = text(lines, lo);
                JSONObject upcoming = lines.optJSONObject(lo);
                if (upcoming != null) {
                    long ms = upcoming.optLong("time", -1) - position;
                    if (ms > 0 && ms < 1000) ui.postDelayed(this, Math.max(200L, ms + 10));
                }
            }
        } else if (!cloud) {
            presentation = null;
        }
        if (cloud && cover.isEmpty() && presentation != null && presentation.value != null
                && presentation.path.equals("/v1/songs/" + track.id + "/presentation"))
            cover = presentation.value.optString("cover", "");
        if (same && mediaKeys == lastMediaKeys && cover.equals(lastCover) && playing == lastPlaying && seekable == lastSeekable
                && lastPosition == position && lastDuration == duration
                && line.equals(lastLine) && next.equals(lastNext)) return;
        MusicLink.publish(new Intent("cn.lightroad.home.LYRIC")
                .putExtra("title", title).putExtra("artist", artist).putExtra("playing", playing)
                .putExtra("directBluetooth", mediaKeys)
                .putExtra("position", position).putExtra("duration", duration).putExtra("seekable", seekable)
                .putExtra("cover", cover).putExtra("line", line).putExtra("next", next));
        lastMediaKeys = mediaKeys;
        lastCover = cover;
        lastId = id;
        lastTitle = title;
        lastArtist = artist;
        lastPlaying = playing;
        lastSeekable = seekable;
        lastPosition = position;
        lastDuration = duration;
        lastLine = line;
        lastNext = next;
    }
}
