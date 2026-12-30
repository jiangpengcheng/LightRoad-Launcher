package io.github.yuntumusic.qq;

import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.media.MediaPlayer;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Instrumentation only. Real PlaybackService and MediaPlayer, synthetic loopback PCM. */
public final class NetMediaCheck {
    private static final String ID = "900000000000001", NAME = "fixture-silent-wav";
    private static final String COOKIE = "MUSIC_U=fixture-offline-media";
    private static final int SECONDS = 16;

    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("NetMediaCheck: " + why);
    }

    private static byte[] silence() {
        final int rate = 16000, bytes = rate * 2 * SECONDS;
        ByteBuffer b = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46464952).putInt(36 + bytes).putInt(0x45564157); // RIFF ... WAVE
        b.putInt(0x20746d66).putInt(16).putShort((short)1).putShort((short)1); // PCM, mono
        b.putInt(rate).putInt(rate * 2).putShort((short)2).putShort((short)16);
        b.putInt(0x61746164).putInt(bytes); // data followed by zero-valued signed PCM
        return b.array();
    }

    static final class WavServer extends Thread implements Closeable {
        private static final Pattern RANGE = Pattern.compile("(?i)Range:\\s*bytes=(\\d+)-(\\d*)");
        private final byte[] wav = silence();
        private final ServerSocket listener;
        private volatile Socket current;
        volatile int requests;

        WavServer() throws IOException {
            super("MusicTestWav");
            listener = new ServerSocket(0, 3, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
            setDaemon(true);
        }

        String url() { return "http://127.0.0.1:" + listener.getLocalPort() + "/fixture.wav"; }

        @Override public void run() {
            while (!listener.isClosed()) {
                try (Socket socket = listener.accept()) {
                    current = socket;
                    socket.setSoTimeout(3000);
                    serve(socket);
                } catch (IOException ignored) {
                    // Stagefright can close a probe early and reconnect for a byte range.
                } finally {
                    current = null;
                }
            }
        }

        private void serve(Socket socket) throws IOException {
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "US-ASCII"));
            String method = in.readLine();
            if (method == null || !method.matches("(GET|HEAD) /fixture\\.wav HTTP/1\\.[01]")) return;
            int start = 0, end = wav.length - 1;
            boolean partial = false;
            for (int n = 0; n < 64; n++) {
                String header = in.readLine();
                if (header == null) return;
                if (header.length() == 0) break;
                Matcher range = RANGE.matcher(header);
                if (range.matches()) {
                    try {
                        start = Integer.parseInt(range.group(1));
                        if (!range.group(2).isEmpty()) end = Math.min(end, Integer.parseInt(range.group(2)));
                    } catch (NumberFormatException invalid) { return; }
                    partial = true;
                }
            }
            OutputStream out = socket.getOutputStream();
            if (start > end) {
                out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */" + wav.length
                        + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
                return;
            }
            int length = end - start + 1;
            String status = partial ? "206 Partial Content\r\nContent-Range: bytes " + start
                    + "-" + end + "/" + wav.length : "200 OK";
            out.write(("HTTP/1.1 " + status + "\r\nContent-Type: audio/wav\r\nAccept-Ranges: bytes"
                    + "\r\nContent-Length: " + length + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
            if (method.startsWith("GET")) {
                requests++;
                out.write(wav, start, length);
            }
            out.flush();
        }

        @Override public void close() throws IOException {
            listener.close();
            Socket client = current;
            if (client != null) client.close();
        }
    }

    private static final class HeartGate {
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        final CountDownLatch replied = new CountDownLatch(1);
    }

    private static final class Mock extends MusicNetTransport {
        final String url, expectedCookie;
        final AtomicInteger heartCalls = new AtomicInteger();
        volatile HeartGate gate;
        volatile boolean requested;
        Mock(Context c, String url, boolean heart) {
            super(c);
            this.url = url;
            expectedCookie = heart ? COOKIE : "";
        }

        @Override Reply call(String uri, JSONObject data, String mode, String cookie,
                int timeout, boolean mutation) throws Exception {
            if (mutation || !cookie.equals(expectedCookie)) throw new IOException("Unexpected credentials or write");
            JSONObject body = new JSONObject().put("code", 200);
            if ("/api/w/nuser/account/get".equals(uri) && gate != null) {
                body.put("profile", new JSONObject().put("userId", 31));
            } else if ("/api/user/playlist".equals(uri) && gate != null) {
                body.put("playlist", new JSONArray().put(new JSONObject()
                        .put("id", 77).put("specialType", 5).put("userId", 31)));
            } else if ("/api/song/like/get".equals(uri) && gate != null) {
                body.put("ids", new JSONArray().put(ID));
            } else if ("/api/playmode/intelligence/list".equals(uri) && gate != null) {
                if (data.getInt("count") != 10 || !ID.equals(data.getString("songId"))
                        || data.getInt("playlistId") != 77) throw new IOException("Bad heart request");
                HeartGate waiting = gate;
                heartCalls.incrementAndGet();
                waiting.entered.countDown();
                if (!waiting.release.await(15, TimeUnit.SECONDS)) throw new IOException("Heart gate timeout");
                // Repeated recommendations keep their position even beyond the requested count.
                JSONArray radio = new JSONArray();
                for (int i = 0; i < 11; i++) {
                    int n = i == 3 || i == 10 ? 0 : i;
                    JSONObject song = new JSONObject().put("id", Long.parseLong(ID) + n)
                            .put("name", n == 0 ? NAME : NAME + n).put("dt", SECONDS * 1000)
                            .put("ar", new JSONArray().put(new JSONObject().put("name", "fixture")));
                    radio.put(new JSONObject().put("songInfo", song));
                }
                body.put("data", radio);
                waiting.replied.countDown();
            } else if ("/api/song/enhance/player/url/v1".equals(uri)
                    && ("[" + ID + "]").equals(data.getString("ids"))) {
                requested = true;
                body.put("data", new JSONArray().put(new JSONObject().put("url", url)
                        .put("type", "wav").put("br", 256000).put("level", "standard")
                        .put("freeTrialInfo", JSONObject.NULL)));
            } else if ("/api/song/lyric".equals(uri)) {
                body.put("lrc", new JSONObject().put("lyric", "[00:00]fixture-now\n[00:15]fixture-next"));
            } else if ("/api/v3/song/detail".equals(uri)) {
                body.put("songs", new JSONArray());
            } else {
                throw new IOException("Unexpected endpoint in offline media test");
            }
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

    private static <T> T ui(Instrumentation ins, Callable<T> task) throws Exception {
        FutureTask<T> call = new FutureTask<>(task);
        ins.runOnMainSync(call);
        return call.get();
    }

    // The app deliberately suspends progress polling on pause. Read the real
    // native position on its owning Looper to distinguish pause from stale UI.
    private static int nativePosition(AsyncPlayer player, boolean playing) throws Exception {
        FutureTask<Integer> sample = new FutureTask<>(() -> {
            Field field = AsyncPlayer.class.getDeclaredField("media");
            field.setAccessible(true);
            MediaPlayer mp = (MediaPlayer) field.get(player);
            check(mp != null && mp.isPlaying() == playing, "MediaPlayer playing=" + playing);
            return mp.getCurrentPosition();
        });
        check(player.worker.post(sample), "media worker closed");
        return sample.get(5, TimeUnit.SECONDS);
    }

    private static void playQueue(Instrumentation ins, PlaybackService service) throws Exception {
        ArrayList<Track> queue = new ArrayList<>();
        queue.add(Track.class.getConstructor(JSONObject.class).newInstance(new JSONObject()
                .put("id", ID).put("name", NAME).put("artist", "fixture").put("duration", SECONDS * 1000)));
        ui(ins, () -> {
            check(!service.isBluetooth() && service.current() == null, "player already in use");
            PlaybackService.class.getMethod("playQueue", ArrayList.class, int.class, boolean.class,
                    String.class, int.class, boolean.class).invoke(service, queue, 0, false, "", 0, false);
            return null;
        });
    }

    private static void verifyPlayback(Instrumentation ins, PlaybackService service, Mock fake, WavServer server)
            throws Exception {
        Field frame = Class.forName("cn.lightroad.home.MusicLink").getDeclaredField("frame");
        frame.setAccessible(true);
        long until = SystemClock.elapsedRealtime() + 30000;
        int position = 0;
        while (SystemClock.elapsedRealtime() < until) {
            position = ui(ins, () -> {
                Intent i = (Intent)frame.get(null);
                if (!service.ready || !service.isPlaying() || i == null
                        || !NAME.equals(i.getStringExtra("title")) || !i.getBooleanExtra("playing", false)
                        || !"fixture-now".equals(i.getStringExtra("line"))) return 0;
                check(Math.abs(service.duration() - SECONDS * 1000) < 500, "decoded WAV duration");
                return service.position();
            });
            if (position >= 600) break;
            Thread.sleep(125);
        }
        check(position >= 600 && fake.requested && server.requests > 0,
                "no progress or lyric frame, provider=" + fake.requested + ", GETs=" + server.requests);
        AsyncPlayer player = ui(ins, () -> service.player);
        int start = nativePosition(player, true);
        Thread.sleep(1200);
        int advanced = nativePosition(player, true);
        int last = ui(ins, () -> service.position());
        check(advanced >= start + 300 && last > position, "progress " + position + " -> " + last);

        ui(ins, () -> { service.pause(); return null; });
        Thread.sleep(500);
        int stopped = nativePosition(player, false);
        Thread.sleep(800);
        int held = nativePosition(player, false);
        check(Math.abs(held - stopped) < 120, "native player still moving");
        ui(ins, () -> {
            Intent i = (Intent)frame.get(null);
            check(!service.isPlaying() && i != null && !i.getBooleanExtra("playing", true)
                    && "fixture-now".equals(i.getStringExtra("line")), "paused lyrics");
            return null;
        });
        Log.i("NetMediaCheck", "silent WAV, service ms=" + position + "->" + last
                + ", native ms=" + start + "->" + advanced + ", paused ms=" + stopped + "->" + held);
    }

    private static void startHeart(Context context, Mock fake) throws Exception {
        fake.gate = new HeartGate();
        check(context.startService(new Intent(context, PlaybackService.class).setAction("toggle")) != null,
                "start empty queue via toggle");
        check(fake.gate.entered.await(10, TimeUnit.SECONDS), "no heart request");
    }

    private static void verifyHeart(Instrumentation ins, PlaybackService service, Mock fake, WavServer server)
            throws Exception {
        // The first toggle started the service with no bound activity. Keep the request pending
        // until a second toggle has definitely run, independent of emulator speed.
        ui(ins, () -> {
            check(!service.isBluetooth() && service.current() == null, "expected empty queue");
            Field frame = Class.forName("cn.lightroad.home.MusicLink").getDeclaredField("frame");
            frame.setAccessible(true);
            Intent loading = (Intent)frame.get(null);
            check(loading != null && "心动播放".equals(loading.getStringExtra("loadingRadio"))
                    && service.channel.loadingRadio(), "heart loading state");
            service.onStartCommand(new Intent(service, PlaybackService.class).setAction("toggle"), 0, 2);
            return null;
        });
        fake.gate.release.countDown();
        verifyPlayback(ins, service, fake, server);
        check(fake.heartCalls.get() == 1 && !ui(ins, () -> service.channel.loadingRadio()),
                "duplicate or pending heart request");
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                service.openFileInput("queue-netease.json"), "UTF-8"))) {
            JSONObject saved = new JSONObject(in.readLine());
            JSONArray items = saved.getJSONArray("items");
            check(saved.getBoolean("fm") && "/v1/heart".equals(saved.getString("pagePath"))
                    && saved.getInt("index") == 0 && Api.fmCount(service) == 10 && items.length() == 11
                    && ID.equals(items.getJSONObject(0).getString("id"))
                    && ID.equals(items.getJSONObject(3).getString("id"))
                    && ID.equals(items.getJSONObject(10).getString("id")), "persisted heart queue");
        }

        ui(ins, () -> { service.clearQueue(); return null; });
        fake.requested = false;
        startHeart(ins.getTargetContext(), fake);
        ui(ins, () -> {
            service.onStartCommand(new Intent(service, PlaybackService.class).setAction("stop"), 0, 3);
            return null;
        });
        fake.gate.release.countDown();
        check(fake.gate.replied.await(5, TimeUnit.SECONDS), "delayed heart fixture failed");
        // Wait for the transport worker to post its result and then drain the main queue.
        ThreadPoolExecutor workers = (ThreadPoolExecutor)Api.POOL;
        long deadline = SystemClock.elapsedRealtime() + 10000;
        while (workers.getActiveCount() > 0 || !workers.getQueue().isEmpty()) {
            check(SystemClock.elapsedRealtime() < deadline, "late heart worker timeout");
            Thread.sleep(20);
        }
        ins.waitForIdleSync();
        ui(ins, () -> {
            check(fake.heartCalls.get() == 2 && !fake.requested && service.stopped && !service.wantsPlay
                    && !service.channel.loadingRadio()
                    && !service.isPlaying() && service.current() == null
                    && !service.getFileStreamPath("queue-netease.json").exists(), "late heart restarted after stop");
            return null;
        });
        Log.i("NetMediaCheck", "empty queue, merged toggles, saved heart queue, stopped pending heart");
    }

    public static void run(Instrumentation ins) throws Exception { run(ins, false, false); }

    public static void runHeart(Instrumentation ins) throws Exception { run(ins, true, false); }

    public static void runAuto(Instrumentation ins) throws Exception { run(ins, false, true); }

    private static void run(Instrumentation ins, boolean heart, boolean boot) throws Exception {
        check(Looper.myLooper() != Looper.getMainLooper(), "must run on the instrumentation thread");
        Context context = ins.getTargetContext();
        check(("ranchu".equals(android.os.Build.HARDWARE) || "goldfish".equals(android.os.Build.HARDWARE))
                && "cn.lightroad.home".equals(context.getPackageName())
                && !context.getSharedPreferences("qq-session", 0).contains("credential")
                && !context.getSharedPreferences("native-session", 0).contains("cookie")
                && !context.getFileStreamPath("queue.json").exists()
                && !context.getFileStreamPath("queue-netease.json").exists(),
                "requires an empty test device without accounts or queues");
        SharedPreferences prefs = Api.prefs(context);
        String source = prefs.getString("playbackSource", null);
        boolean auto = prefs.getBoolean("autoPlay", false), hadAuto = prefs.contains("autoPlay");
        int count = prefs.getInt("fmCount", 20);
        boolean hadCount = prefs.contains("fmCount");
        SharedPreferences session = context.getSharedPreferences("native-session", 0);
        SharedPreferences fixture = context.getSharedPreferences("fixture_163_media", 0);
        Context isolated = new ContextWrapper(context) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                check("native-session".equals(name), "unexpected session access");
                return fixture;
            }
        };

        Field client = MusicNetApi.class.getDeclaredField("instance");
        client.setAccessible(true);
        Object previous;
        synchronized (MusicNetApi.class) { previous = client.get(null); }
        try (WavServer server = new WavServer()) {
            server.start();
            check(fixture.edit().clear().commit(), "fixture storage");
            Mock fake = new Mock(isolated, server.url(), heart);
            synchronized (MusicNetApi.class) { client.set(null, new MusicNetApi(isolated, fake)); }
            SharedPreferences.Editor edit = prefs.edit().putBoolean("autoPlay", boot)
                    .putString("playbackSource", "netease");
            if (heart) {
                // The service checks the target app's session. The injected client reads only fixture.
                check(fixture.edit().putString("cookie", COOKIE).commit()
                        && session.edit().putString("cookie", COOKIE).commit(), "fixture heart login");
                edit.putInt("fmCount", 10);
            }
            check(edit.commit(), "select NetEase");
            Binding binding = new Binding();
            Intent intent = new Intent(context, PlaybackService.class);
            boolean bound = false;
            android.app.Activity home = null;
            try {
                if (boot) {
                    JSONObject song = new JSONObject().put("id", ID).put("name", NAME)
                            .put("artist", "fixture").put("duration", SECONDS * 1000);
                    JSONObject data = new JSONObject().put("index", 0).put("fm", true)
                            .put("items", new JSONArray().put(song));
                    try (OutputStream out = context.openFileOutput("queue-netease.json", 0)) {
                        out.write(data.toString().getBytes("UTF-8"));
                    }
                    home = ins.startActivitySync(new Intent(Intent.ACTION_MAIN).setClassName(
                            context, "cn.lightroad.home.Home").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    long deadline = SystemClock.elapsedRealtime() + 12000;
                    while (!fake.requested && SystemClock.elapsedRealtime() < deadline) Thread.sleep(70);
                    check(fake.requested, "Home did not auto-start the saved FM queue");
                }
                if (heart) startHeart(context, fake);
                bound = context.bindService(intent, binding, Context.BIND_AUTO_CREATE);
                check(bound, "bind");
                check(binding.ready.await(12, TimeUnit.SECONDS) && binding.binder != null, "bind timeout");
                IBinder b = binding.binder;
                PlaybackService service = (PlaybackService)b.getClass().getMethod("get").invoke(b);
                try {
                    if (heart) verifyHeart(ins, service, fake, server);
                    else {
                        if (!boot) playQueue(ins, service);
                        verifyPlayback(ins, service, fake, server);
                    }
                } finally {
                    ui(ins, () -> {
                        Track current = service.current();
                        if (current != null && ID.equals(current.id) && NAME.equals(current.name)
                                && "netease".equals(prefs.getString("playbackSource", ""))) {
                            service.clearQueue();
                        } else if (heart && current == null) {
                            service.stopPlayback();
                        }
                        return null;
                    });
                }
            } finally {
                if (bound) context.unbindService(binding);
                if (home != null) ins.runOnMainSync(home::finish);
                if (heart || boot) {
                    context.stopService(intent);
                    ins.waitForIdleSync();
                    if (fake.gate != null) fake.gate.release.countDown();
                }
                if (boot && !bound) context.deleteFile("queue-netease.json");
            }
            check(!context.getFileStreamPath("queue-netease.json").exists(), "synthetic queue not removed");
        } finally {
            synchronized (MusicNetApi.class) { client.set(null, previous); }
            SharedPreferences.Editor restore = prefs.edit();
            if (source == null) restore.remove("playbackSource");
            else restore.putString("playbackSource", source);
            if (hadAuto) restore.putBoolean("autoPlay", auto);
            else restore.remove("autoPlay");
            if (heart && hadCount) restore.putInt("fmCount", count);
            else if (heart) restore.remove("fmCount");
            boolean clean = !heart || !COOKIE.equals(session.getString("cookie", ""))
                    || session.edit().remove("cookie").commit();
            boolean restored = restore.commit();
            check(fixture.edit().clear().commit() && restored && clean, "restore preferences");
        }
    }
}
