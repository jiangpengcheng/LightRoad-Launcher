package io.github.yuntumusic.qq;

import android.os.RemoteException;

/** When XCMedia is absent, a phone may already be playing before the launcher connects. */
final class MusicBluetooth {
    private MusicBluetooth() {}

    // Both the binding and the audio route outlive a stopped PlaybackService.
    // Serialize the last part of the handoff on the main thread across service instances.
    private static int closing;
    private static MusicFocus waiting;
    static String lastClose = "未切出蓝牙";

    static boolean defer(MusicFocus request) {
        if (closing == 0) return false;
        waiting = request;
        return true;
    }

    static void cancel(MusicFocus request) {
        if (waiting == request) waiting = null;
    }

    static void finish(BluetoothSource source, boolean pausePhone) {
        if (!source.bound) return;
        closing++;
        lastClose = "正在关闭接收";
        Shutdown job = new Shutdown(source, pausePhone);
        // Never block the main thread on a vendor binder, even when the phone disappears.
        source.main.postDelayed(job, 1500);
        if (!source.worker.post(job::clean)) job.run();
    }

    private static final class Shutdown implements Runnable {
        private final BluetoothSource source;
        private final boolean pausePhone;
        private volatile boolean finished;
        private volatile String result;

        Shutdown(BluetoothSource source, boolean pausePhone) {
            this.source = source;
            this.pausePhone = pausePhone;
        }

        private Object send(int code, Object arg) {
            if (finished) return null;
            try { return source.call(code, arg, true); }
            catch (RemoteException | RuntimeException unavailable) { return null; }
        }

        void clean() {
            String message = "未连接手机";
            try {
                if (pausePhone && source.remote != null && !source.peer.isEmpty()) {
                    // Never pause a different phone. AVRCP can reject PAUSE even while
                    // the receiver is open, so close A2DP independently of its result.
                    if (source.peer.equals(send(3, null))) {
                        send(9, Integer.valueOf(2));
                        if (!finished) {
                            source.call(17, null, true);
                            message = "已关闭接收";
                        }
                    } else message = "手机已切换或断开";
                }
            } catch (RemoteException | RuntimeException failed) {
                message = "关闭接收失败";
            } finally {
                if (source.remote != null && source.callback != null) send(15, source.callback);
                source.callback = source.remote = null;
                result = message;
                source.main.post(this);
            }
        }

        @Override public void run() {
            if (finished) return;
            finished = true;
            source.main.removeCallbacks(this);
            try { source.context.unbindService(source.connection); }
            catch (RuntimeException ignored) {}
            source.bound = false;
            lastClose = result == null ? "关闭接收超时" : result;
            if (--closing == 0 && waiting != null) {
                MusicFocus next = waiting;
                waiting = null;
                next.run();
            }
        }
    }

    static boolean phoneStarted(PlaybackService service) {
        if (!service.acquireFocus()) return false;
        final BluetoothSource source = service.bluetooth;
        if (!MusicAccount.legacyAudio() || !source.ready()) return true;
        final int epoch = source.epoch, command = source.controlVersion;
        // Use the same serialized CS11 worker as the existing local Play action. An
        // incoming status needs only the receive switch, never a second AVRCP Play.
        source.worker.post(() -> {
            if (!current(source, epoch, command)) return;
            try {
                String peer = source.peer;
                if (peer.isEmpty() || !peer.equals(source.call(3, null, false))
                        || !Boolean.TRUE.equals(source.call(10, null, false))
                        || !Boolean.FALSE.equals(source.call(13, null, false))
                        || !current(source, epoch, command)) return;
                source.call(16, null, false);
            } catch (RemoteException | RuntimeException unavailable) {
                // A status update is advisory. Leave the existing phone session alone.
            }
        });
        return true;
    }

    private static boolean current(BluetoothSource source, int epoch, int command) {
        return !source.closed && source.epoch == epoch && source.controlVersion == command;
    }

    static boolean mediaKeys(PlaybackService service) {
        return MusicAccount.legacyAudio() && service.hasFocus && !service.bluetoothFocusSuppressed
                && service.bluetooth != null && service.bluetooth.ready() && !service.bluetooth.usesOriginalPlayer();
    }
}
