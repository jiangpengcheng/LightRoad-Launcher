package io.github.yuntumusic.qq;

import android.app.ActivityManager;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

/** Real service and queue file with a sealed QQ fixture. Never returns a media URL. */
public final class HeartQueueCheck {
    private static final String TRACK = "fixtureQQ001", PATH = "/v1/heart";
    private static final String SESSION = "fixture-offline-heart-queue";

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("HeartQueueCheck: " + message);
    }

    private static JSONObject song(String id) throws Exception {
        return new JSONObject().put("id", id).put("name", "fixture QQ")
                .put("artist", "fixture").put("duration", 120000).put("liked", true);
    }

    private static final class Gate {
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
    }

    private static final class Mock extends NativeApi {
        final AtomicInteger radar = new AtomicInteger(), urls = new AtomicInteger();
        volatile Gate gate = new Gate();
        volatile String unexpected;

        Mock(Context c) { super(c, null); }

        @Override JSONObject request(String method, String path) throws Exception {
            if ("GET".equals(method)) {
                if ("/v1/radar?offset=2&limit=30".equals(path)) {
                    Gate waiting = gate;
                    radar.incrementAndGet();
                    waiting.entered.countDown();
                    if (!waiting.release.await(15, TimeUnit.SECONDS)) {
                        unexpected = "radar fixture timed out";
                        throw new IOException(unexpected);
                    }
                    return new JSONObject().put("items", new JSONArray().put(song(TRACK)))
                            .put("requested", 30).put("partial", true).put("more", true).put("nextOffset", 3);
                }
                if (path.startsWith("/v1/songs/" + TRACK + "/url?quality=")) {
                    urls.incrementAndGet();
                    throw new IOException("offline queue fixture");
                }
            }
            unexpected = method + " " + path;
            throw new IOException("Unexpected request");
        }
    }

    private static final class Binding implements ServiceConnection {
        final CountDownLatch ready = new CountDownLatch(1);
        volatile IBinder binder;

        @Override public void onServiceConnected(ComponentName name, IBinder value) {
            binder = value;
            ready.countDown();
        }

        @Override public void onServiceDisconnected(ComponentName name) { binder = null; }
    }

    private static <T> T ui(Instrumentation ins, Callable<T> task) throws Exception {
        FutureTask<T> result = new FutureTask<>(task);
        ins.runOnMainSync(result);
        return result.get();
    }

    private static void await(String step, Callable<Boolean> condition) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 12000;
        while (!condition.call()) {
            check(SystemClock.elapsedRealtime() < deadline, "timeout waiting for " + step);
            Thread.sleep(45);
        }
    }

    private static void drain(Instrumentation ins) throws Exception {
        ThreadPoolExecutor pool = (ThreadPoolExecutor)Api.POOL;
        await("mock requests", () -> pool.getActiveCount() == 0 && pool.getQueue().isEmpty());
        ins.waitForIdleSync();
    }

    private static boolean running(Context c) {
        ActivityManager am = (ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
        ComponentName target = new ComponentName(c, PlaybackService.class);
        for (ActivityManager.RunningServiceInfo info : am.getRunningServices(128))
            if (target.equals(info.service)) return true;
        return false;
    }

    private static void verifyTail(PlaybackService s) {
        ArrayList<Track> queue = s.tracks();
        check(queue.size() == 100 && s.index == 99 && s.current() == queue.get(99)
                && TRACK.equals(queue.get(98).id) && TRACK.equals(queue.get(99).id)
                && queue.get(98) != queue.get(99), "duplicate positions after continuation");
        check(s.fm && PATH.equals(s.pagePath) && s.pageOffset == 3 && "order".equals(s.mode())
                && !s.queueLoading() && "雷达模式".equals(s.queueStatus()), "queue kind, cursor and mode");
        check(!s.wantsPlay && !s.isPlaying() && s.player == null, "unexpected playback");
    }

    private static void exercise(Instrumentation ins, PlaybackService s, Mock fake) throws Exception {
        JSONArray items = new JSONArray();
        for (int i = 0; i < 98; i++) items.put(song("history" + i));
        ArrayList<Track> history = Track.parse(items.put(song(TRACK)).put(song(TRACK)));
        ArrayList<Track> normal = Track.parse(new JSONArray().put(song(TRACK)));
        ui(ins, () -> {
            check(s.current() == null && "repeat".equals(s.mode()), "initial mode");
            s.playQueue(history, 98, true, PATH, 2, false);
            s.cycleMode(); // Recommendations must not overwrite the chosen normal mode.
            check("order".equals(s.mode()) && "repeat".equals(Api.prefs(s).getString("mode", ""))
                    && s.current() == history.get(98), "selected occurrence and mode");
            s.next(false); // The normal repeat preference must not loop over index 98.
            check(s.index == 99 && s.current() == history.get(99), "advance through adjacent duplicates");
            s.next(false);
            int ticket = s.generation;
            s.next(true);
            s.next(true);
            s.pause();
            s.play();
            check(s.generation == ticket && s.queueLoading() && s.wantsPlay, "merged next and resume");
            s.pause();
            return null;
        });
        check(fake.gate.entered.await(10, TimeUnit.SECONDS), "no second radar batch: " + fake.unexpected);
        fake.gate.release.countDown();
        await("appended batch", () -> ui(ins, () -> s.pageOffset == 3 && !s.queueLoading()));
        drain(ins);
        check(fake.radar.get() == 1 && fake.urls.get() >= 3 && fake.unexpected == null,
                "repeated next requested multiple batches: " + fake.unexpected);
        ui(ins, () -> {
            verifyTail(s);
            check(s.tracks().get(0) == history.get(1) && s.tracks().get(98) == history.get(99),
                    "only the oldest history item should be trimmed");
            return null;
        });
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                s.openFileInput("queue.json"), "UTF-8"))) {
            JSONObject saved = new JSONObject(in.readLine());
            check(saved.getBoolean("fm") && PATH.equals(saved.getString("pagePath"))
                    && saved.getInt("pageOffset") == 3 && saved.getInt("index") == 99
                    && saved.getJSONArray("items").length() == 100, "persisted recommendation queue");
        }

        fake.gate = new Gate();
        ui(ins, () -> {
            Track before = s.current();
            s.stopPlayback();
            s.reloadCloudQueue();
            verifyTail(s);
            check(s.current() != before, "expected freshly restored track objects");
            // Hold another batch until the user has already switched to a normal list.
            s.playQueue(history, 99, true, PATH, 2, false);
            s.next(true);
            return null;
        });
        check(fake.gate.entered.await(10, TimeUnit.SECONDS), "second gate not reached");
        ui(ins, () -> {
            s.playQueue(normal, 0, false, "", 0, false);
            check(!s.queueLoading() && "repeat".equals(s.mode()), "normal mode not restored");
            return null;
        });
        fake.gate.release.countDown();
        drain(ins);
        ui(ins, () -> {
            check(fake.radar.get() == 2 && fake.unexpected == null && !s.fm
                    && s.tracks().size() == 1 && s.current() == normal.get(0)
                    && "repeat".equals(s.mode()), "late response modified the normal queue");
            return null;
        });
    }

    private static boolean restore(SharedPreferences prefs, Map<String, ?> values) {
        SharedPreferences.Editor edit = prefs.edit();
        for (String key : new String[]{"mode", "playbackSource", "autoPlay", "fmCount"}) {
            Object value = values.get(key);
            if (value == null) edit.remove(key);
            else if (value instanceof Boolean) edit.putBoolean(key, (Boolean)value);
            else if (value instanceof Integer) edit.putInt(key, (Integer)value);
            else edit.putString(key, (String)value);
        }
        return edit.commit();
    }

    public static void run(Instrumentation ins) throws Exception {
        Context c = ins.getTargetContext();
        SharedPreferences session = c.getSharedPreferences("qq-session", 0);
        check(("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                && "cn.lightroad.home".equals(c.getPackageName()) && !running(c)
                && !session.contains("credential") && !c.getSharedPreferences("native-session", 0).contains("cookie")
                && !c.getFileStreamPath("queue.json").exists() && !c.getFileStreamPath("queue-netease.json").exists(),
                "requires an empty emulator");
        Field client = NativeApi.class.getDeclaredField("instance");
        client.setAccessible(true);
        check(client.get(null) == null, "fresh process required");
        SharedPreferences prefs = Api.prefs(c);
        Map<String, ?> before = prefs.getAll();
        Mock fake = new Mock(c);
        Binding binding = new Binding();
        Intent intent = new Intent(c, PlaybackService.class);
        boolean bound = false;
        try {
            synchronized (NativeApi.class) { client.set(null, fake); }
            check(session.edit().putString("credential", SESSION).commit()
                    && prefs.edit().putBoolean("autoPlay", false).putString("playbackSource", "cloud")
                            .putInt("fmCount", 30).putString("mode", "repeat").commit(), "fixture settings");
            bound = c.bindService(intent, binding, Context.BIND_AUTO_CREATE);
            check(bound && binding.ready.await(12, TimeUnit.SECONDS) && binding.binder != null, "bind service");
            IBinder b = binding.binder;
            PlaybackService player = (PlaybackService)b.getClass().getMethod("get").invoke(b);
            try {
                exercise(ins, player, fake);
            } finally {
                ui(ins, () -> { player.clearQueue(); return null; });
            }
        } finally {
            fake.gate.release.countDown();
            try {
                if (bound) c.unbindService(binding);
                c.stopService(intent);
                await("shutdown", () -> !running(c));
                drain(ins);
            } finally {
                boolean clean = !c.getFileStreamPath("queue.json").exists() || c.deleteFile("queue.json");
                if (SESSION.equals(session.getString("credential", null)))
                    clean &= session.edit().remove("credential").commit();
                clean &= restore(prefs, before);
                synchronized (NativeApi.class) { client.set(null, null); }
                check(clean, "fixture cleanup");
            }
        }
    }
}
