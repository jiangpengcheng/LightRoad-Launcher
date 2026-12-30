package io.github.yuntumusic.qq;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.LocalActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;
import org.json.JSONArray;
import org.json.JSONObject;
import static io.github.yuntumusic.qq.PlayButtonCheck.*;

/** Both tabs and the real player, backed entirely by local metadata. */
@SuppressWarnings("deprecation")
public final class HeartPageCheck {
    private static final String COOKIE = "MUSIC_U=fixture-heart";
    private static final String[] NAMES = {"沿海公路", "灯塔来信", "晚风经过", "沿海公路", "远山的颜色",
            "日出之前", "北岸车站", "橘色海岸", "飞往山谷", "最后一班车"};
    private static final String[] ARTISTS = {"南岸乐队", "林屿", "白沙", "南岸乐队", "蓝鲸乐团"};
    private int batches, fm;
    private String audio;
    private volatile String unexpected;
    private final Instrumentation ins;
    private final boolean net, frames;

    private HeartPageCheck(Instrumentation ins, boolean net, boolean frames) {
        this.ins = ins;
        this.net = net;
        this.frames = frames;
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError("HeartPageCheck: " + reason);
    }

    private JSONArray songs(boolean radio) throws Exception {
        if (radio) fm++; else batches++;
        JSONArray items = new JSONArray();
        for (int i = 0; i < NAMES.length; i++) {
            int n = radio ? NAMES.length - i - 1 : i;
            int id = 10001 + (radio ? 20 + n : n == 3 ? 0 : n);
            JSONObject song = new JSONObject().put("id", id).put("name", NAMES[n]).put("dt", 120000)
                    .put("ar", new JSONArray().put(new JSONObject().put("name", ARTISTS[n % 5])))
                    .put("artist", ARTISTS[n % 5]).put("duration", 120000).put("liked", id == 10001);
            items.put(net && !radio ? new JSONObject().put("songInfo", song) : song);
        }
        return items;
    }

    private final class Net extends MusicNetTransport {
        Net(Context c) { super(c); }
        @Override Reply call(String uri, JSONObject data, String mode, String cookie,
                             int timeout, boolean mutation) throws Exception {
            check(!mutation && COOKIE.equals(cookie), "fixture session");
            JSONObject body = new JSONObject().put("code", 200);
            if (uri.equals("/api/w/nuser/account/get")) body.put("profile", new JSONObject().put("userId", 31));
            else if (uri.equals("/api/user/playlist")) body.put("playlist", new JSONArray().put(
                    new JSONObject().put("id", 77).put("specialType", 5).put("userId", 31)));
            else if (uri.equals("/api/song/like/get")) body.put("ids", new JSONArray().put(10001));
            else if (uri.equals("/api/playmode/intelligence/list")) body.put("data", songs(false));
            else if (uri.equals("/api/v1/radio/get")) body.put("data", songs(true));
            else if (uri.equals("/api/song/enhance/player/url/v1"))
                body.put("data", new JSONArray().put(new JSONObject().put("url", audio)
                        .put("type", "wav").put("br", 256000).put("level", "standard")));
            else if (uri.equals("/api/song/lyric")) body.put("nolyric", true);
            else if (uri.equals("/api/v3/song/detail")) body.put("songs", new JSONArray());
            else throw new IOException(unexpected = uri);
            return new Reply(body, "");
        }
    }

    private final class Qq extends NativeApi {
        Qq(Context c) { super(c, null); }
        @Override JSONObject request(String method, String path) throws Exception {
            check("GET".equals(method), "unexpected mutation");
            if (path.equals("/v1/radar?offset=" + (batches == 1 ? 2 : 1) + "&limit=10"))
                return new JSONObject().put("items", songs(false)).put("nextOffset", batches + 1);
            if (path.equals("/v1/fm?limit=10")) return new JSONObject().put("items", songs(true));
            if (path.endsWith("/like")) return new JSONObject().put("liked", path.contains("10001"));
            if (path.endsWith("/presentation")) return new JSONObject().put("lines", new JSONArray());
            if (path.contains("/url?quality=")) return new JSONObject().put("url", audio)
                    .put("format", "wav").put("quality", "standard");
            throw new IOException(unexpected = path);
        }
    }

    private void capture(Activity home, String name) throws Exception {
        if (!frames) return;
        SystemClock.sleep(350);
        Bitmap image = ui(ins, () -> {
            View root = home.getWindow().getDecorView();
            Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
            root.draw(new android.graphics.Canvas(b));
            return b;
        });
        try (FileOutputStream out = ins.getTargetContext().openFileOutput(name + ".png", 0)) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally { image.recycle(); }
    }

    private void drain() throws Exception {
        ThreadPoolExecutor pool = (ThreadPoolExecutor)Api.POOL;
        await("fixture requests", () -> pool.getActiveCount() == 0 && pool.getQueue().isEmpty());
        ins.waitForIdleSync();
    }

    private void browse(Activity home) throws Exception {
        String label = net ? "心动播放" : "雷达模式";
        final Object pages = read(home, "pages");
        await("binding", () -> ui(ins, () -> {
            Object screen = read(pages, "current");
            if (screen == null || read(pages, "motion") != null) return false;
            MainActivity m = (MainActivity)((LocalActivityManager)read(screen, "child")).getCurrentActivity();
            return m != null && m.service != null;
        }));
        MainActivity m = ui(ins, () -> (MainActivity)((LocalActivityManager)
                read(read(pages, "current"), "child")).getCurrentActivity());
        TextView[] tabs = (TextView[])read(m.musicPage, "tabs");
        ui(ins, () -> {
            check(label.contentEquals(tabs[3].getText()) && tabs[3].performClick(), "open " + label);
            return null;
        });
        for (int i = 0; i < 2; i++) {
            int count = i + 1;
            await("batch " + count, () -> ui(ins, () -> {
                Object state = read(m.musicPage, "recommendations");
                return state != null && batches == count && ((ListView)read(state, "rows")).getChildCount() > 3;
            }));
            ui(ins, () -> {
                Object state = read(m.musicPage, "recommendations");
                ListView rows = (ListView)read(state, "rows");
                check(rows.getCount() == 10 && m.service.current() == null, "browse started playback");
                if (count == 1) ((Button)read(state, "more")).performClick();
                else check(rows.performItemClick(rows.getChildAt(3), 3, 3), "select duplicated item");
                return null;
            });
        }
        await("local audio started", () -> ui(ins, () -> m.service.isPlaying() && m.service.position() > 450));
        drain();
        ui(ins, () -> {
            check(m.service.index == 3 && "10001".equals(m.service.current().id), "wrong index");
            ListView rows = (ListView)read(read(m.musicPage, "recommendations"), "rows");
            check(rows.getChildAt(3).isActivated() && !rows.getChildAt(0).isActivated(), "duplicate highlight");
            check((label + " · 按推荐顺序续播").contentEquals(m.mode.getContentDescription()), "mode icon");
            check(m.service.pageOffset == (net ? 0 : 3), "offset");
            return null;
        });
        capture(home, net ? "heart" : "radar");
        ui(ins, () -> { m.queueButton.performClick(); return null; });
        ins.waitForIdleSync();
        ui(ins, () -> {
            check((Integer)read(m, "shownQueueIndex") == 3, "wrong highlight");
            check(((ListView)read(m, "queueList")).getCount() == 10, "queue count");
            return null;
        });
        if (net) capture(home, "queue");
        ui(ins, () -> { tabs[2].performClick(); return null; });
        await("FM preview", () -> ui(ins, () -> fm > 0 && m.fmItems.size() == 10));
        ui(ins, () -> {
            check(m.service.index == 3 && MusicHeart.isHeart(m.service), "FM browse replaced heart");
            ((Button)((android.view.ViewGroup)m.content.getChildAt(1)).getChildAt(0)).performClick();
            check(!MusicHeart.isHeart(m.service) && m.service.fm, "FM play all");
            tabs[3].performClick();
            return null;
        });
        await("back to recommendations", () -> ui(ins, () ->
                ((Button)read(read(m.musicPage, "recommendations"), "all")).isEnabled()));
        ui(ins, () -> {
            check(m.service.fm && !MusicHeart.isHeart(m.service), "heart browse replaced FM");
            ((Button)read(read(m.musicPage, "recommendations"), "all")).performClick();
            check(m.service.index == 0 && MusicHeart.isHeart(m.service), "heart play all");
            return null;
        });
        drain();
        check(unexpected == null, "unexpected route " + unexpected);
    }

    public static void run(Instrumentation ins, boolean net, boolean frames) throws Exception {
        HeartPageCheck test = new HeartPageCheck(ins, net, frames);
        Context c = ins.getTargetContext();
        SharedPreferences qq = c.getSharedPreferences("qq-session", 0);
        SharedPreferences n = c.getSharedPreferences("native-session", 0);
        check(("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                && !running(c) && !qq.contains("credential") && !n.contains("cookie")
                && !c.getFileStreamPath("queue.json").exists() && !c.getFileStreamPath("queue-netease.json").exists(),
                "empty emulator required");
        SharedPreferences prefs = Api.prefs(c), road = c.getSharedPreferences("road", 0);
        Map<String, ?> saved = prefs.getAll(), before = road.getAll(), prior = n.getAll();
        Class<?> type = net ? MusicNetApi.class : NativeApi.class;
        Field client = field(type, "instance");
        check(client.get(null) == null, "fresh process");
        Activity home = null;
        String file = net ? "queue-netease.json" : "queue.json";
        try (NetMediaCheck.WavServer server = new NetMediaCheck.WavServer()) {
            server.start();
            test.audio = server.url();
            synchronized (type) { client.set(null, net ? new MusicNetApi(c, test.new Net(c)) : test.new Qq(c)); }
            check((net ? n : qq).edit().putString(net ? "cookie" : "credential", COOKIE).commit()
                    && prefs.edit().putBoolean("autoPlay", false).putInt("fmCount", 10)
                        .putString("playbackSource", net ? "netease" : "cloud").commit()
                    && road.edit().putBoolean("unified", true).remove("音乐").putInt("theme", net ? 0 : 1).commit(), "setup");
            home = ins.startActivitySync(new Intent("cn.lightroad.home.MUSIC")
                    .setClassName(c, "cn.lightroad.home.Home").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            test.browse(home);
        } finally {
            if (home != null) ins.runOnMainSync(home::finish);
            c.stopService(new Intent(c, PlaybackService.class));
            try {
                await("shutdown", () -> !running(c));
                test.drain();
            } finally {
                if (c.getFileStreamPath(file).exists()) c.deleteFile(file);
                if (net) restore(n, prior, "cookie", "device");
                else qq.edit().remove("credential").commit();
                restore(prefs, saved, "autoPlay", "fmCount", "playbackSource");
                restore(road, before, "unified", "音乐", "theme");
                synchronized (type) { client.set(null, null); }
            }
        }
    }
}
