package io.github.yuntumusic.qq;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;

/** Read-only CS11 call status for manual, unfocused playback in OEM mode 9.
 * No media callback, phone control or receiver activation. All state lives on main. */
final class MusicCallCheck implements ServiceConnection, Runnable {
    private static final String UNAVAILABLE = "无法确认蓝牙通话状态";
    // Main thread only. A timed-out Binder call cannot be interrupted. Don't let
    // repeated taps occupy the remaining music workers while it is blocked.
    private static boolean inFlight;
    private final Context app;
    private final Handler main;
    private MusicFocus owner;
    private IBinder remote;
    private boolean bound, querying;
    private long next;

    MusicCallCheck(Context app, Handler main, MusicFocus owner) {
        this.app = app;
        this.main = main;
        this.owner = owner;
    }

    void open() {
        Intent intent = new Intent().setClassName("ecarx.bluetooth.service",
                "ecarx.bluetooth.service.a2dp.A2dpService");
        main.postDelayed(this, 1500);
        try { bound = app.bindService(intent, this, Context.BIND_AUTO_CREATE); }
        catch (RuntimeException ignored) {}
        if (!bound) run();
    }

    @Override public void onServiceConnected(ComponentName name, IBinder service) {
        if (owner == null) return;
        remote = service;
        refresh();
    }

    @Override public void onServiceDisconnected(ComponentName name) { run(); }

    // Bind/query timeout or disconnect. A late answer belongs to the closed session.
    @Override public void run() {
        if (owner != null) owner.callResult(this, UNAVAILABLE);
    }

    void refresh() {
        if (owner == null || querying || remote == null || SystemClock.elapsedRealtime() < next) return;
        querying = true;
        next = SystemClock.elapsedRealtime() + 900;
        main.removeCallbacks(this);
        main.postDelayed(this, 1500);
        if (inFlight) {
            main.post(this);
            return;
        }
        inFlight = true;
        IBinder binder = remote;
        Api.POOL.execute(() -> {
            String reason = query(binder);
            main.post(() -> {
                inFlight = false;
                if (owner == null) return;
                main.removeCallbacks(this);
                querying = false;
                owner.callResult(this, reason);
            });
        });
    }

    private static String query(IBinder binder) {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken("ecarx.bluetooth.IBluetoothA2dp");
            if (!binder.transact(13, data, reply, 0)) return UNAVAILABLE;
            reply.readException();
            if (reply.dataAvail() < 4) return UNAVAILABLE;
            return reply.readInt() == 0 ? null : "蓝牙通话中，稍后再试";
        } catch (RemoteException | RuntimeException failed) {
            return UNAVAILABLE;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    void close() {
        owner = null;
        remote = null;
        main.removeCallbacks(this);
        if (bound) {
            bound = false;
            try { app.unbindService(this); }
            catch (RuntimeException ignored) {}
        }
    }
}
