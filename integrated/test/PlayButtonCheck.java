package io.github.yuntumusic.qq;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Instrumentation;
import android.app.LocalActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Point;
import android.graphics.RectF;
import android.os.Build;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

/** Click the real Dashboard or embedded player. Each case needs a fresh emulator process. */
@SuppressWarnings("deprecation")
public final class PlayButtonCheck {
    private static final String TRACK = "fixtureQQ001", SONG = "/v1/songs/" + TRACK;
    private static final String SESSION = "fixture-offline-button";

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("PlayButtonCheck: " + message);
    }

    private static final class Mock extends NativeApi {
        final AtomicInteger radar = new AtomicInteger(), urls = new AtomicInteger();
        final CountDownLatch failFirst = new CountDownLatch(1);
        volatile String unexpected;

        Mock(Context context) { super(context, null); }

        @Override JSONObject request(String method, String path) throws Exception {
            if ("GET".equals(method)) {
                if ("/v1/radar?offset=1&limit=30".equals(path)) {
                    if (radar.incrementAndGet() == 1) {
                        if (!failFirst.await(15, TimeUnit.SECONDS)) unexpected = "radar fixture timed out";
                        throw new IOException("offline radar error");
                    }
                    JSONObject track = new JSONObject().put("id", TRACK).put("name", "fixture QQ")
                            .put("artist", "fixture").put("duration", 120000).put("liked", true);
                    return new JSONObject().put("items", new JSONArray().put(track))
                            .put("requested", 30).put("partial", true).put("more", true).put("nextOffset", 2);
                }
                if (path.startsWith(SONG + "/url?quality=")) {
                    urls.incrementAndGet();
                    // End before creating the decoder. Never supply a remote audio address.
                    throw new IOException("offline URL error");
                }
                if ((SONG + "/like").equals(path)) return new JSONObject().put("liked", false);
                if ((SONG + "/presentation").equals(path))
                    return new JSONObject().put("lines", new JSONArray()).put("cover", "");
            }
            unexpected = method + " " + path;
            throw new IOException("Unexpected offline route");
        }
    }

    static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    static Object read(Object owner, String name) throws Exception {
        return field(owner.getClass(), name).get(owner);
    }

    static <T> T ui(Instrumentation ins, Callable<T> task) throws Exception {
        FutureTask<T> result = new FutureTask<>(task);
        ins.runOnMainSync(result);
        return result.get();
    }

    static void await(String step, Callable<Boolean> ready) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 12000;
        while (!ready.call()) {
            check(SystemClock.elapsedRealtime() < deadline, "timeout waiting for " + step);
            Thread.sleep(60);
        }
    }

    static boolean running(Context c) {
        ActivityManager am = (ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
        ComponentName target = new ComponentName(c, PlaybackService.class);
        for (ActivityManager.RunningServiceInfo info : am.getRunningServices(128))
            if (target.equals(info.service)) return true;
        return false;
    }

    // Measure the control after layout so the same input reaches it with or without system bars.
    private static Point center(Activity home, boolean page) throws Exception {
        if (!home.hasWindowFocus()) return null;
        int[] origin = new int[2];
        Object pages = read(home, "pages"), screen = read(pages, "current");
        if (read(pages, "motion") != null) return null;
        if (page) {
            if (screen == null) return null;
            LocalActivityManager child = (LocalActivityManager)read(screen, "child");
            MainActivity music = (MainActivity)child.getCurrentActivity();
            if (music == null || music.service == null || music.play == null) return null;
            View icon = music.play;
            if (!icon.isShown() || icon.getWidth() == 0 || icon.getHeight() == 0) return null;
            icon.getLocationOnScreen(origin);
            return new Point(origin[0] + icon.getWidth() / 2, origin[1] + icon.getHeight() / 2);
        }
        if (screen != null) return null;
        View board = (View)read(home, "board");
        RectF hit = ((RectF[])read(board, "hits"))[11];
        if (hit.isEmpty()) return null;
        float scale = (Float)read(board, "u");
        board.getLocationOnScreen(origin);
        return new Point(origin[0] + Math.round(hit.centerX() * scale),
                origin[1] + Math.round(hit.centerY() * scale));
    }

    private static void tap(Instrumentation ins, Activity home, boolean page) throws Exception {
        await("visible play button", () -> ui(ins, () -> center(home, page) != null));
        Point p = ui(ins, () -> center(home, page));
        check(p != null, "play button moved");
        long start = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, p.x, p.y, 0);
            e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try { ins.sendPointerSync(e); }
            finally { e.recycle(); }
            if (action == MotionEvent.ACTION_DOWN) Thread.sleep(40);
        }
        ins.waitForIdleSync();
    }

    static boolean restore(SharedPreferences store, Map<String, ?> before, String... keys) {
        SharedPreferences.Editor edit = store.edit();
        for (String key : keys) {
            Object value = before.get(key);
            if (value == null) edit.remove(key);
            else if (value instanceof Boolean) edit.putBoolean(key, (Boolean)value);
            else if (value instanceof Integer) edit.putInt(key, (Integer)value);
            else edit.putString(key, (String)value);
        }
        return edit.commit();
    }

    public static void run(Instrumentation ins, boolean page) throws Exception {
        Context c = ins.getTargetContext();
        SharedPreferences session = c.getSharedPreferences("qq-session", 0);
        check(("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                && "cn.lightroad.home".equals(c.getPackageName()) && !running(c)
                && !session.contains("credential") && !c.getSharedPreferences("native-session", 0).contains("cookie")
                && !c.getFileStreamPath("queue.json").exists() && !c.getFileStreamPath("queue-netease.json").exists(),
                "requires an empty test emulator");
        Field client = field(NativeApi.class, "instance");
        Field frame = field(Class.forName("cn.lightroad.home.MusicLink"), "frame");
        check(client.get(null) == null && frame.get(null) == null, "fresh process required");
        SharedPreferences prefs = Api.prefs(c), road = c.getSharedPreferences("road", 0);
        Map<String, ?> old = prefs.getAll(), previous = road.getAll();
        Mock fake = new Mock(c);
        Activity activity = null;
        try {
            synchronized (NativeApi.class) { client.set(null, fake); }
            check(session.edit().putString("credential", SESSION).commit()
                    && prefs.edit().putBoolean("autoPlay", false).putString("playbackSource", "cloud")
                            .putInt("fmCount", 30).commit()
                    && road.edit().putBoolean("unified", true).putBoolean("nav_three", true)
                            .remove("音乐").commit(), "select internal QQ");
            activity = ins.startActivitySync(new Intent(page ? "cn.lightroad.home.MUSIC" : Intent.ACTION_MAIN)
                    .setClassName(c, "cn.lightroad.home.Home").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            tap(ins, activity, page);
            await("first radar request", () -> fake.radar.get() > 0 || fake.unexpected != null);
            check(fake.radar.get() == 1 && fake.unexpected == null, "unexpected first request " + fake.unexpected);
            check(ui(ins, () -> "雷达模式".equals(((Intent)frame.get(null)).getStringExtra("loadingRadio"))), "missing radar loading");
            fake.failFirst.countDown();
            await("radar error and release", () -> ui(ins, () -> {
                Intent data = (Intent)frame.get(null);
                return data != null && data.getStringExtra("loadingRadio") == null;
            }) && (page || !running(c)));
            check(fake.radar.get() == 1 && fake.urls.get() == 0 && !c.getFileStreamPath("queue.json").exists(),
                    "error created a queue or retried automatically");
            tap(ins, activity, page);
            await("retried song URL", () -> fake.urls.get() > 0 || fake.unexpected != null);
            ThreadPoolExecutor pool = (ThreadPoolExecutor)Api.POOL;
            await("offline callbacks", () -> pool.getActiveCount() == 0 && pool.getQueue().isEmpty());
            ins.waitForIdleSync();
            check(fake.unexpected == null && fake.radar.get() == 2 && fake.urls.get() == 1
                    && c.getFileStreamPath("queue.json").length() > 0, "radar retry route " + fake.unexpected);
        } finally {
            fake.failFirst.countDown();
            try {
                if (activity != null) ins.runOnMainSync(activity::finish);
                c.stopService(new Intent(c, PlaybackService.class));
                await("service shutdown", () -> !running(c));
                ins.waitForIdleSync();
            } finally {
                boolean clean = !c.getFileStreamPath("queue.json").exists() || c.deleteFile("queue.json");
                if (SESSION.equals(session.getString("credential", null)))
                    clean &= session.edit().remove("credential").commit();
                clean &= restore(prefs, old, "autoPlay", "playbackSource", "fmCount");
                clean &= restore(road, previous, "unified", "nav_three", "音乐");
                synchronized (NativeApi.class) { client.set(null, null); }
                check(clean, "restore test state");
            }
        }
    }
}
