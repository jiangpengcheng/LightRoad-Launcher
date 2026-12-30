package io.github.yuntumusic.qq;

import android.content.Context;
import android.os.SystemClock;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import org.json.JSONArray;
import org.json.JSONObject;

/** Exercise the merged QQ dispatcher with a private fixture session and no transport. */
public final class QqHeartCheck {
    private static void check(boolean ok, String problem) {
        if (!ok) throw new AssertionError("QqHeartCheck: " + problem);
    }

    private static JSONObject row(String id, String title) throws Exception {
        return new JSONObject().put("Track", new JSONObject().put("mid", id).put("name", title)
                .put("interval", 73).put("singer", new JSONArray().put(new JSONObject().put("name", "fixture"))));
    }

    private static final class Mock extends NativeApi {
        int calls, last, failPage = -1;
        boolean empty;

        Mock(Context context) { super(context, null); }

        @Override JSONObject radarPage(Session session, JSONObject params) throws Exception {
            check(params.getInt("ReqType") == 0 && params.getJSONArray("EntranceSongs").length() == 0
                    && params.getJSONArray("FavSongs").length() == 0, "request shape");
            calls++;
            last = params.getInt("Page");
            if (last == failPage) throw new IOException("fixture");
            JSONArray rows = new JSONArray();
            if (!empty) {
                if (last == 1) rows.put(row("a", "种子"));
                if (last == 2) rows.put(new JSONObject()).put(row("bad/id", "invalid"))
                        .put(row("b", "推荐")).put(row("a", "种子"));
                if (last == 3) rows.put(row("c", "下一批").put("IsFav", 1));
            }
            return new JSONObject().put("VecSongs", rows).put("HasMore", last == 1 ? 1 : last < 3);
        }
    }

    private static JSONObject load(Mock api, int page, int limit, boolean signedIn) throws Exception {
        Method dispatch = NativeApi.class.getDeclaredMethod("dispatch", NativeApi.Session.class,
                String.class, String.class);
        dispatch.setAccessible(true);
        JSONObject profile = new JSONObject();
        if (signedIn) profile.put("musickey", "offline-fixture");
        try {
            return (JSONObject)dispatch.invoke(api, new NativeApi.Session(profile, 0), "GET",
                    "/v1/radar?offset=" + page + "&limit=" + limit);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception) throw (Exception)e.getCause();
            throw e;
        }
    }

    private static void set(Mock api, String name, Object value) throws Exception {
        Field f = NativeApi.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(api, value);
    }

    public static void run(Context context) throws Exception {
        Mock api = new Mock(context);
        try {
            load(api, 1, 10, false);
            throw new AssertionError("anonymous Radar");
        } catch (NativeApi.Failure expected) {
            check(expected.getMessage().contains("登录") && api.calls == 0, "login guard");
        }
        set(api, "liked", Collections.singleton("a"));
        set(api, "likedAt", SystemClock.elapsedRealtime());
        JSONObject first = load(api, 1, 2, true);
        JSONArray items = first.getJSONArray("items");
        check(items.length() == 3 && "a".equals(items.getJSONObject(0).getString("id"))
                && "b".equals(items.getJSONObject(1).getString("id"))
                && "a".equals(items.getJSONObject(2).getString("id")), "order and duplicates");
        check(items.getJSONObject(0).getBoolean("liked") && !items.getJSONObject(1).getBoolean("liked")
                && items.getJSONObject(2).getBoolean("liked"), "cache");
        check(items.getJSONObject(0).getInt("duration") == 73000
                && "fixture".equals(items.getJSONObject(0).getString("artist")), "track adapter");
        check(first.getBoolean("more") && !first.getBoolean("partial") && first.getInt("requested") == 2
                && first.getInt("nextOffset") == 3 && api.calls == 2, "page boundaries");
        set(api, "likedAt", SystemClock.elapsedRealtime() - 70000);
        JSONObject next = load(api, first.getInt("nextOffset"), 10, true);
        check(!next.getBoolean("more") && next.getBoolean("partial") && next.getInt("nextOffset") == 1
                && next.getJSONArray("items").getJSONObject(0).getBoolean("liked")
                && api.last == 3 && api.calls == 3, "resume and stale cache");
        api.failPage = 2;
        JSONObject partial = load(api, 1, 10, true);
        check(partial.getBoolean("partial") && partial.getInt("nextOffset") == 2
                && partial.getJSONArray("items").length() == 1, "page retry");
        api.failPage = -1;
        api.empty = true;
        try {
            load(api, 1, 10, true);
            throw new AssertionError("empty radar");
        } catch (NativeApi.Failure expected) {
            check(expected.getMessage().contains("雷达") && api.last == 2, "empty stop");
        }
    }
}
