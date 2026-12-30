package io.github.yuntumusic.qq;

import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import static io.github.yuntumusic.qq.PlayButtonCheck.*;

/** Real Android focus arbitration between two listeners, with only loopback silent PCM. */
public final class AudioFocusCheck {
    private static final String TRACK = "900000000000004";

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("AudioFocusCheck: " + message);
    }

    private static final class Local extends MusicNetTransport {
        final String url;
        volatile String unexpected;

        Local(Context c, String url) {
            super(c);
            this.url = url;
        }

        @Override Reply call(String uri, JSONObject data, String mode, String cookie,
                             int timeout, boolean mutation) throws Exception {
            check(!mutation && cookie.isEmpty(), "unexpected account access");
            JSONObject body = new JSONObject().put("code", 200);
            if ("/api/song/enhance/player/url/v1".equals(uri)
                    && ("[" + TRACK + "]").equals(data.getString("ids"))) {
                body.put("data", new JSONArray().put(new JSONObject().put("url", url)
                        .put("type", "wav").put("br", 256000).put("level", "standard")));
            } else if ("/api/song/lyric".equals(uri)) body.put("nolyric", true);
            else if ("/api/v3/song/detail".equals(uri)) body.put("songs", new JSONArray());
            else throw new IOException(unexpected = uri);
            return new Reply(body, "");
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

    private static final class Rival implements AudioManager.OnAudioFocusChangeListener {
        private final AudioManager audio;
        volatile int change;

        Rival(Context c) { audio = (AudioManager)c.getSystemService(Context.AUDIO_SERVICE); }

        @Override public void onAudioFocusChange(int value) { change = value; }

        void take(int gain) {
            change = 0;
            check(audio.requestAudioFocus(this, AudioManager.STREAM_MUSIC, gain)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED, "fixture cannot request focus " + gain);
        }

        void release() { audio.abandonAudioFocus(this); }
    }

    private static int position(AsyncPlayer player, boolean playing) throws Exception {
        // Service polling intentionally stops on pause. Sample the actual decoder on its worker.
        FutureTask<Integer> task = new FutureTask<>(() -> {
            MediaPlayer media = (MediaPlayer)read(player, "media");
            check(media != null && media.isPlaying() == playing, "native playing expected " + playing);
            return media.getCurrentPosition();
        });
        check(player.worker.post(task), "decoder closed");
        return task.get(5, TimeUnit.SECONDS);
    }

    private static int held(AsyncPlayer player) throws Exception {
        Thread.sleep(250);
        int start = position(player, false);
        Thread.sleep(550);
        int end = position(player, false);
        check(Math.abs(end - start) < 120, "position advanced while paused " + start + " -> " + end);
        return end;
    }

    private static void exercise(Instrumentation ins, PlaybackService service, Rival rival) throws Exception {
        ArrayList<Track> songs = Track.parse(new JSONArray().put(new JSONObject()
                .put("id", TRACK).put("name", "silent focus fixture").put("duration", 16000)));
        rival.take(AudioManager.AUDIOFOCUS_GAIN);
        ui(ins, () -> {
            check(!service.isBluetooth() && service.current() == null, "initial queue");
            service.playQueue(songs, 0, false, "", 0, false);
            return null;
        });
        await("music takes initial focus", () -> rival.change == AudioManager.AUDIOFOCUS_LOSS
                && ui(ins, () -> service.isPlaying() && service.position() > 450));
        AsyncPlayer player = ui(ins, () -> service.player);
        int initial = position(player, true);

        rival.take(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        await("transient loss", () -> ui(ins, () -> !service.isPlaying() && !service.wantsPlay));
        int paused = held(player);
        check(rival.change == 0, "music interrupted navigation");
        rival.release();
        await("transient resume", () -> ui(ins, () -> service.isPlaying() && service.position() > paused + 300));
        int resumed = position(player, true);

        rival.take(AudioManager.AUDIOFOCUS_GAIN);
        await("permanent loss", () -> ui(ins, () -> !service.isPlaying() && !service.wantsPlay));
        int stopped = held(player);
        check(rival.change == 0, "music reclaimed focus without a user gesture");
        ui(ins, () -> {
            service.onStartCommand(new Intent(service, PlaybackService.class).setAction("toggle"), 0, 2);
            return null;
        });
        await("manual toggle reclaims focus", () -> rival.change == AudioManager.AUDIOFOCUS_LOSS
                && ui(ins, () -> service.isPlaying() && service.position() > stopped + 300));
        int manual = position(player, true);

        rival.take(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        await("second transient loss", () -> ui(ins, () -> !service.isPlaying() && !service.wantsPlay));
        ui(ins, () -> { service.pause(); return null; });
        rival.release();
        held(player);
        check(ui(ins, () -> !service.isPlaying() && !service.wantsPlay), "pause ignored after navigation");
        Log.i("AudioFocusCheck", "native ms start=" + initial + " transient=" + paused
                + " resume=" + resumed + " loss=" + stopped + " manual=" + manual);
    }

    /** Only in this test process on API 19. The system service and other apps are untouched.
     * Give the real playback service the same rejection code as a restrictive car ROM. */
    private static final class Policy implements java.lang.reflect.InvocationHandler {
        final Field slot;
        final Object original;
        volatile int attempts, refused = 100;
        volatile int mode = AudioManager.MODE_NORMAL;
        volatile boolean sco;

        Policy(PlaybackService service) throws Exception {
            check(Build.VERSION.SDK_INT == 19, "requires KitKat");
            check(service.audio.getMode() == AudioManager.MODE_NORMAL, "not in a normal media session");
            slot = field(AudioManager.class, "sService");
            original = slot.get(null);
            slot.set(null, java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{slot.getType()}, this));
        }

        public Object invoke(Object proxy, java.lang.reflect.Method m, Object[] args) throws Throwable {
            if (m.getName().equals("getMode")) return mode;
            if (m.getName().equals("isBluetoothScoOn")) return sco;
            if (m.getName().equals("setMode")) throw new AssertionError("unexpected system mode change");
            if (m.getName().equals("requestAudioFocus") && ++attempts <= refused)
                return AudioManager.AUDIOFOCUS_REQUEST_FAILED;
            try { return m.invoke(original, args); }
            catch (java.lang.reflect.InvocationTargetException failure) { throw failure.getCause(); }
        }
    }

    private static void denied(Instrumentation ins, PlaybackService p, SharedPreferences prefs) throws Exception {
        ArrayList<Track> songs = Track.parse(new JSONArray().put(new JSONObject()
                .put("id", TRACK).put("name", "denied fixture").put("duration", 16000)));
        check(prefs.edit().remove("forceMedia").commit(), "default fallback");
        Policy policy = ui(ins, () -> new Policy(p));
        try {
            ui(ins, () -> { p.playQueue(songs, 0, false, "", 0, false); return null; });
            await("manual fallback", () -> ui(ins, () -> p.isPlaying() && p.position() > 400));
            AsyncPlayer player = ui(ins, () -> p.player);
            int start = position(player, true);
            Thread.sleep(400);
            int end = position(player, true);
            check(policy.attempts == 3 && !p.hasFocus && end > start + 150, "unfocused media did not advance");
            check("兼容播放".equals(ui(ins, () -> p.state)), "missing fallback indicator");
            policy.mode = AudioManager.MODE_IN_COMMUNICATION;
            await("voice route pauses fallback", () -> ui(ins, () -> !p.isPlaying() && !p.wantsPlay));
            held(player);
            for (int mode : new int[]{AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_RINGTONE,
                    AudioManager.MODE_IN_CALL, 8, 10, -1, 9}) {
                policy.mode = mode;
                policy.sco = mode == 9;
                ui(ins, () -> { p.toggle(); return null; });
                check(!p.wantsPlay && policy.attempts == 3 && MusicFocus.report().contains("在线启动　模式 " + mode + " · "),
                        "unexpected focus request, mode=" + mode);
            }
            policy.sco = false;
            ui(ins, () -> { p.play(); return null; });
            check(!p.wantsPlay && policy.attempts == 3 && MusicFocus.report().contains("请手动点播放"),
                    "mode 9 startup should not force audio");
            policy.mode = AudioManager.MODE_NORMAL;

            // play() is the same entry as StartupPlayback. No forced audio at boot.
            ui(ins, () -> { p.play(); return null; });
            await("auto denied", () -> ui(ins, () -> !p.wantsPlay && policy.attempts == 6));
            held(player);
            check(prefs.edit().putBoolean("forceMedia", false).commit(), "disable fallback");
            policy.mode = 9;
            ui(ins, () -> { p.toggle(); return null; });
            await("switch off", () -> ui(ins, () -> !p.wantsPlay && policy.attempts == 9));
            held(player);
            check(MusicFocus.report().contains("未取得音频焦点"), "mode 9 switch off");
            policy.mode = AudioManager.MODE_NORMAL;

            check(prefs.edit().putBoolean("forceMedia", true).commit(), "enable fallback");
            ui(ins, () -> { p.toggle(); p.pause(); return null; });
            held(player);
            check(policy.attempts == 10 && !p.wantsPlay, "paused retry ran");
            policy.refused = 11;
            ui(ins, () -> { p.toggle(); return null; });
            await("next focus request succeeds", () -> ui(ins, () -> p.isPlaying() && p.hasFocus));
            check(policy.attempts == 12, "wrong retry count");
            position(player, true);
            ui(ins, () -> {
                p.pause();
                policy.refused = 100;
                p.toggle();
                p.stopPlayback();
                return null;
            });
            Thread.sleep(900);
            check(policy.attempts == 13 && p.stopped && !p.isPlaying(), "stop did not cancel");
            Log.i("AudioFocusCheck", "denied 3 times, native ms " + start + " -> " + end
                    + ", ringing, voice, call, SCO, unknown modes, mode 9 autoplay/switch, cancel and retry passed");
        } finally {
            ui(ins, () -> { policy.slot.set(null, policy.original); return null; });
        }
    }

    public static void run(Instrumentation ins, boolean denyFocus) throws Exception {
        Context c = ins.getTargetContext();
        check(("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                && "cn.lightroad.home".equals(c.getPackageName()) && !running(c)
                && !c.getSharedPreferences("qq-session", 0).contains("credential")
                && !c.getSharedPreferences("native-session", 0).contains("cookie")
                && !c.getFileStreamPath("queue.json").exists()
                && !c.getFileStreamPath("queue-netease.json").exists(), "empty emulator required");
        Field client = field(MusicNetApi.class, "instance");
        check(client.get(null) == null, "fresh process required");
        SharedPreferences prefs = Api.prefs(c);
        Map<String, ?> before = prefs.getAll();
        SharedPreferences fixture = c.getSharedPreferences("fixture_163_focus", Context.MODE_PRIVATE);
        Context isolated = new ContextWrapper(c) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                check("native-session".equals(name), "unexpected preference access");
                return fixture;
            }
        };
        Rival rival = ui(ins, () -> new Rival(c));
        Binding connection = new Binding();
        Intent intent = new Intent(c, PlaybackService.class);
        boolean bound = false;
        try (NetMediaCheck.WavServer server = new NetMediaCheck.WavServer()) {
            server.start();
            check(fixture.edit().clear().commit(), "fixture preferences");
            Local local = new Local(isolated, server.url());
            synchronized (MusicNetApi.class) { client.set(null, new MusicNetApi(isolated, local)); }
            check(prefs.edit().putBoolean("autoPlay", false).putString("playbackSource", "netease").commit(),
                    "select fixture source");
            bound = c.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            check(bound && connection.ready.await(12, TimeUnit.SECONDS) && connection.binder != null, "bind");
            IBinder binder = connection.binder;
            PlaybackService service = (PlaybackService)binder.getClass().getMethod("get").invoke(binder);
            try {
                if (denyFocus) denied(ins, service, prefs);
                else exercise(ins, service, rival);
                check(server.requests > 0 && local.unexpected == null, "local transport " + local.unexpected);
            } finally {
                ui(ins, () -> { service.clearQueue(); return null; });
            }
        } finally {
            try {
                rival.release();
                if (bound) c.unbindService(connection);
                c.stopService(intent);
                await("service shutdown", () -> !running(c));
                ThreadPoolExecutor pool = (ThreadPoolExecutor)Api.POOL;
                await("fixture requests", () -> pool.getActiveCount() == 0 && pool.getQueue().isEmpty());
                ins.waitForIdleSync();
            } finally {
                boolean clean = !c.getFileStreamPath("queue-netease.json").exists()
                        || c.deleteFile("queue-netease.json");
                clean &= restore(prefs, before, "autoPlay", "playbackSource", "forceMedia");
                clean &= fixture.edit().clear().commit();
                synchronized (MusicNetApi.class) { client.set(null, null); }
                check(clean, "fixture cleanup");
            }
        }
    }
}
