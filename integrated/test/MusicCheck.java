package cn.lightroad.integratedtest;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.Service;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import org.json.JSONArray;
import org.json.JSONObject;

/** Exercise the merged DEX. Never access the account, start an audio stream, or request data. */
public final class MusicCheck extends Instrumentation {
    private static final String QQ = "io.github.yuntumusic.qq.";
    private static final String ID = "virtual-test", TITLE = "蓝湾试车道", ARTIST = "轻途测试组";
    private static final String ONE = "清晨六点，仪表亮了起来", TWO = "窗边的云比昨天轻了一点", THREE = "沿海的路，绕过蓝色灯塔";
    private boolean frames, pageTest, intercepted;
    private String checkMode;
    private Activity page;
    private Service service;
    private Object channel, player;
    private Field output;

    public void onCreate(Bundle options) {
        super.onCreate(options);
        checkMode = options == null ? null : options.getString("check");
        pageTest = options != null && "true".equals(options.getString("page"));
        frames = pageTest || (options != null && "true".equals(options.getString("frame")));
        start();
    }

    /** Home owns the service binding. Intercept it only while the embedded player is created
     * so the fixture cannot resume the real queue. */
    @Override public void callActivityOnCreate(Activity activity, Bundle state) {
        if (!pageTest || !(QQ + "MainActivity").equals(activity.getClass().getName())) {
            super.callActivityOnCreate(activity, state);
            return;
        }
        Activity host = activity.getParent();
        if (host == null || !"cn.lightroad.home.Home".equals(host.getClass().getName()))
            throw new AssertionError("Music page must be embedded in Home");
        try {
            Field base = ContextWrapper.class.getDeclaredField("mBase");
            base.setAccessible(true);
            Context original = (Context)base.get(host);
            base.set(host, new ContextWrapper(original) {
                @Override public boolean bindService(Intent in, ServiceConnection connection, int flags) {
                    if (in.getComponent() != null && (QQ + "PlaybackService").equals(in.getComponent().getClassName())) {
                        intercepted = true;
                        return false;
                    }
                    return super.bindService(in, connection, flags);
                }
            });
            try {
                super.callActivityOnCreate(activity, state);
                page = activity;
            } finally {
                base.set(host, original);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Field field(Object obj, String name) throws Exception {
        Field f = obj.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static Object make(Class<?> type, Class<?>[] signature, Object... args) throws Exception {
        Constructor<?> ctor = type.getDeclaredConstructor(signature);
        ctor.setAccessible(true);
        return ctor.newInstance(args);
    }

    private static void call(Object owner, String method) throws Exception {
        Method m = owner.getClass().getDeclaredMethod(method);
        m.setAccessible(true);
        m.invoke(owner);
    }

    private void ui(Callable<Void> test) throws Exception {
        FutureTask<Void> task = new FutureTask<Void>(test);
        runOnMainSync(task);
        task.get();
    }

    @SuppressWarnings("unchecked")
    private Void setup() throws Exception {
        Context target = getTargetContext();
        ClassLoader loader = target.getClassLoader();
        if (!"cn.lightroad.home".equals(target.getPackageName())) throw new AssertionError("Wrong package");
        for (String removed : new String[]{"FloatingPlayer", "OverlayStyleEditor", "OverlayAppearance", "BootReceiver"}) {
            try {
                loader.loadClass(QQ + removed);
                throw new AssertionError("Obsolete class " + removed);
            } catch (ClassNotFoundException expected) {}
        }
        output = loader.loadClass("cn.lightroad.home.MusicLink").getDeclaredField("frame");
        output.setAccessible(true);
        Class<?> svc = loader.loadClass(QQ + "PlaybackService");
        // Intentionally skip onCreate to leave account data, notifications and real audio untouched.
        service = (Service)make(svc, new Class<?>[0]);
        Method attach = ContextWrapper.class.getDeclaredMethod("attachBaseContext", Context.class);
        attach.setAccessible(true);
        attach.invoke(service, target);
        JSONObject song = new JSONObject().put("id", ID).put("name", TITLE).put("artist", ARTIST).put("duration", 60000);
        Object track = make(loader.loadClass(QQ + "Track"), new Class<?>[]{JSONObject.class}, song);
        ((List<Object>)field(service,"queue").get(service)).add(track);
        field(service, "index").setInt(service, 0);
        player = make(loader.loadClass(QQ + "AsyncPlayer"),
                new Class<?>[]{Context.class, loader.loadClass(QQ + "AsyncPlayer$Listener")}, target, null);
        call(player, "close"); // Keep only the volatile position. No decoder or socket is opened.
        field(service, "player").set(service, player);
        field(service, "ready").setBoolean(service, true);
        Class<?> transport = loader.loadClass(QQ + "MusicFrame");
        channel = make(transport, new Class<?>[]{svc}, service);
        field(service, "channel").set(service, channel);
        Object cache = make(loader.loadClass(QQ + "MusicFrame$Presentation"),
                new Class<?>[]{transport, String.class}, channel, "/v1/songs/" + ID + "/presentation");
        JSONArray lines = new JSONArray().put(new JSONObject().put("time",1000).put("text",ONE))
                .put(new JSONObject().put("time",6000).put("text",TWO))
                .put(new JSONObject().put("time",12000).put("text",THREE))
                .put(new JSONObject().put("time",18000).put("text","六月的风穿过了松林"))
                .put(new JSONObject().put("time",24000).put("text","我把车停在海鸟旁边"))
                .put(new JSONObject().put("time",29000).put("text","一只小船正慢慢靠岸"))
                .put(new JSONObject().put("time",35000).put("text","下一程，沿着红色堤坝"))
                .put(new JSONObject().put("time",41000).put("text","转过弯就能看见家"))
                .put(new JSONObject().put("time",46500).put("text","门口的猫正在晒太阳"));
        field(cache, "value").set(cache, new JSONObject().put("lines", lines));
        field(channel, "presentation").set(channel, cache);
        if (pageTest) {
            if (page == null || page.getParent() == null || !intercepted)
                throw new AssertionError("PlaybackService binding through Home was not intercepted");
            field(page,"service").set(page,service);
            // An already-presented song skips both remote artwork and like requests.
            field(page,"displayedId").set(page,ID);
            field(page,"lyricLines").set(page,lines);
            field(service,"mode").set(service,"order");
            field(service,"actualQuality").set(service,"exhigh");
            call(page,"renderLyrics");
        }
        return null;
    }

    private void checkPage(int pos, boolean playing, boolean stop) throws Exception {
        field(service,"state").set(service,playing ? "播放中" : "已暂停");
        if (stop) field(service,"index").setInt(service, -1);
        call(page,"changed");
        TextView title = (TextView)field(page,"songTitle").get(page);
        SeekBar seek = (SeekBar)field(page,"seek").get(page);
        Object play = field(page,"play").get(page);
        Object lyrics = field(page,"lyricsView").get(page);
        if (stop) {
            if (title.getVisibility() != View.GONE || seek.isEnabled()) throw new AssertionError("Empty state");
            return;
        }
        if (!TITLE.contentEquals(title.getText()) || title.getVisibility() != View.VISIBLE
                || !seek.isEnabled() || seek.getProgress() != pos * 1000 / 60000
                || !(playing ? "pause" : "play").equals(field(play,"kind").get(play))
                || field(lyrics,"current").getInt(lyrics) != (pos < 6000 ? 0 : pos < 12000 ? 1 : 5))
            throw new AssertionError("Embedded music state at " + pos);
    }

    private Void scrubPage() throws Exception {
        SeekBar seek = (SeekBar)field(page,"seek").get(page);
        long t = SystemClock.uptimeMillis();
        for (int i = 0; i < 3; i++) {
            int action = i == 0 ? MotionEvent.ACTION_DOWN : i == 1 ? MotionEvent.ACTION_MOVE : MotionEvent.ACTION_UP;
            MotionEvent e = MotionEvent.obtain(t,t+i*16,action,
                    seek.getWidth() * (i == 0 ? .12f : .5f),seek.getHeight() * .5f,0);
            try { seek.dispatchTouchEvent(e); } finally { e.recycle(); }
        }
        removeMediaTick();
        int pos = field(player,"position").getInt(player);
        if (Math.abs(pos - 30000) > 300) throw new AssertionError("Dragging did not seek to midpoint: " + pos);
        checkPage(pos,true,false);
        return null;
    }

    private void removeMediaTick() throws Exception {
        // No real system RemoteControlClient is registered for this fixture.
        ((android.os.Handler)field(service, "handler").get(service))
                .removeCallbacks((Runnable)field(service, "mediaTick").get(service));
    }

    private void verify(int pos, boolean playing, boolean stop, String line, String next) throws Exception {
        Intent frame = (Intent)output.get(null);
        if (frame == null || !line.equals(frame.getStringExtra("line")) || !next.equals(frame.getStringExtra("next"))
                || !(stop ? "" : TITLE).equals(frame.getStringExtra("title"))
                || !(stop ? "" : ARTIST).equals(frame.getStringExtra("artist"))
                || frame.getBooleanExtra("playing", !playing) != playing
                || frame.getBooleanExtra("seekable", stop) == stop
                || frame.getIntExtra("duration", -1) != (stop ? 0 : 60000)
                || frame.getIntExtra("position", -1) != pos) throw new AssertionError("Frame mismatch at " + pos);
    }

    private void step(int pos, boolean playing, boolean stop, String line, String next, String name) throws Exception {
        ui(() -> {
            field(player, "position").setInt(player, pos);
            field(service, "stopped").setBoolean(service, stop);
            field(service, "playing").setBoolean(service, playing);
            field(service, "wantsPlay").setBoolean(service, playing);
            call(service, "updateMusicFrame");
            removeMediaTick();
            verify(pos, playing, stop, line, next);
            if (pageTest) checkPage(pos, playing, stop);
            return null;
        });
        if (frames) stage(name);
    }

    private void stage(String name) {
        SystemClock.sleep(350);
        Bundle info = new Bundle();
        info.putString("stage", name);
        sendStatus(1, info);
        SystemClock.sleep(3500);
    }

    private Void checkPresentation() throws Exception {
        Object cache = field(channel, "presentation").get(channel);
        Method done = cache.getClass().getDeclaredMethod("done", JSONObject.class, String.class);
        done.setAccessible(true);
        String url = "http://127.0.0.1:1/cover.png";
        done.invoke(cache, new JSONObject().put("lyricError", true).put("cover", url), null);
        if (!url.equals(((Intent)output.get(null)).getStringExtra("cover")))
            throw new AssertionError("Lost artwork on lyric error");
        StringBuilder words = new StringBuilder();
        for (int i = 0; i < 32; i++) words.append("一段用于排版的长句");
        words.append("\n最后一个字");
        JSONArray lines = new JSONArray().put(new JSONObject().put("time", 0).put("text", words.toString()));
        done.invoke(cache, new JSONObject().put("lines", lines), null);
        verify(6100, true, false, words.toString(), "");
        return null;
    }

    public void onStart() {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            if ("bt-return".equals(checkMode)) {
                io.github.yuntumusic.qq.BluetoothAudioCheck.runReturn(this);
                result.putString("test", "PASS Bluetooth return to QQ and NetEase");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("bt-audio".equals(checkMode)) {
                io.github.yuntumusic.qq.BluetoothAudioCheck.run(this);
                result.putString("test", "PASS direct Bluetooth audio");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("focus".equals(checkMode) || "focus-denied".equals(checkMode)) {
                io.github.yuntumusic.qq.AudioFocusCheck.run(this, "focus-denied".equals(checkMode));
                result.putString("test", "PASS audio focus " + checkMode);
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("card".equals(checkMode)) {
                io.github.yuntumusic.qq.CardCheck.run(this, frames);
                result.putString("test", "PASS artwork, wrapped lyrics, pause, song change and both home layouts");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("radar-home".equals(checkMode) || "radar-page".equals(checkMode)) {
                io.github.yuntumusic.qq.PlayButtonCheck.run(this, "radar-page".equals(checkMode));
                result.putString("test", "PASS QQ empty queue, radar button, retry and song selection: " + checkMode);
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("restore".equals(checkMode) || "autoplay".equals(checkMode)) {
                io.github.yuntumusic.qq.RestoreCheck.run(this, "autoplay".equals(checkMode));
                result.putString("test", "PASS cold start, selected song and re-opening music: " + checkMode);
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("heart-page".equals(checkMode) || "radar-list".equals(checkMode)) {
                io.github.yuntumusic.qq.HeartPageCheck.run(this, "heart-page".equals(checkMode), frames);
                result.putString("test", "PASS browse, refresh, select by index, queue, mode and FM: " + checkMode);
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("heart-queue".equals(checkMode)) {
                io.github.yuntumusic.qq.HeartQueueCheck.run(this);
                result.putString("test", "PASS heart continuation, duplicates, pause, restoration, mode and cancellation");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("radar".equals(checkMode)) {
                io.github.yuntumusic.qq.QqHeartCheck.run(getTargetContext());
                result.putString("test", "PASS QQ radar recommendations");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("heart".equals(checkMode)) {
                io.github.yuntumusic.qq.NetMediaCheck.runHeart(this);
                result.putString("test", "PASS empty queue heart, merged taps, playback, persistence and cancellation");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("auto-media".equals(checkMode)) {
                io.github.yuntumusic.qq.NetMediaCheck.runAuto(this);
                result.putString("test", "PASS auto-start from Home without music page, MediaPlayer, lyrics, pause");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("media".equals(checkMode)) {
                io.github.yuntumusic.qq.NetMediaCheck.run(this);
                result.putString("test", "PASS NetEase fixture, local silent WAV, MediaPlayer progress and pause, lyrics");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("sources".equals(checkMode)) {
                io.github.yuntumusic.qq.SourceCheck.run(this);
                result.putString("test", "PASS service selection, QQ/NetEase queues, BT return, late responses, guarded logout");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("netease".equals(checkMode)) {
                io.github.yuntumusic.qq.NetApiCheck.run(getTargetContext());
                result.putString("test", "PASS isolated NetEase login, QR, library, search, FM, heart, quality, lyrics and logout");
                finish(Activity.RESULT_OK, result);
                return;
            }
            Activity home = frames ? startActivitySync(new Intent(pageTest ? "cn.lightroad.home.MUSIC" : Intent.ACTION_MAIN)
                    .setClassName("cn.lightroad.home", "cn.lightroad.home.Home")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) : null;
            try {
                if (pageTest) {
                    waitForIdleSync();
                    SystemClock.sleep(450);
                }
                ui(this::setup);
                step(2000, true, false, ONE, TWO, "PLAY");
                step(2000, false, false, ONE, TWO, "PAUSE");
                ui(() -> {
                    Intent seek = new Intent("seek").putExtra("position", 6100);
                    service.onStartCommand(seek.putExtra("title", "wrong title"), 0, 1);
                    verify(2000, false, false, ONE, TWO);
                    service.onStartCommand(seek.putExtra("title", TITLE), 0, 2);
                    verify(6100, false, false, ONE, TWO);
                    return null;
                });
                step(6100, true, false, TWO, THREE, "RESUME");
                if (pageTest) {
                    ui(this::scrubPage);
                    stage("SEEK");
                } else if (!frames) ui(this::checkPresentation);
                step(0, false, true, "", "", "STOP");
            } finally {
                ui(() -> {
                    if (page != null && intercepted) field(page,"service").set(page,null);
                    if (channel != null) call(channel, "destroy");
                    if (home != null) home.finish();
                    return null;
                });
            }
            code = Activity.RESULT_OK;
            result.putString("test", "PASS integrated timed text, duration, playback, pause, guarded seek, resume, stop and no overlay classes");
            if (pageTest) result.putString("page", "PASS embedded title, lyrics, transport, midpoint drag and empty state");
        } catch (Throwable failure) {
            result.putString("test", android.util.Log.getStackTraceString(failure));
        }
        finish(code, result);
    }
}
