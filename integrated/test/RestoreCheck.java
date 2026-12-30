package io.github.yuntumusic.qq;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Instrumentation;
import android.app.LocalActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONArray;
import org.json.JSONObject;

/** Run each variant in its own instrumentation process. No audio or remote transport. */
@SuppressWarnings("deprecation")
public final class RestoreCheck {
    private static final String TITLE = "fixture-restore-second", ARTIST = "fixture-artist";
    private static final String COVER = "http://127.0.0.1:1/fixture.png";
    private static final String SECOND = "900000000000002", COOKIE = "MUSIC_U=fixture-restore";
    private static final String MUSIC = "cn.lightroad.home.MUSIC";

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("RestoreCheck: " + message);
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static <T> T ui(Instrumentation ins, Callable<T> read) throws Exception {
        FutureTask<T> future = new FutureTask<>(read);
        ins.runOnMainSync(future);
        return future.get();
    }

    private static void await(String step, Callable<Boolean> condition) throws Exception {
        long until = SystemClock.elapsedRealtime() + 15000;
        while (!condition.call()) {
            check(SystemClock.elapsedRealtime() < until, "timeout waiting for " + step);
            Thread.sleep(80);
        }
    }

    private static final class Mock extends MusicNetTransport {
        final AtomicInteger urls = new AtomicInteger(), fm = new AtomicInteger();
        volatile String ids, unexpected;

        Mock(Context context) { super(context); }

        @Override Reply call(String uri, JSONObject data, String mode, String cookie,
                int timeout, boolean mutation) throws Exception {
            JSONObject body = new JSONObject().put("code", 200);
            if (mutation || !COOKIE.equals(cookie)) {
                unexpected = "mutation or wrong session";
                throw new IOException(unexpected);
            }
            if ("/api/song/enhance/player/url/v1".equals(uri)) {
                ids = data.optString("ids");
                urls.incrementAndGet();
                // An empty result fails the request. A song with a missing URL would
                // deliberately trigger rc.4's skip-unavailable logic and another song.
                body.put("data", new JSONArray());
            } else if ("/api/v1/radio/get".equals(uri)) {
                fm.incrementAndGet();
                throw new IOException("Unexpected FM request");
            } else if ("/api/song/lyric".equals(uri)) {
                body.put("nolyric", true);
            } else if ("/api/v3/song/detail".equals(uri)) {
                body.put("songs", new JSONArray());
            } else if ("/api/w/nuser/account/get".equals(uri)) {
                body.put("profile", new JSONObject().put("userId", 90000001).put("nickname", "fixture"));
            } else if ("/api/song/like/get".equals(uri)) {
                body.put("ids", new JSONArray());
            } else {
                unexpected = uri;
                throw new IOException("Unexpected route");
            }
            return new Reply(body, "");
        }
    }

    private static void seed(Context context, String file, boolean auto) throws Exception {
        JSONArray items = new JSONArray();
        for (int i = 0; i < 2; i++) {
            String id = auto ? (i == 0 ? "900000000000001" : SECOND) : "fixture.qq." + i;
            items.put(new JSONObject().put("id", id).put("name", i == 0 ? "fixture-first" : TITLE)
                    .put("artist", i == 0 ? "fixture-first-artist" : ARTIST).put("duration", 180000)
                    .put("cover", auto || i == 0 ? "" : COVER));
        }
        JSONObject queue = new JSONObject().put("items", items).put("index", 1).put("fm", false)
                .put("pagePath", "").put("pageOffset", 0).put("pageMore", false);
        try (FileOutputStream out = context.openFileOutput(file, Context.MODE_PRIVATE)) {
            out.write(queue.toString().getBytes("UTF-8"));
        }
    }

    private static boolean running(Context context) {
        ActivityManager manager = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        ComponentName target = new ComponentName(context, PlaybackService.class);
        for (ActivityManager.RunningServiceInfo info : manager.getRunningServices(128))
            if (target.equals(info.service)) return true;
        return false;
    }

    private static Intent home(Context context, String action) {
        return new Intent(action).setClassName(context, "cn.lightroad.home.Home")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private static void reopen(Instrumentation ins, Activity home, Mock fake) throws Exception {
        Object pages = ui(ins, () -> field(home.getClass(), "pages").get(home));
        Field current = field(pages.getClass(), "current");
        for (int n = 0; n < 2; n++) {
            ins.runOnMainSync(() -> ins.callActivityOnNewIntent(home, home(home, MUSIC)));
            await("bound music page", () -> ui(ins, () -> {
                Object screen = current.get(pages);
                if (screen == null) return false;
                LocalActivityManager child = (LocalActivityManager)field(screen.getClass(), "child").get(screen);
                MainActivity page = (MainActivity)child.getCurrentActivity();
                PlaybackService player = page == null ? null : page.service;
                if (player == null) return false;
                check(player.current() != null && TITLE.equals(player.current().name), "wrong bound queue");
                check(!player.wantsPlay && !player.isPlaying() && player.player == null, "unexpected playback");
                return true;
            }));
            ins.waitForIdleSync();
            ins.runOnMainSync(() -> ins.callActivityOnNewIntent(home, home(home, Intent.ACTION_MAIN)));
            await("music page released", () -> ui(ins, () -> current.get(pages) == null) && !running(home));
            // Let all metadata callbacks finish while the offline clients are installed.
            ThreadPoolExecutor pool = (ThreadPoolExecutor)Api.POOL;
            await("metadata requests", () -> pool.getActiveCount() == 0 && pool.getQueue().isEmpty());
            ins.waitForIdleSync();
            if (fake != null) check(fake.urls.get() == 1 && fake.fm.get() == 0, "repeated auto-play");
        }
    }

    public static void run(Instrumentation ins, boolean auto) throws Exception {
        Context c = ins.getTargetContext();
        SharedPreferences session = c.getSharedPreferences("native-session", 0);
        check(("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                && "cn.lightroad.home".equals(c.getPackageName()) && !running(c)
                && !c.getSharedPreferences("qq-session", 0).contains("credential")
                && !session.contains("cookie") && !c.getFileStreamPath("queue.json").exists()
                && !c.getFileStreamPath("queue-netease.json").exists(), "requires an empty emulator");
        SharedPreferences prefs = Api.prefs(c), road = c.getSharedPreferences("road", 0);
        String source = prefs.getString("playbackSource", null), device = session.getString("device", null);
        boolean hadAuto = prefs.contains("autoPlay"), oldAuto = prefs.getBoolean("autoPlay", false);
        boolean migrated = road.contains("unified"), unified = road.getBoolean("unified", false);
        String role = road.getString("音乐", null);
        String file = auto ? "queue-netease.json" : "queue.json";
        Field frame = field(Class.forName("cn.lightroad.home.MusicLink"), "frame");
        Field qq = field(NativeApi.class, "instance"), net = field(MusicNetApi.class, "instance");
        AtomicLong requests = (AtomicLong)field(Api.class, "REQUEST_IDS").get(null);
        check(ui(ins, () -> frame.get(null) == null) && requests.get() == 0
                && qq.get(null) == null && net.get(null) == null, "fresh process required");
        Activity activity = null;
        try {
            // Music page binding can request metadata. Fixture QQ IDs fail local validation,
            // and this test client has no transport even if validation changes.
            Constructor<?> ctor = NativeApi.class.getDeclaredConstructor(Context.class,
                    Class.forName("io.github.yuntumusic.qq.QQTransport"));
            ctor.setAccessible(true);
            synchronized (NativeApi.class) { qq.set(null, ctor.newInstance(c, null)); }
            Mock fake = auto ? new Mock(c) : null;
            if (auto) {
                check(session.edit().putString("cookie", COOKIE).commit(), "fixture login");
                synchronized (MusicNetApi.class) { net.set(null, new MusicNetApi(c, fake)); }
            }
            check(road.edit().putBoolean("unified", true).remove("音乐").commit()
                    && prefs.edit().putBoolean("autoPlay", auto)
                    .putString("playbackSource", auto ? "netease" : "cloud").commit(), "select source");
            seed(c, file, auto);
            activity = ins.startActivitySync(home(c, Intent.ACTION_MAIN));
            if (auto) {
                await("auto-play URL", () -> fake.urls.get() > 0);
                check(("[" + SECOND + "]").equals(fake.ids), "wrong auto-play item");
                await("failed playback service release", () -> !running(c));
            } else {
                await("paused Home frame", () -> ui(ins, () -> {
                    Intent data = (Intent)frame.get(null);
                    return data != null && TITLE.equals(data.getStringExtra("title"))
                            && ARTIST.equals(data.getStringExtra("artist"))
                            && COVER.equals(data.getStringExtra("cover"))
                            && data.getIntExtra("position", 0) == 0
                            && !data.getBooleanExtra("playing", true);
                }));
                ins.waitForIdleSync();
                check(requests.get() == 0 && !running(c), "passive restore started requests or service");
            }
            reopen(ins, activity, fake);
            if (auto) check(fake.unexpected == null && fake.urls.get() == 1 && fake.fm.get() == 0
                    && requests.get() == 0, "unexpected requests: " + fake.unexpected);
        } finally {
            if (activity != null) ins.runOnMainSync(activity::finish);
            c.stopService(new Intent(c, PlaybackService.class));
            ins.waitForIdleSync();
            synchronized (MusicNetApi.class) { net.set(null, null); }
            synchronized (NativeApi.class) { qq.set(null, null); }
            boolean clean = !c.getFileStreamPath(file).exists() || c.deleteFile(file);
            SharedPreferences.Editor restore = prefs.edit().putString("playbackSource", source);
            if (hadAuto) restore.putBoolean("autoPlay", oldAuto);
            else restore.remove("autoPlay");
            SharedPreferences.Editor launcher = road.edit().putString("音乐", role);
            if (migrated) launcher.putBoolean("unified", unified);
            else launcher.remove("unified");
            if (auto) clean &= session.edit().remove("cookie").putString("device", device).commit();
            clean &= restore.commit();
            clean &= launcher.commit();
            check(clean, "restore fixtures and preferences");
        }
    }
}
