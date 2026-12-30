package io.github.yuntumusic.qq;

import android.content.Context;
import org.json.JSONObject;

/** Recommendation batches use the same service, account and count as the other lists. */
final class MusicRadio {
    private MusicRadio() {}

    static String label(Context context) {
        return MusicAccount.QQ.equals(MusicAccount.source(context)) ? "雷达模式" : "心动播放";
    }

    static void request(Context context, int offset, Api.Callback callback) {
        Context app = context.getApplicationContext();
        if (MusicAccount.QQ.equals(MusicAccount.source(app))) {
            MusicQqHeart.request(app, offset, callback);
        } else {
            Api.request(app, "GET", "/v1/heart?limit=" + Api.fmCount(app), callback);
        }
    }

    static int next(JSONObject batch) {
        return Math.max(0, batch.optInt("nextOffset", 0));
    }
}
