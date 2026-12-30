package io.github.yuntumusic.qq;

import android.content.Context;
import android.media.AudioManager;
import android.os.SystemClock;
import android.telephony.TelephonyManager;
import java.lang.ref.WeakReference;

/** Main-thread focus policy for the built-in online player. Bluetooth owns its own route. */
final class MusicFocus implements Runnable {
    private final PlaybackService service;
    private AsyncPlayer pending;
    private int ticket, attempts;
    private boolean userSession, withoutFocus;
    private Session listener;
    private MusicCallCheck calls;
    private static WeakReference<MusicFocus> current = new WeakReference<>(null);
    private static String lastRequest = "本次未申请";
    private static String lastStart;
    // Observed after leaving Bluetooth on CS11. Its OEM meaning is undocumented.
    private static final int CS11_MODE = 9;

    MusicFocus(PlaybackService service) {
        this.service = service;
        current = new WeakReference<>(this);
    }

    void destroy() {
        cancel();
        if (current.get() == this) current.clear();
    }

    // On-demand snapshot only. No polling, song metadata, peer address or disk writes.
    static String report() {
        MusicFocus f = current.get();
        String player = "服务未运行", focus = "无";
        if (f != null) {
            PlaybackService p = f.service;
            player = (p.isBluetooth() ? "蓝牙" : "在线") + " · "
                    + (p.isPlaying() ? "播放中" : p.wantsPlay ? "准备中" : "未播放");
            focus = f.withoutFocus ? "兼容播放" : p.resumeOnFocus ? "暂时让出"
                    : p.hasFocus ? "已获得" : f.pending != null ? "等待中" : "无";
        }
        return "\n播放器　" + player + "\n音频焦点　" + focus
                + "\n上次申请　" + lastRequest + "\n在线启动　" + (lastStart == null ? "本次未尝试" : "模式 " + lastStart)
                + "\n蓝牙退出　" + MusicBluetooth.lastClose;
    }

    private final class Session implements AudioManager.OnAudioFocusChangeListener {
        private final boolean bluetooth = service.isBluetooth();

        @Override public void onAudioFocusChange(int change) {
            if (this != listener || bluetooth != service.isBluetooth()) return;
            service.onAudioFocusChange(change);
            if (change == AudioManager.AUDIOFOCUS_LOSS && this == listener) release(service);
        }
    }

    static int request(AudioManager audio, PlaybackService service, int stream, int duration) {
        MusicFocus focus = service.channel.focus;
        release(service);
        Session next = focus.new Session();
        focus.listener = next;
        int result = AudioManager.AUDIOFOCUS_REQUEST_FAILED;
        try {
            result = audio.requestAudioFocus(next, stream, duration);
            return result;
        } finally {
            lastRequest = (next.bluetooth ? "蓝牙" : "在线")
                    + (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ? " · 获准" : " · 被拒绝");
            if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) release(service);
        }
    }

    static void release(PlaybackService service) {
        service.hasFocus = false;
        if (service.channel == null) return;
        MusicFocus focus = service.channel.focus;
        // A transient loss can clear hasFocus while Android still retains the listener.
        Session previous = focus.listener;
        focus.listener = null;
        if (previous == null) return;
        try { service.audio.abandonAudioFocus(previous); }
        catch (RuntimeException ignored) {}
    }

    static void manual(PlaybackService service, boolean manual) {
        if (manual) manual(service);
    }

    static void manual(PlaybackService service) {
        MusicSources.align(service);
        if (service.channel != null && !service.isBluetooth()) service.channel.focus.userSession = true;
    }

    static void start(PlaybackService service) {
        MusicFocus focus = service.channel.focus;
        if (!focus.ready() || focus.pending == service.player && focus.ticket == service.generation) return;
        focus.clearRequest();
        focus.ticket = service.generation;
        focus.pending = service.player;
        focus.run();
    }

    private boolean ready() {
        return !service.stopped && !service.isBluetooth() && service.wantsPlay && service.ready
                && service.player != null && !service.player.closed;
    }

    private int mode() {
        try {
            return service.audio.getMode();
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    private String blocked(int mode) {
        if (mode == AudioManager.MODE_NORMAL) return null;
        if (mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL
                || mode == AudioManager.MODE_IN_COMMUNICATION) return "响铃或通话中，稍后再试";
        if (mode != CS11_MODE || !MusicAccount.legacyAudio()) return "音频模式不可用";
        if (!userSession) return "请手动点播放";
        try {
            if (service.audio.isBluetoothScoOn()) return "蓝牙语音占用";
            TelephonyManager phone = (TelephonyManager)service.getSystemService(Context.TELEPHONY_SERVICE);
            if (phone != null && phone.getCallState() != TelephonyManager.CALL_STATE_IDLE)
                return "响铃或通话中，稍后再试";
        } catch (RuntimeException unavailable) {
            return "无法确认语音状态";
        }
        return null;
    }

    private boolean allowed() {
        return userSession && MusicAccount.legacyAudio()
                && Api.prefs(service).getBoolean(MusicAccount.FORCE_MEDIA, true);
    }

    private void stopCallCheck() {
        if (calls != null) calls.close();
        calls = null;
    }

    private void clearRequest() {
        stopCallCheck();
        MusicBluetooth.cancel(this);
        if (pending != null) service.handler.removeCallbacks(this);
        pending = null;
        attempts = 0;
        withoutFocus = false;
    }

    void cancel() {
        userSession = false;
        clearRequest();
    }

    // Also called by the existing media tick. A player refused focus may never receive
    // a loss callback when the head unit switches to its phone or communication mode.
    void update(boolean stopped) {
        if (service.isBluetooth() && !service.bluetooth.ready() && service.hasFocus
                && !service.bluetooth.usesOriginalPlayer()) service.releaseFocus();
        if (stopped || service.isBluetooth() || (!service.wantsPlay && !service.resumeOnFocus)) {
            cancel();
        } else if (!ready() || ticket != service.generation) {
            clearRequest();
        } else if (withoutFocus) {
            if (service.hasFocus) {
                withoutFocus = false;
                stopCallCheck();
                return;
            }
            int mode = mode();
            String reason = blocked(mode);
            if (reason == null && !allowed()) reason = "强制播放已关闭";
            if (reason == null && mode == CS11_MODE && calls == null) reason = "模式变化，请手动播放";
            if (reason != null) {
                lastStart = mode + " · " + reason;
                service.pause();
                return;
            }
            if (mode != CS11_MODE) stopCallCheck();
            else calls.refresh();
            if ("正在播放".equals(service.state)) service.state = "兼容播放";
        }
    }

    @Override public void run() {
        if (pending == null || pending != service.player || ticket != service.generation || !ready()) {
            clearRequest();
            return;
        }
        if (MusicBluetooth.defer(this)) {
            service.state = "正在退出蓝牙…";
            service.changed();
            return;
        }
        int mode = mode();
        String reason = blocked(mode);
        if (reason != null) {
            refuse(mode, reason);
            return;
        }
        boolean granted;
        try {
            granted = service.acquireFocus();
        } catch (RuntimeException denied) {
            // A vendor media-button registration may fail after focus was granted.
            granted = service.hasFocus;
        }
        if (!granted && ++attempts < 3) {
            service.state = "正在请求音频焦点…";
            service.handler.postDelayed(this, attempts == 1 ? 200L : 500L);
            service.changed();
            return;
        }
        if (!granted && !allowed()) {
            refuse(mode, "未取得音频焦点，请手动点播放重试");
            return;
        }
        if (!granted && mode == CS11_MODE) {
            // No focus means no interruption callbacks. Ask the car about hands-free
            // calls before starting, then reuse the normal media tick until paused.
            lastStart = mode + " · 检查蓝牙通话";
            service.state = "正在检查蓝牙通话…";
            calls = new MusicCallCheck(service.getApplicationContext(), service.handler, this);
            calls.open();
            return;
        }
        startDecoder(granted, mode);
    }

    void callResult(MusicCallCheck source, String reason) {
        if (source != calls) return;
        if (!ready() || ticket != service.generation || (!withoutFocus && pending != service.player)) {
            clearRequest();
            return;
        }
        int mode = mode();
        if (mode == AudioManager.MODE_NORMAL) stopCallCheck();
        if (reason == null) reason = blocked(mode);
        if (reason == null && !allowed()) reason = "强制播放已关闭";
        if (reason != null) {
            if (withoutFocus) {
                lastStart = mode + " · " + reason;
                service.pause();
            } else refuse(mode, reason);
        } else if (!withoutFocus) startDecoder(false, mode);
    }

    private void startDecoder(boolean granted, int mode) {
        // A KitKat OEM may reject GAIN even after the media stream is available.
        // Start only our prepared player. Never fake a grant, unmute or change routing.
        pending = null;
        attempts = 0;
        withoutFocus = !granted;
        lastStart = mode + (granted ? " · 已获焦点" : " · 兼容播放");
        service.lastProgressAt = SystemClock.elapsedRealtime();
        service.state = granted ? "正在启动播放…" : "正在尝试兼容播放…";
        service.player.start();
        service.changed();
    }

    private void refuse(int mode, String status) {
        lastStart = mode + " · " + status;
        cancel();
        service.wantsPlay = false;
        service.state = status;
        service.changed();
    }
}
