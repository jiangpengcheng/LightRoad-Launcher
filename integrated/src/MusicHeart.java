package io.github.yuntumusic.qq;

import android.content.Intent;
import java.util.ArrayList;
import org.json.JSONException;
import org.json.JSONObject;

/** Recommendation queues share the existing player, queue file and playback generation. */
final class MusicHeart implements Api.Callback {
    // rc.4 persists this field with every queue. Ordinary FM always has an empty path.
    static final String PATH = "/v1/heart";
    private final PlaybackService player;
    private final int ticket;

    static boolean isHeart(PlaybackService p) {
        return p != null && p.fm && PATH.equals(p.pagePath) && !p.isBluetooth();
    }

    static int currentIndex(PlaybackService p) {
        return p == null || p.isBluetooth() || p.index < 0 || p.index >= p.queue.size() ? -1 : p.index;
    }

    static boolean loading(PlaybackService p) {
        return p.heartTicket != 0 && p.heartTicket == p.generation && isHeart(p);
    }

    static String radioStatus(PlaybackService p) {
        if (!isHeart(p)) return "私人 FM";
        return MusicRadio.label(p) + (loading(p) ? " · 正在续载…" : "");
    }

    /** A play command during a request should resume its intent, not reload the old tail. */
    static boolean resumePending(PlaybackService p) {
        if (!loading(p)) return false;
        p.state = "正在获取下一组" + MusicRadio.label(p);
        p.changed();
        return true;
    }

    static boolean next(PlaybackService p, boolean manual) {
        if (!isHeart(p)) return false;
        if (loading(p)) {
            if (manual && !p.wantsPlay) p.play();
            return true;
        }
        if (manual) p.resetUnavailable();
        if (p.index + 1 < p.queue.size()) {
            p.index++;
            p.load();
        } else {
            request(p);
        }
        return true;
    }

    /** Try later items and at most one extra batch. Never replay the history on failure. */
    static boolean skipUnavailable(PlaybackService p) {
        if (!isHeart(p)) return false;
        if (!p.wantsPlay || p.queue.isEmpty() || loading(p)) return true;
        for (int i = p.index + 1; i < p.queue.size(); i++) {
            if (!p.unavailableTracks.contains(p.queue.get(i).id)) {
                p.index = i;
                p.load();
                return true;
            }
        }
        if (p.skippedFmBatches == 0) {
            p.skippedFmBatches = 1;
            request(p);
        } else {
            p.failed("当前推荐没有可用音源，已停止播放");
        }
        return true;
    }

    private MusicHeart(PlaybackService p) {
        player = p;
        ticket = ++p.generation;
        p.heartTicket = ticket;
    }

    private static void request(PlaybackService p) {
        MusicHeart pending = new MusicHeart(p);
        p.pendingUnavailable = false;
        p.releasePlayer();
        p.playing = false;
        p.wantsPlay = true;
        // Next can be the first command after a passive restore at the queue tail.
        // Retain the request if a bound music page is swiped away before it completes.
        if (p.stopped) {
            p.stopped = false;
            p.startService(new Intent(p, PlaybackService.class));
        }
        resumePending(p);
        MusicRadio.request(p, Math.max(0, p.pageOffset), pending);
    }

    @Override public void done(JSONObject result, String error) {
        // Stop, source changes, manual selection and service destruction advance generation.
        PlaybackService p = player;
        if (ticket != p.generation || !loading(p)) return;
        p.heartTicket = 0;
        if (error != null) {
            p.failed(error);
            return;
        }
        ArrayList<Track> more;
        try {
            more = Track.parse(result.getJSONArray("items"));
        } catch (JSONException | RuntimeException invalid) {
            p.failed(MusicRadio.label(p) + "响应异常");
            return;
        }
        if (more.isEmpty()) {
            p.failed(MusicRadio.label(p) + "暂无歌曲");
            return;
        }
        // Keep duplicates and the complete incoming batch, even after skipping unavailable songs.
        p.index = p.queue.size();
        p.queue.addAll(more);
        p.pageOffset = MusicRadio.next(result);
        p.queueRevision++;
        int trim = Math.min(p.index, p.queue.size() - 100);
        if (trim > 0) {
            p.queue.subList(0, trim).clear();
            p.index -= trim;
        }
        // The player's existing continuation also retains pause and transient audio focus loss.
        p.loadContinuation();
    }
}
