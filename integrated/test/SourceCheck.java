package io.github.yuntumusic.qq;

import android.app.Instrumentation;
import android.content.*;
import android.os.Build;
import android.os.IBinder;
import java.io.FileOutputStream;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;

/** Exercise rc.4's real binder and queue persistence, on an empty emulator only. */
public final class SourceCheck implements ServiceConnection {
    private final CountDownLatch bound = new CountDownLatch(1);
    private PlaybackService service;
    private Throwable failure;

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        try { service = (PlaybackService)binder.getClass().getMethod("get").invoke(binder); }
        catch (Exception e) { failure = e; }
        bound.countDown();
    }
    @Override public void onServiceDisconnected(ComponentName name) {}

    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    private void select(String source, String title) {
        service.onStartCommand(new Intent("selectSource").putExtra("source",source),0,1);
        check(source.equals(MusicAccount.source(service)), "selection " + source);
        check(service.isBluetooth() == source.equals("bluetooth"), "bluetooth state");
        if (title != null) check(service.current() != null && title.equals(service.current().name),
                "wrong restored queue for " + source);
    }

    private static void queue(Context c, String name, String title) throws Exception {
        JSONObject track = new JSONObject().put("id","123").put("name", title)
                .put("artist","fixture").put("duration",12000);
        JSONObject data = new JSONObject().put("index",0).put("items",new JSONArray().put(track));
        try (FileOutputStream out = c.openFileOutput(name, 0)) {
            out.write(data.toString().getBytes("UTF-8"));
        }
    }

    public static void run(Instrumentation ins) throws Exception {
        Context c = ins.getTargetContext().getApplicationContext();
        SharedPreferences prefs = Api.prefs(c);
        check((Build.HARDWARE.equals("ranchu") || Build.HARDWARE.equals("goldfish"))
                && !prefs.getBoolean("autoPlay",false) && !MusicNetApi.signedIn(c)
                && !c.getSharedPreferences("qq-session",0).contains("credential")
                && !c.getFileStreamPath("queue.json").exists()
                && !c.getFileStreamPath("queue-netease.json").exists(), "Use an empty test emulator");
        String old = prefs.getString("playbackSource", null);
        String last = prefs.getString("lastCloudSource", null);
        SourceCheck test = new SourceCheck();
        boolean registered = false;
        try {
            prefs.edit().putString("playbackSource","cloud").remove("lastCloudSource").commit();
            queue(c,"queue.json","old QQ");
            queue(c,"queue-netease.json","new NetEase");
            registered = c.bindService(new Intent(c,PlaybackService.class), test, Context.BIND_AUTO_CREATE);
            check(registered && test.bound.await(10,TimeUnit.SECONDS), "bind");
            if (test.failure != null) throw new IllegalStateException(test.failure);
            PlaybackService player = test.service;
            AtomicBoolean late = new AtomicBoolean();
            CountDownLatch completed = new CountDownLatch(1);
            FutureTask<Void> exercise = new FutureTask<>(() -> {
                test.select("cloud", "old QQ");
                test.select("netease","new NetEase");
                Track current = player.current();
                test.select("netease","new NetEase");
                check(player.current() == current, "same selection interrupted playback");
                // A logged-out session check completes locally. Hold the main thread
                // through a round trip so its pending callback belongs to an old epoch.
                Api.request(c,"GET","/v1/session",(d,e)->late.set(true));
                test.select("bluetooth",null);
                test.select("netease","new NetEase");
                test.select("bluetooth",null);
                test.select("cloud","old QQ");
                test.select("netease","new NetEase");
                player.onStartCommand(new Intent("logout").putExtra("source","cloud"),0,2);
                check(player.current() != null, "stale logout cleared the new queue");
                player.onStartCommand(new Intent("logout").putExtra("source","netease"),0,3);
                check(player.current() == null && !c.getFileStreamPath("queue-netease.json").exists()
                        && c.getFileStreamPath("queue.json").exists(), "logout isolation");
                test.select("cloud","old QQ");
                test.select("netease",null);
                check(player.current() == null, "leaked QQ track into empty NetEase queue");
                Api.request(c,"GET","/v1/session",(data,error)-> {
                    if (error == null && data != null && !data.optBoolean("loggedIn", true)) completed.countDown();
                });
                return null;
            });
            ins.runOnMainSync(exercise);
            exercise.get();
            check(completed.await(5,TimeUnit.SECONDS) && !late.get(), "source callback routing");
        } finally {
            if (registered) c.unbindService(test);
            c.stopService(new Intent(c, PlaybackService.class));
            ins.waitForIdleSync();
            c.deleteFile("queue.json");
            c.deleteFile("queue-netease.json");
            prefs.edit().putString("playbackSource", old).putString("lastCloudSource", last).commit();
        }
    }
}
