package io.github.yuntumusic.qq;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;
import static io.github.yuntumusic.qq.MusicAccount.*;

/** One audio service and one request pool. Each online provider owns its session and queue. */
final class MusicSources {
    private static final String LAST_CLOUD = "lastCloudSource";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // A -> B -> A must reject late callbacks from the first A, even for identical song IDs.
    private static volatile long generation;

    static String cloud(Context context) {
        String source = source(context);
        if (!BLUETOOTH.equals(source)) return source;
        return NETEASE.equals(Api.prefs(context).getString(LAST_CLOUD, QQ)) ? NETEASE : QQ;
    }

    static String queueFile(Context context) {
        return NETEASE.equals(cloud(context)) ? "queue-netease.json" : "queue.json";
    }

    /** Service main thread. rc.4 saves its queue as soon as a selection or page changes. */
    static void select(PlaybackService player, String target) {
        if (!QQ.equals(target) && !NETEASE.equals(target) && !BLUETOOTH.equals(target)) return;
        String selected = source(player);
        boolean leaving = player.isBluetooth() && !BLUETOOTH.equals(target);
        if (target.equals(selected) && !leaving) return;
        generation++;
        SharedPreferences prefs = Api.prefs(player);
        String previousCloud = cloud(player);
        if (BLUETOOTH.equals(target)) {
            prefs.edit().putString(LAST_CLOUD, previousCloud).apply();
            player.selectSource(true);
        } else if (leaving) {
            // Both destinations must unregister the Bluetooth controls, clear the
            // old focus flags and close the receiver, even when switching providers.
            prefs.edit().putString(LAST_CLOUD, target).apply();
            player.selectSource(false);
            if (!target.equals(previousCloud) || !BLUETOOTH.equals(selected))
                player.reloadCloudQueue();
        } else {
            // Cancel pending media loads, page fetches, auto-resume and audio focus
            // before letting the next cloud provider restore its own on-disk queue.
            player.stopPlayback();
            prefs.edit().putString("playbackSource", target).putString(LAST_CLOUD, target).apply();
            player.reloadCloudQueue();
        }
    }

    /** A manual play must never reach a leftover Bluetooth controller on an online tab. */
    static void align(PlaybackService player) {
        if (!player.isBluetooth()) return;
        String selected = source(player);
        if (!BLUETOOTH.equals(selected)) select(player, selected);
    }

    static void request(Context context, String method, String path, Api.Callback callback) {
        final Context app = context.getApplicationContext();
        final long ticket = generation;
        final String selected = source(app);
        Api.Callback deliver = (value, error) -> {
            if (ticket == generation && selected.equals(source(app))) callback.done(value, error);
        };
        if (BLUETOOTH.equals(selected)) {
            MAIN.post(() -> deliver.done(null, "请先在设置中选择在线音源"));
        } else if (QQ.equals(selected)) {
            Api.qqRequest(app, method, path, deliver);
        } else {
            Api.POOL.execute(() -> {
                if (ticket != generation && !"/v1/logout".equals(path)) return;
                try {
                    JSONObject data = MusicNetApi.get(app).request(method, path);
                    MAIN.post(() -> deliver.done(data, null));
                } catch (MusicNetApi.Failure failure) {
                    MAIN.post(() -> deliver.done(failure.body, failure.getMessage()));
                } catch (Exception failure) {
                    String message = failure instanceof org.json.JSONException
                            ? "网易云音乐响应格式异常，请稍后重试" : ConnectionFailure.message(failure);
                    MAIN.post(() -> deliver.done(null, message));
                }
            });
        }
    }
}
