package io.github.yuntumusic.qq;

import android.app.Instrumentation;
import android.content.*;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.*;
import android.util.Log;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import static io.github.yuntumusic.qq.PlayButtonCheck.*;

/** Real playback service and Android focus, with an in-process CS11 receiver and no XCMedia. */
public final class BluetoothAudioCheck {
    // Value observed on CS11 after leaving Bluetooth. Never change Android's actual audio mode.
    private static final int CS11_MODE = 9;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("BluetoothAudioCheck: " + message);
    }

    private static final class Phone extends Binder {
        static final String A2DP = "ecarx.bluetooth.IBluetoothA2dp", PEER = "12:34:56:78:9A:BC";
        final PlaybackService player;
        volatile boolean playing = true, call, wrongRoute;
        volatile int opens, plays, pauses, blocked, closes;
        volatile boolean bound, slow, rejectPause, afterUnbind;
        volatile CountDownLatch stalled;
        volatile int releases;
        volatile IBinder listener;

        Phone(PlaybackService p) { player = p; attachInterface(null, A2DP); }

        @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags)
                throws RemoteException {
            if (code == INTERFACE_TRANSACTION) return super.onTransact(code, in, out, flags);
            if (!bound && slow) {
                afterUnbind = true;
                throw new RemoteException("A2DP unbound");
            }
            in.enforceInterface(A2DP);
            out.writeNoException();
            switch (code) {
                case 3: out.writeInt(1); out.writeInt(1); out.writeString(PEER); break;
                case 8:
                    check(in.readInt() == 1 && PEER.equals(in.readString()), "wrong peer");
                    out.writeInt(playing ? 1 : 0);
                    break;
                case 9:
                    int command = in.readInt();
                    if (command == 0) { playing = true; plays++; }
                    else if (command == 2) {
                        pauses++;
                        if (rejectPause) throw new RemoteException("AVRCP unavailable");
                        playing = false;
                    }
                    else throw new AssertionError("unexpected command " + command);
                    out.writeInt(1);
                    break;
                case 10: case 11: case 12: out.writeInt(1); break;
                case 13:
                    boolean busy = call;
                    out.writeInt(busy ? 1 : 0);
                    if (busy) blocked++;
                    break;
                case 14: listener = in.readStrongBinder(); break;
                case 15:
                    check(listener == in.readStrongBinder(), "wrong callback");
                    listener = null;
                    releases++;
                    break;
                case 16:
                    if (call || !player.hasFocus || Looper.myLooper() == Looper.getMainLooper())
                        wrongRoute = true;
                    opens++;
                    break;
                case 17:
                    if (stalled != null) {
                        try { check(stalled.await(7, TimeUnit.SECONDS), "no handoff timeout"); }
                        catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
                    }
                    if (slow) {
                        check(Looper.myLooper() != Looper.getMainLooper(), "A2DP close blocked UI");
                        SystemClock.sleep(480);
                    }
                    closes++;
                    break;
                default: throw new AssertionError("unexpected Bluetooth command " + code);
            }
            return true;
        }

        // Deliver to the registered receiver directly, without broadcasting to other apps.
        void report() throws Exception {
            BroadcastReceiver receiver = (BroadcastReceiver)read(player.bluetooth, "playbackEvents");
            receiver.onReceive(player, new Intent("ecarx.bluetooth.service.a2dp.avrcp_action_"
                    + (playing ? "play" : "pause")));
        }
    }

    /** The fallback can only ask whether a call is active. It must not reopen the route. */
    private static final class CallProbe extends Binder {
        volatile ServiceConnection connection;
        volatile int binds, unbinds, queries, busyReplies;
        volatile boolean busy;
        volatile CountDownLatch stalled;

        CallProbe() { attachInterface(null, Phone.A2DP); }

        @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) {
            check(code == 13, "invalid call probe transaction " + code);
            check(Looper.myLooper() != Looper.getMainLooper(), "call probe blocked UI");
            in.enforceInterface(Phone.A2DP);
            check(in.dataAvail() == 0, "unexpected call probe arguments");
            CountDownLatch wait = stalled;
            queries++;
            if (wait != null) {
                try { check(wait.await(7, TimeUnit.SECONDS), "call probe was not cancelled"); }
                catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
            }
            boolean active = busy;
            out.writeNoException();
            out.writeInt(active ? 1 : 0);
            if (active) busyReplies++;
            return true;
        }
    }

    private static final class Car extends ContextWrapper {
        static final ComponentName A2DP = new ComponentName(
                "ecarx.bluetooth.service", "ecarx.bluetooth.service.a2dp.A2dpService");
        final Phone phone;
        final CallProbe probe = new CallProbe();
        ServiceConnection receiver;
        volatile boolean earlyFocus, rejectFocus;
        volatile int unbinds, returning, requests, denials;
        volatile int mode = AudioManager.MODE_NORMAL;
        Car(Context base, PlaybackService p) { super(base); phone = new Phone(p); }
        @Override public Context getApplicationContext() { return this; }
        @Override public boolean bindService(Intent intent, ServiceConnection connection, int flags) {
            ComponentName component = intent.getComponent();
            if ("com.ecarx.multimedia".equals(component.getPackageName())) return false;
            check(A2DP.equals(component), "binding " + component);
            if (returning > 0 && mode == CS11_MODE && denials == 3) {
                check(!phone.bound && probe.connection == null && connection != receiver, "duplicate call probe");
                probe.binds++;
                probe.connection = connection;
                new Handler(Looper.getMainLooper()).post(() -> connection.onServiceConnected(component, probe));
                return true;
            }
            check(returning == 0 && !phone.bound, "unexpected receiver binding");
            receiver = connection;
            phone.bound = true;
            new Handler(Looper.getMainLooper()).post(() -> connection.onServiceConnected(component, phone));
            return true;
        }
        @Override public void unbindService(ServiceConnection connection) {
            if (connection == probe.connection) {
                probe.connection = null;
                probe.unbinds++;
                return;
            }
            check(connection == receiver && phone.bound, "unknown receiver unbind");
            phone.bound = false;
            unbinds++;
        }
    }

    private static void exercise(Instrumentation ins, PlaybackService p, Car car) throws Exception {
        Phone phone = car.phone;
        ui(ins, () -> { MusicSources.select(p, "bluetooth"); return null; });
        await("phone started, receive enabled", () -> phone.opens > 0
                && ui(ins, () -> p.isPlaying() && p.hasFocus && p.player == null));
        // Let both duplicate reports run to completion before pause can cancel any queued work.
        CountDownLatch drained = new CountDownLatch(1);
        ui(ins, () -> {
            phone.report();
            phone.report();
            p.bluetooth.worker.post(drained::countDown);
            return null;
        });
        check(drained.await(5, TimeUnit.SECONDS), "phone events blocked");
        check(phone.opens == 1 && phone.plays == 0 && !phone.wrongRoute, "duplicate phone play");

        ui(ins, () -> { p.pause(); return null; });
        await("AVRCP pause", () -> phone.pauses == 1);
        phone.call = true;
        ui(ins, () -> { phone.report(); p.play(); return null; });
        await("in-call check", () -> phone.blocked > 0);
        check(phone.opens == 1 && phone.plays == 0, "call interrupted");
        phone.call = false;
        ui(ins, () -> { p.play(); return null; });
        await("manual play", () -> phone.plays == 1);
        ui(ins, () -> {
            phone.report();
            check(p.hasFocus && p.isPlaying(), "manual focus");
            MusicSources.select(p, "cloud");
            check(!p.isBluetooth() && !p.hasFocus, "source switch");
            return null;
        });
        await("A2DP cleanup", () -> phone.closes == 1 && phone.listener == null && !phone.bound);
        check(phone.opens == 2 && phone.plays == 1 && !phone.wrongRoute, "manual route");
    }

    public static void run(Instrumentation ins) throws Exception { run(ins, false); }
    public static void runReturn(Instrumentation ins) throws Exception { run(ins, true); }

    private static void seed(Context c, String file, String id) throws Exception {
        JSONObject song = new JSONObject().put("id", id).put("name", "silent " + id).put("duration", 16000);
        JSONObject queue = new JSONObject().put("index", 0).put("items", new JSONArray().put(song));
        try (FileOutputStream out = c.openFileOutput(file, Context.MODE_PRIVATE)) {
            out.write(queue.toString().getBytes("UTF-8"));
        }
    }

    private static final class Qq extends NativeApi {
        final String url;
        Qq(Context c, String url) { super(c, null); this.url = url; }
        @Override JSONObject request(String method, String path) throws Exception {
            check("GET".equals(method), "QQ mutation");
            if (path.endsWith("/presentation")) return new JSONObject().put("lines", new JSONArray());
            if (path.contains("/81001/url?quality=")) return new JSONObject().put("url", url)
                    .put("format", "wav").put("quality", "standard");
            throw new IOException("Unexpected QQ path " + path);
        }
    }

    private static final class Net extends MusicNetTransport {
        final String url;
        Net(Context c, String url) { super(c); this.url = url; }
        @Override Reply call(String uri, JSONObject data, String mode, String cookie,
                             int timeout, boolean mutation) throws Exception {
            check(!mutation && cookie.isEmpty(), "unexpected session");
            JSONObject body = new JSONObject().put("code", 200);
            if (uri.equals("/api/song/enhance/player/url/v1") && "[82002]".equals(data.optString("ids")))
                body.put("data", new JSONArray().put(new JSONObject().put("url", url)
                        .put("type", "wav").put("br", 256000).put("level", "standard")));
            else if (uri.equals("/api/song/lyric")) body.put("nolyric", true);
            else if (uri.equals("/api/v3/song/detail")) body.put("songs", new JSONArray());
            else throw new IOException("Unexpected NetEase path " + uri);
            return new Reply(body, "");
        }
    }

    private static int position(AsyncPlayer player, boolean playing) throws Exception {
        FutureTask<Integer> sample = new FutureTask<>(() -> {
            MediaPlayer media = (MediaPlayer)read(player, "media");
            check(media != null && media.isPlaying() == playing, "decoder playing expected " + playing);
            return media.getCurrentPosition();
        });
        check(player.worker.post(sample), "closed decoder");
        return sample.get(5, TimeUnit.SECONDS);
    }

    private static void roundTrip(Instrumentation ins, PlaybackService p, Car car,
                                  String target, String id, int mode, boolean rejectFocus) throws Exception {
        int round = car.unbinds + 1;
        Phone phone = car.phone;
        CallProbe probe = car.probe;
        int bindings = probe.binds, queries = probe.queries;
        phone.slow = true;
        phone.playing = true;
        phone.rejectPause = round == 2;
        ui(ins, () -> {
            p.onStartCommand(new Intent("selectSource").putExtra("source", "bluetooth"), 0, 1);
            return null;
        });
        await("phone playback " + target, () -> phone.opens >= round
                && ui(ins, () -> p.isBluetooth() && p.hasFocus && p.isPlaying() && p.player == null));
        check(probe.connection == null && probe.unbinds == bindings, "call probe leaked after source switch");
        AudioManager.OnAudioFocusChangeListener stale = ui(ins, () ->
                (AudioManager.OnAudioFocusChangeListener)read(p.channel.focus, "listener"));
        ui(ins, () -> {
            car.mode = mode;
            car.rejectFocus = rejectFocus;
            car.requests = car.denials = 0;
            car.returning = round;
            if (round == 5) {
                // The setting is already online but a Bluetooth controller is still attached.
                Api.prefs(p).edit().putString("playbackSource", target).apply();
            } else {
                p.onStartCommand(new Intent("selectSource").putExtra("source", target), 0, 2);
            }
            p.onStartCommand(new Intent("toggle"), 0, 3);
            check(!p.isBluetooth() && target.equals(MusicAccount.source(p)) && p.current() != null
                    && id.equals(p.current().id), "wrong queue " + target);
            stale.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN);
            check(!p.hasFocus && p.wantsPlay, "late Bluetooth gain");
            return null;
        });
        await("A2DP unbind " + target, () -> car.unbinds >= round);
        check(!phone.afterUnbind && !phone.bound && phone.closes == round && phone.releases == round
                && phone.listener == null && phone.pauses == round, "incomplete handoff " + target
                + " pause=" + phone.pauses + " close=" + phone.closes + " unregister=" + phone.releases);
        await("online playback " + target + " mode=" + mode, () -> ui(ins, () -> {
            check(p.wantsPlay, "playback stopped " + target + " mode=" + mode
                    + " focus requests=" + car.requests + " state=" + p.state);
            return p.isPlaying() && p.position() > 350;
        }));
        AsyncPlayer player = ui(ins, () -> {
            stale.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS);
            check(p.hasFocus != rejectFocus && p.wantsPlay && p.current() != null && id.equals(p.current().id),
                    "source or focus " + target);
            check(p.audio.getMode() == mode && car.requests == (rejectFocus ? 3 : 1)
                    && car.denials == (rejectFocus ? 3 : 0), "unexpected mode or focus count");
            check(MusicFocus.report().contains("已关闭接收")
                    && MusicFocus.report().contains(rejectFocus ? "兼容播放" : "已获得"), "diagnostic state");
            return p.player;
        });
        int a = position(player, true);
        Thread.sleep(450);
        int b = position(player, true);
        check(b > a + 120 && !car.earlyFocus && !phone.wrongRoute && phone.plays == 0
                && phone.opens == round && car.unbinds == round, "focus order or playback " + target);
        Log.i("BluetoothAudioCheck", "round " + round + " " + target + " pauseFailed=" + phone.rejectPause
                + " mode=" + mode + " requests=" + car.requests + " denials=" + car.denials
                + " closed and unbound before cloud focus, native ms " + a + " -> " + b);
        if (mode == CS11_MODE && rejectFocus) {
            check(probe.queries > queries && probe.binds == bindings + 1 && probe.connection != null,
                    "missing call probe during fallback");
            if ("cloud".equals(target)) callInterruptsFallback(ins, p, car, player);
        } else check(probe.binds == bindings, "call probe used outside mode 9 fallback");
        car.returning = 0;
        // Leave mode 9 active for the next source change to test teardown on switch.
        if (probe.connection == null) car.mode = AudioManager.MODE_NORMAL;
    }

    private static void callInterruptsFallback(Instrumentation ins, PlaybackService p, Car car,
                                                AsyncPlayer player) throws Exception {
        CallProbe probe = car.probe;
        int binds = probe.binds;
        probe.busy = true;
        await("call pauses fallback", () -> probe.busyReplies > 0 && probe.connection == null
                && ui(ins, () -> !p.isPlaying() && !p.wantsPlay && !p.hasFocus));
        check(probe.binds == binds && probe.unbinds == binds, "call probe not reused and released");
        int paused = position(player, false);
        int replies = probe.busyReplies;
        ui(ins, () -> { car.requests = car.denials = 0; p.toggle(); return null; });
        await("call blocks new fallback", () -> probe.busyReplies > replies && probe.connection == null
                && ui(ins, () -> !p.isPlaying() && !p.wantsPlay && !p.hasFocus));
        check(car.requests == 3 && car.denials == 3 && probe.binds == binds + 1 && probe.unbinds == binds + 1
                && Math.abs(position(player, false) - paused) < 120, "manual fallback during call");
        probe.busy = false;

        // A lost connection must fail closed even if a pending check later reports idle.
        int queries = probe.queries;
        probe.stalled = new CountDownLatch(1);
        try {
            ui(ins, () -> { car.requests = car.denials = 0; p.toggle(); return null; });
            await("pending call query", () -> probe.queries > queries);
            ui(ins, () -> {
                check(!p.isPlaying() && probe.connection != null, "started without call status");
                probe.connection.onServiceDisconnected(Car.A2DP);
                return null;
            });
            await("disconnected call probe", () -> probe.connection == null
                    && ui(ins, () -> !p.isPlaying() && !p.wantsPlay && !p.hasFocus));
        } finally {
            probe.stalled.countDown();
            probe.stalled = null;
        }
        Thread.sleep(450);
        check(probe.binds == binds + 2 && probe.unbinds == binds + 2 && car.denials == 3
                && Math.abs(position(player, false) - paused) < 120, "late call status restarted playback");
        int beforeTimeout = probe.queries;
        probe.stalled = new CountDownLatch(1);
        try {
            ui(ins, () -> { car.requests = car.denials = 0; p.toggle(); return null; });
            await("timed out waiting for call status", () -> probe.unbinds == binds + 3
                    && ui(ins, () -> !p.wantsPlay && !p.isPlaying()
                    && MusicFocus.report().contains("无法确认蓝牙通话状态")));
            ui(ins, () -> { car.requests = car.denials = 0; p.toggle(); return null; });
            await("still busy on second attempt", () -> probe.unbinds == binds + 4
                    && ui(ins, () -> !p.wantsPlay && !p.isPlaying()));
            check(probe.queries == beforeTimeout + 1 && probe.connection == null, "queued more stalled queries");
        } finally {
            probe.stalled.countDown();
            probe.stalled = null;
        }
        Thread.sleep(400);
        check(Math.abs(position(player, false) - paused) < 120, "late reply after timeout");
        Log.i("BluetoothAudioCheck", "mode 9 call pause, blocked manual retry, lost probe, timeout and late reply passed");
    }

    private static void cancelWhileClosing(Instrumentation ins, PlaybackService p, Car car) throws Exception {
        int round = car.unbinds + 1;
        Phone phone = car.phone;
        phone.playing = true;
        phone.slow = false;
        phone.stalled = new CountDownLatch(1);
        try {
            ui(ins, () -> { MusicSources.select(p, "bluetooth"); return null; });
            await("phone before stuck close", () -> phone.opens == round && ui(ins, () -> p.hasFocus));
            ui(ins, () -> {
                MusicSources.select(p, "cloud");
                p.toggle();
                return null;
            });
            await("ready while waiting", () -> ui(ins, () -> "正在退出蓝牙…".equals(p.state)));
            ui(ins, () -> { p.pause(); return null; });
            await("unbind despite stuck close", () -> !phone.bound);
            check(ui(ins, () -> !p.hasFocus && !p.isPlaying() && !p.wantsPlay
                    && MusicFocus.report().contains("关闭接收超时")), "cancelled playback restarted");
            ui(ins, () -> { p.toggle(); return null; });
            await("explicit retry after timeout", () -> ui(ins, () -> p.hasFocus && p.isPlaying() && p.position() > 350));
        } finally {
            phone.stalled.countDown();
        }
        await("late close", () -> phone.closes == round);
        Thread.sleep(350);
        check(ui(ins, () -> p.isPlaying() && p.hasFocus && !p.isBluetooth()), "late close stopped new song");
        Log.i("BluetoothAudioCheck", "stalled close, cancel while waiting, manual retry and late completion passed");
    }

    private static void run(Instrumentation ins, boolean returning) throws Exception {
        Context c = ins.getTargetContext();
        check(Build.VERSION.SDK_INT == 19 && ("ranchu".equals(Build.HARDWARE)
                || "goldfish".equals(Build.HARDWARE)) && "cn.lightroad.home".equals(c.getPackageName())
                && !running(c) && !c.getSharedPreferences("qq-session", 0).contains("credential")
                && !c.getSharedPreferences("native-session", 0).contains("cookie")
                && !c.getFileStreamPath("queue.json").exists()
                && !c.getFileStreamPath("queue-netease.json").exists(), "empty KitKat emulator required");
        SharedPreferences prefs = Api.prefs(c);
        Map<String, ?> before = prefs.getAll();
        SharedPreferences session = c.getSharedPreferences("native-session", 0);
        Map<String, ?> beforeSession = session.getAll();
        Field qq = field(NativeApi.class, "instance"), net = field(MusicNetApi.class, "instance");
        if (returning) check(qq.get(null) == null && net.get(null) == null, "fresh process");
        Intent intent = new Intent(c, PlaybackService.class);
        class Binding implements ServiceConnection {
            final CountDownLatch ready = new CountDownLatch(1);
            IBinder binder;
            public void onServiceConnected(ComponentName n, IBinder b) { binder = b; ready.countDown(); }
            public void onServiceDisconnected(ComponentName n) {}
        }
        Binding link = new Binding();
        boolean bound = false;
        try (NetMediaCheck.WavServer wav = returning ? new NetMediaCheck.WavServer() : null) {
            if (returning) {
                wav.start();
                seed(c, "queue.json", "81001");
                seed(c, "queue-netease.json", "82002");
                synchronized (NativeApi.class) { qq.set(null, new Qq(c, wav.url())); }
                synchronized (MusicNetApi.class) { net.set(null, new MusicNetApi(c, new Net(c, wav.url()))); }
            }
            check(prefs.edit().putString("playbackSource", "cloud").remove("forceMedia").putBoolean("autoPlay", false).commit(),
                    "fixture preferences");
            bound = c.bindService(intent, link, Context.BIND_AUTO_CREATE);
            check(bound && link.ready.await(12, TimeUnit.SECONDS), "playback binding");
            PlaybackService p = (PlaybackService)link.binder.getClass().getMethod("get").invoke(link.binder);
            Field base = field(ContextWrapper.class, "mBase"), audio = field(AudioManager.class, "sService");
            Car car = new Car((Context)base.get(p), p);
            check(p.audio.getMode() == AudioManager.MODE_NORMAL, "audio mode");
            Object system = audio.get(null);
            try {
                ui(ins, () -> {
                    base.set(p, car);
                    // Reject mode and volume writes in the test process before they reach Android.
                    audio.set(null, Proxy.newProxyInstance(BluetoothAudioCheck.class.getClassLoader(),
                            new Class<?>[]{audio.getType()},
                            (proxy, method, args) -> {
                                String name = method.getName();
                                int round = car.returning;
                                if (name.equals("setMode")) throw new AssertionError("audio mode write");
                                if (name.equals("getMode") && car.mode == CS11_MODE) return CS11_MODE;
                                if (round > 0 && name.equals("requestAudioFocus")) {
                                    car.requests++;
                                    if (car.phone.bound || car.phone.closes < round
                                            || car.phone.releases < round || car.unbinds < round)
                                        car.earlyFocus = true;
                                    if (car.rejectFocus) {
                                        car.denials++;
                                        return AudioManager.AUDIOFOCUS_REQUEST_FAILED;
                                    }
                                }
                                if (name.contains("Volume") && (name.startsWith("adjust") || name.startsWith("set")))
                                    throw new AssertionError("volume write " + name);
                                try { return method.invoke(system, args); }
                                catch (InvocationTargetException e) { throw e.getCause(); }
                            }));
                    return null;
                });
                if (returning) {
                    roundTrip(ins, p, car, "cloud", "81001", AudioManager.MODE_NORMAL, false);
                    roundTrip(ins, p, car, "netease", "82002", AudioManager.MODE_NORMAL, false);
                    roundTrip(ins, p, car, "netease", "82002", AudioManager.MODE_NORMAL, true);
                    roundTrip(ins, p, car, "cloud", "81001", AudioManager.MODE_NORMAL, true);
                    roundTrip(ins, p, car, "cloud", "81001", AudioManager.MODE_NORMAL, false);
                    roundTrip(ins, p, car, "cloud", "81001", CS11_MODE, false);
                    roundTrip(ins, p, car, "netease", "82002", CS11_MODE, false);
                    roundTrip(ins, p, car, "netease", "82002", CS11_MODE, true);
                    roundTrip(ins, p, car, "cloud", "81001", CS11_MODE, true);
                    cancelWhileClosing(ins, p, car);
                    check(wav.requests >= 9, "no local audio");
                } else exercise(ins, p, car);
            } finally {
                ui(ins, () -> {
                    try { p.stopPlayback(); }
                    finally { audio.set(null, system); base.set(p, car.getBaseContext()); }
                    return null;
                });
            }
        } finally {
            try {
                if (bound) c.unbindService(link);
                c.stopService(intent);
                await("service shutdown", () -> !running(c));
                if (returning) {
                    ThreadPoolExecutor pool = (ThreadPoolExecutor)Api.POOL;
                    await("offline callbacks", () -> pool.getActiveCount() == 0 && pool.getQueue().isEmpty());
                    ins.waitForIdleSync();
                }
            } finally {
                boolean clean = restore(prefs, before, "autoPlay", "playbackSource", "lastCloudSource", "forceMedia");
                if (returning) {
                    synchronized (NativeApi.class) { qq.set(null, null); }
                    synchronized (MusicNetApi.class) { net.set(null, null); }
                    for (String file : new String[]{"queue.json", "queue-netease.json"})
                        clean &= !c.getFileStreamPath(file).exists() || c.deleteFile(file);
                    clean &= restore(session, beforeSession, "device");
                }
                check(clean, "restore");
            }
        }
        if (!returning) Log.i("BluetoothAudioCheck", "phone 1 open / 0 play, manual 1 open / 1 play, call, release, volume OK");
    }

}
