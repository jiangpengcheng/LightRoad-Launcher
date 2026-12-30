/*
 * Adapted from jiangpengcheng/yuntu-music's NativeTest at 36b8c5b and 6176b73 (Apache-2.0).
 * Uses a test-only session store and in-process fixtures. No network or audio.
 */
package io.github.yuntumusic.qq;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;

public final class NetApiCheck {
    private NetApiCheck() {}

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("NetEase: " + name);
    }

    // Never use a production account store or the shared MusicNetApi singleton.
    private static final class Isolated extends ContextWrapper {
        private final SharedPreferences store;

        Isolated(Context c) {
            super(c);
            store = c.getSharedPreferences("fixture_163_offline", MODE_PRIVATE);
        }

        @Override public Context getApplicationContext() { return this; }
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            check("native-session".equals(name) && mode == MODE_PRIVATE, "unexpected preferences");
            return store;
        }
    }

    private static JSONObject obj(Object... pairs) throws Exception {
        JSONObject result = new JSONObject();
        for (int i = 0; i < pairs.length; i += 2) result.put((String)pairs[i], pairs[i + 1]);
        return result;
    }

    private static JSONObject song(int id) throws Exception {
        return obj("id", id, "name", "fixture " + id, "dt", 61000,
                "ar", new JSONArray().put(obj("name", "artist")),
                "al", obj("name", "album", "picUrl", "https://example.invalid/cover"));
    }

    private static final class Fixture extends MusicNetTransport {
        int fmCalls, mutations, lists, polls;
        int heartCalls, pages, likeReads, heartCode = 200;
        boolean repeatPage;
        JSONArray likes = new JSONArray().put(1), recommendations = new JSONArray();
        MusicNetApi cancelOnReply, logoutOnHeart;

        Fixture(Context context) { super(context); }

        @Override Reply call(String path, JSONObject data, String mode, String cookie,
                int timeout, boolean mutation) throws Exception {
            check(timeout > 0, "request timeout");
            if (path.equals("/api/login/qrcode/unikey")) {
                check(cookie.isEmpty(), "QR must have no credentials");
                return new Reply(obj("code", 200, "unikey", "test-key"), "");
            }
            if (path.equals("/api/login/qrcode/client/login")) {
                check(cookie.isEmpty() && "test-key".equals(data.getString("key")), "QR polling");
                polls++;
                if (cancelOnReply != null) {
                    cancelOnReply.cancelQr();
                    cancelOnReply = null;
                }
                return new Reply(obj("code", 803), "MUSIC_U=fixture-only; __csrf=offline");
            }
            check(cookie.equals("MUSIC_U=fixture-only; __csrf=offline"), "isolated session");
            if (path.equals("/api/w/nuser/account/get"))
                return new Reply(obj("profile", obj("userId", 31, "nickname", "test")), "");
            if (path.equals("/api/user/playlist")) {
                check("31".equals(data.getString("uid")), "playlist owner");
                pages++;
                if (data.getInt("offset") != 0 && !repeatPage) {
                    check(data.getInt("offset") == 2 && timeout <= 6000, "heart page offset");
                    return new Reply(obj("playlist", new JSONArray()
                            .put(obj("id", 12, "specialType", 5, "userId", 31))), "");
                }
                return new Reply(obj("playlist", new JSONArray()
                        .put(obj("id", 10, "name", "own", "creator", obj("userId", 31)))
                        .put(obj("id", 11, "specialType", 5, "creator", obj("userId", 32))),
                        "more", true), "");
            }
            if (path.equals("/api/v6/playlist/detail")) {
                lists++;
                JSONArray ids = new JSONArray();
                for (int i = 1; i <= 101; i++) ids.put(obj("id", i));
                int owner = data.getInt("id") == 10 ? 31 : 32;
                return new Reply(obj("playlist", obj("creator", obj("userId", owner),
                        "trackIds", ids)), "");
            }
            if (path.equals("/api/v3/song/detail")) {
                JSONArray ids = new JSONArray(data.getString("c")), rows = new JSONArray();
                for (int i = ids.length() - 1; i >= 0; i--)
                    rows.put(song(ids.getJSONObject(i).getInt("id")));
                return new Reply(obj("songs", rows), "");
            }
            if (path.equals("/api/song/like/get")) {
                likeReads++;
                return new Reply(obj("ids", likes), "");
            }
            if (path.equals("/api/playmode/intelligence/list")) {
                heartCalls++;
                check(!mutation && mode.equals("eapi") && timeout <= 6000
                        && data.getString("type").equals("fromPlayOne")
                        && data.getString("songId").equals("3")
                        && data.getString("startMusicId").equals("3")
                        && data.getString("playlistId").equals("12")
                        && data.getInt("count") >= 1 && data.getInt("count") <= 50,
                        "heart seed and playlist");
                if (logoutOnHeart != null) logoutOnHeart.request("POST", "/v1/logout");
                return new Reply(obj("code", heartCode, "data", recommendations), "");
            }
            if (path.equals("/api/playlist/manipulate/tracks") || path.equals("/api/radio/like")) {
                check(mutation, "writes must not be retried");
                mutations++;
                return new Reply(obj("code", 200), "");
            }
            if (path.equals("/api/cloudsearch/pc")) {
                String key;
                switch (data.getInt("type")) {
                    case 1: key = "songs"; break;
                    case 10: key = "albums"; break;
                    case 100: key = "artists"; break;
                    case 1000: key = "playlists"; break;
                    default: throw new AssertionError("Unexpected search method");
                }
                check(data.getString("s").equals("test+1"), "search decoding");
                return new Reply(obj("result", obj(key, new JSONArray().put(song(1)))), "");
            }
            if (path.equals("/api/v1/radio/get")) {
                fmCalls++;
                return new Reply(obj("data", new JSONArray().put(song(1)).put(song(2))), "");
            }
            if (path.equals("/api/song/lyric"))
                return new Reply(obj("lrc", obj("lyric",
                        "[offset:-100]\n[00:02][00:01.2]alpha\n[00:02]beta\n[01:60]invalid")), "");
            if (path.equals("/api/song/enhance/player/url/v1")) {
                check("exhigh".equals(data.getString("level")) && mode.equals("xeapi"), "quality");
                boolean missing = data.getString("ids").equals("[2]");
                return new Reply(obj("data", new JSONArray().put(obj(
                        "code", missing ? 404 : 200, "freeTrialInfo", obj("start", 0, "end", 30),
                        "url", missing ? JSONObject.NULL : "https://example.invalid/test",
                        "type", "mp3", "br", 128000, "level", "standard"))), "");
            }
            throw new AssertionError("Unexpected NetEase request");
        }
    }

    private static String newLogin(MusicNetApi api) throws Exception {
        JSONObject qr = api.request("POST", "/v1/login/qr");
        check(qr.getString("image").startsWith("data:image/png;base64,iVBOR"),
                "local QR rendering");
        return "/v1/login/qr/check?id=" + qr.getString("id");
    }

    private static void heartError(MusicNetApi api, int expected, String tag) throws Exception {
        try {
            api.request("GET", "/v1/heart");
            throw new AssertionError("Heart request succeeded, expected " + expected);
        } catch (MusicNetApi.Failure e) {
            check(e.code == expected && (tag == null || tag.equals(e.body.optString("code"))),
                    "heart error " + expected);
        }
    }

    private static void checkHeart(MusicNetApi api, Fixture fake) throws Exception {
        int pages = fake.pages, likes = fake.likeReads, fm = fake.fmCalls;
        fake.repeatPage = true;
        heartError(api, 404, "NO_HEART_PLAYLIST");
        check(fake.pages == pages + 2 && fake.heartCalls == 0, "reject foreign or repeated page");
        fake.repeatPage = false;
        fake.likes = new JSONArray().put(0).put("invalid").put(3);
        fake.recommendations.put(obj("id", 1, "name", "gone", "songInfo", JSONObject.NULL))
                .put(obj("songInfo", song(-1))).put(obj("songInfo", song(7)))
                .put(song(3)).put(obj("songInfo", song(3))).put(song(7));
        JSONObject result = api.request("GET", "/v1/heart?limit=2");
        JSONArray rows = result.getJSONArray("items");
        check(result.getInt("requested") == 2 && !result.getBoolean("partial") && rows.length() == 4,
                "preserve entire batch past target count");
        int[] ids = {7, 3, 3, 7};
        for (int i = 0; i < ids.length; i++) {
            JSONObject item = rows.getJSONObject(i);
            check(item.getInt("id") == ids[i] && item.getBoolean("liked") == (ids[i] == 3)
                    && "artist".equals(item.getString("artist")), "heart order, duplicates and likes");
        }
        JSONObject second = api.request("GET", "/v1/heart?limit=99");
        check(second.getInt("requested") == 50 && second.getBoolean("partial")
                && second.getJSONArray("items").toString().equals(rows.toString())
                && fake.heartCalls == 2 && fake.pages == pages + 4 && fake.likeReads == likes + 1,
                "repeat batch intact with cached playlist and likes");
        fake.recommendations = new JSONArray();
        check(api.request("GET", "/v1/heart").getJSONArray("items").length() == 0, "empty heart");
        fake.heartCode = 503;
        heartError(api, 503, null);
        fake.heartCode = 301;
        heartError(api, 301, "LOGIN_REQUIRED");
        fake.heartCode = 200;
        fake.likes = new JSONArray();
        api.request("POST", "/v1/songs/3/like?value=false");
        heartError(api, 400, "NO_LIKED_SONGS");
        check(fake.heartCalls == 5 && fake.fmCalls == fm && fake.likeReads == likes + 2,
                "no fallback or additional recommendations");
        fake.likes.put(3);
        api.request("POST", "/v1/songs/3/like?value=true");
    }

    public static void run(Context context) throws Exception {
        Isolated c = new Isolated(context);
        check(c.store.edit().clear().commit(), "start clean");
        try {
            // The production APK contains a shrunk provider. Exercise the same paths
            // and public test vectors as upstream on the device's actual runtime.
            check("58e2fccefa7e3061367f1d57a4e7455a".equals(MusicNetCrypto.hex(
                    MusicNetCrypto.gcm(new byte[16], new byte[12], new byte[0]))), "BC GCM");
            JSONObject pack = MusicNetCrypto.xeapi("/api/test", obj("ids", "[123]", "level", "standard"),
                    obj("version", "test-v1", "sk", "test-sk",
                            "publicKey", "ew4SymwjrFUXgrK2ZMRZ/Swj1tbGNSs9fLoHokZ6lDw="));
            check(pack.has("S") && pack.has("B") && pack.has("R"), "packaged request");
            check(MusicNetCrypto.weapi(obj("id", 123)).has("params"), "web request");
            Fixture fake = new Fixture(c);
            MusicNetApi api = new MusicNetApi(c, fake);
            check(!MusicNetApi.signedIn(c) && !api.request("GET", "/v1/session")
                    .getBoolean("loggedIn"), "logged out");
            try {
                api.request("GET", "/v1/playlists");
                throw new AssertionError("Anonymous playlists");
            } catch (MusicNetApi.Failure error) {
                check(error.code == 401, "login required");
            }
            heartError(api, 401, "LOGIN_REQUIRED");
            String old = newLogin(api), current = newLogin(api);
            check(api.request("GET", old).getInt("status") == 800 && fake.polls == 0,
                    "refreshed QR invalidates old id");
            fake.cancelOnReply = api;
            check(api.request("GET", current).getInt("status") == 800 && !MusicNetApi.signedIn(c),
                    "late QR response cannot sign in");
            String fresh = newLogin(api);
            check(api.request("GET", fresh).getInt("status") == 803 && MusicNetApi.signedIn(c),
                    "QR login");
            api.cancelQr();
            check(api.request("GET", "/v1/session").getJSONObject("profile").getInt("id") == 31,
                    "completed session survives QR dismissal");

            JSONObject own = api.request("GET", "/v1/playlists?editable=true&offset=0");
            check(own.getJSONArray("items").length() == 1 && own.getInt("nextOffset") == 2,
                    "editable playlists");
            JSONObject first = api.request("GET", "/v1/playlists/10/tracks?offset=0");
            JSONObject last = api.request("GET", "/v1/playlists/10/tracks?offset=100");
            check(first.getJSONArray("items").length() == 100 && first.getBoolean("more")
                    && first.getJSONArray("items").getJSONObject(0).getInt("id") == 1
                    && !last.getBoolean("more") && last.getInt("nextOffset") == 101
                    && last.getJSONArray("items").getJSONObject(0).getInt("id") == 101
                    && fake.lists == 1, "playlist order, paging and cache");
            try {
                api.request("POST", "/v1/playlists/11/tracks?songId=1");
                throw new AssertionError("Non-owned playlist update");
            } catch (IOException rejected) {
                check(fake.mutations == 0, "reject writes to another user's playlist");
            }
            check(api.request("POST", "/v1/playlists/10/tracks?songId=1").getBoolean("ok")
                    && fake.mutations == 1, "save to playlist");
            check(api.request("GET", "/v1/songs/1/like").getBoolean("liked")
                    && !api.request("POST", "/v1/songs/1/like?value=false").getBoolean("liked")
                    && fake.mutations == 2, "likes");

            for (String type : new String[]{"song", "artist", "album", "playlist"}) {
                JSONObject page = api.request("GET", "/v1/search?q=test%2B1&type=" + type);
                JSONObject row = page.getJSONArray("items").getJSONObject(0);
                check(page.getString("type").equals(type) && row.getString("name").equals("fixture 1"),
                        "search " + type);
                if (type.equals("song")) {
                    check(row.getString("artist").equals("artist") && row.getInt("duration") == 61000,
                            "track schema");
                }
            }
            JSONObject fm = api.request("GET", "/v1/fm?limit=10");
            check(fm.getBoolean("partial") && fm.getJSONArray("items").length() == 2
                    && fake.fmCalls == 3, "bounded duplicate FM");
            checkHeart(api, fake);
            JSONArray lines = api.request("GET", "/v1/songs/1/presentation").getJSONArray("lines");
            check(lines.length() == 2 && lines.getJSONObject(0).getLong("time") == 1100
                    && lines.getJSONObject(1).getString("text").equals("alpha / beta"), "LRC");
            JSONObject source = api.request("GET", "/v1/songs/1/url?quality=exhigh");
            check(source.getString("url").equals("https://example.invalid/test")
                    && source.getBoolean("trial") && source.getString("quality").equals("standard"),
                    "server quality and trial");
            try {
                api.request("GET", "/v1/songs/2/url?quality=exhigh");
                throw new AssertionError("Absent source");
            } catch (MusicNetApi.Failure error) {
                check(error.code == 403 && "NO_PLAYABLE_SOURCE".equals(error.body.getString("code")),
                        "unavailable track");
            }

            String pending = newLogin(api);
            fake.logoutOnHeart = api;
            heartError(api, 409, null);
            check(!MusicNetApi.signedIn(c) && api.request("GET", pending).getInt("status") == 800,
                    "logout revokes pending login");
            heartError(api, 401, "LOGIN_REQUIRED");
        } finally {
            check(c.store.edit().clear().commit(), "clean up fixture");
        }
    }
}
