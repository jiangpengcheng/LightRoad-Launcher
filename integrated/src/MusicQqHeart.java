package io.github.yuntumusic.qq;

import android.content.Context;
import android.net.Uri;
import android.os.SystemClock;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** QQ's Radar stream, with one authenticated worker task for a batch of pages. */
final class MusicQqHeart {
    private static final Pattern MID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    static void request(Context context, int offset, Api.Callback callback) {
        Api.request(context, "GET", "/v1/radar?offset=" + Math.max(1, offset)
                + "&limit=" + Api.fmCount(context), callback);
    }

    private static boolean flag(JSONObject data, String key) {
        return data.optBoolean(key) || data.optInt(key) == 1;
    }

    // Called by NativeApi.dispatch. Page 1 may contain just the seed. Consume the
    // whole last page so the following batch starts exactly at the next QQ page.
    static JSONObject read(NativeApi api, NativeApi.Session session, Uri uri) throws Exception {
        int page = Math.max(1, MusicNetApi.number(uri, "offset", 1));
        if (page > 1000000) page = 1;
        int target = Math.max(1, Math.min(50, MusicNetApi.number(uri, "limit", 20)));
        long deadline = SystemClock.elapsedRealtime() + 15000;
        JSONArray out = new JSONArray();
        boolean more = true;
        int empty = 0;
        for (int calls = 0; more && calls < 8 && out.length() < target; calls++) {
            if (calls > 0 && SystemClock.elapsedRealtime() >= deadline) break;
            JSONObject params = new JSONObject().put("Page", page).put("ReqType", 0)
                    .put("FavSongs", new JSONArray()).put("EntranceSongs", new JSONArray());
            JSONObject data;
            try {
                data = api.radarPage(session, params);
            } catch (NativeApi.Failure e) {
                throw e; // NativeApi handles session refresh and account changes.
            } catch (java.io.IOException offline) {
                if (out.length() == 0) throw offline;
                break; // Retry this page when the batch runs out.
            }
            JSONArray rows = data.optJSONArray("VecSongs");
            if (rows == null || rows.length() > 100)
                throw new NativeApi.Failure(502, "QQ 音乐雷达返回格式异常，请稍后重试", null);
            int before = out.length();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                JSONObject raw = row == null ? null : row.optJSONObject("Track");
                if (raw == null) continue;
                JSONObject song = NativeApi.track(raw);
                if (!MID.matcher(song.optString("id")).matches()) continue;
                boolean liked = flag(row, "IsFav") || flag(row, "IsLiked") || flag(raw, "liked");
                out.put(song.put("liked", liked));
            }
            page++;
            more = data.has("HasMore") ? flag(data, "HasMore") : rows.length() > 0;
            empty = out.length() == before ? empty + 1 : 0;
            if (empty >= 2) break;
        }
        if (out.length() == 0)
            throw new NativeApi.Failure(404, "QQ 音乐暂时没有雷达推荐，请稍后重试", "NO_RADAR_SONGS");
        return new JSONObject().put("items", out).put("requested", target)
                .put("partial", out.length() < target).put("more", more)
                .put("nextOffset", more ? page : 1);
    }

    // Only consult the player's existing 60-second cache. Never fetch a full
    // library or make per-track requests just to decorate the recommendation list.
    static void mark(JSONObject batch, Object lock, Set<?> liked, long loadedAt) throws JSONException {
        if (liked == null || SystemClock.elapsedRealtime() - loadedAt >= 60000) return;
        JSONArray items = batch.getJSONArray("items");
        synchronized (lock) {
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                item.put("liked", liked.contains(item.getString("id")));
            }
        }
    }
}
