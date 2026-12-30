package io.github.yuntumusic.qq;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Build;
import android.os.SystemClock;
import android.text.StaticLayout;
import android.view.View;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/** Loopback-only artwork and fictional metadata for an empty, disposable emulator. */
public final class CardCheck {
    private final Instrumentation ins;
    private final Activity home;
    private final View board;
    private final Method layout, publish;
    private final boolean frames;

    private CardCheck(Instrumentation ins, Activity home, boolean frames) throws Exception {
        this.ins = ins;
        this.home = home;
        this.frames = frames;
        board = (View)read(home, "board");
        layout = board.getClass().getDeclaredMethod("layoutCards");
        layout.setAccessible(true);
        publish = home.getClassLoader().loadClass("cn.lightroad.home.MusicLink").getMethod("publish", Intent.class);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("CardCheck: " + message);
    }

    private static Object read(Object owner, String name) throws Exception {
        Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private static byte[] image() {
        Bitmap b = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, 256,
                new int[]{0xff392880, 0xffda6298, 0xffffb97c, 0xff7e519b, 0xff181646},
                new float[]{0, .36f, .55f, .66f, 1}, Shader.TileMode.CLAMP));
        c.drawPaint(p);
        p.setShader(null);
        p.setColor(0xffffecc2);
        c.drawCircle(142, 113, 31, p);
        for (int i = 0; i < 24; i++) {
            int y = 146 + i * 4, x = (i * 17) % 27 + 128;
            c.drawRect(x - 26 + i, y, x + 26 - i, y + 2, p);
        }
        for (int x = 0; x < 256; x++) {
            double d = Math.abs(x - 140) / 140.0;
            p.setColor(0xff553366);
            c.drawRect(x, (float)(149 - d * (66 + 11 * Math.sin(x * .073))), x + 1, 145, p);
            p.setColor(0xff211c4f);
            c.drawRect(x, (float)(168 - d * (62 + 15 * Math.sin(x * .065))), x + 1, 151, p);
        }
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, data);
        b.recycle();
        return data.toByteArray();
    }

    private static void respond(ServerSocket server) throws Exception {
        try (Socket s = server.accept()) {
            s.setSoTimeout(3000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "US-ASCII"));
            String header;
            while ((header = in.readLine()) != null && !header.isEmpty()) {}
            byte[] png = image();
            OutputStream out = s.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: " + png.length
                    + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
            out.write(png);
            out.flush();
        }
    }

    private void show(final Intent frame, final boolean three) throws Exception {
        FutureTask<Void> task = new FutureTask<>(new Callable<Void>() {
            public Void call() throws Exception {
                home.getSharedPreferences("road", 0).edit().putBoolean("nav_three", three)
                        .putInt("theme", three ? 1 : 0).apply();
                layout.invoke(board);
                publish.invoke(null, frame);
                board.invalidate();
                return null;
            }
        });
        ins.runOnMainSync(task);
        task.get();
        SystemClock.sleep(350);
        ins.waitForIdleSync();
    }

    // The headless API 19 emulator with -gpu off may skip system composition.
    // Exercise the real home view on the UI thread before inspecting its layouts.
    private Bitmap drawWindow() throws Exception {
        FutureTask<Bitmap> draw = new FutureTask<>(() -> {
            View root = home.getWindow().getDecorView();
            Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(b));
            return b;
        });
        ins.runOnMainSync(draw);
        return draw.get();
    }

    private void screenshot(String name) throws Exception {
        if (!frames) return;
        Bitmap b = drawWindow();
        try (FileOutputStream out = home.openFileOutput("card-" + name + ".png", 0)) {
            check(b.compress(Bitmap.CompressFormat.PNG, 100, out), "screenshot");
        } finally {
            b.recycle();
        }
    }

    private static void verify(StaticLayout layout, String text) {
        check(layout != null && text.equals(layout.getText().toString()), "cue changed");
        int last = layout.getLineCount() - 1;
        check(last >= 1 && layout.getLineEnd(last) == text.length(), "wrap " + text);
        for (int i = 0; i <= last; i++) check(layout.getEllipsisCount(i) == 0, "ellipsis");
    }

    private Object verifyCard(Intent frame) throws Exception {
        drawWindow().recycle();
        Object cache = read(board, "cardLyrics");
        StaticLayout first = (StaticLayout)read(cache, "current");
        verify(first, frame.getStringExtra("line"));
        verify((StaticLayout)read(cache, "following"), frame.getStringExtra("next"));
        check((Float)read(cache, "blockHeight") * (Float)read(cache, "scale")
                <= (Integer)read(cache, "cachedHeight") + .01f, "overlap");
        return first;
    }

    private void exercise() throws Exception {
        Intent frame = new Intent("cn.lightroad.home.LYRIC").putExtra("title", "沿海公路")
                .putExtra("artist", "南岸乐队").putExtra("position", 76000).putExtra("duration", 203000)
                .putExtra("playing", true).putExtra("seekable", true)
                .putExtra("line", "清晨的第一班车穿过蓝色的山谷，驶向海边")
                .putExtra("next", "沿着弯弯的海岸线慢慢向前，在灯塔下等一场橘色的日出");
        try (ServerSocket server = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(5000);
            frame.putExtra("cover", "http://127.0.0.1:" + server.getLocalPort() + "/art.png");
            show(frame, false);
            respond(server);
        }
        for (int i = 0; i < 50 && read(board, "cover") == null; i++) {
            SystemClock.sleep(100);
            ins.waitForIdleSync();
        }
        Object cover = read(board, "cover");
        check(cover != null, "no artwork");
        Object first = verifyCard(frame);
        SystemClock.sleep(240);
        screenshot("two");
        show(frame.putExtra("playing", false).putExtra("position", 78000), false);
        check(cover == read(board, "cover") && first == verifyCard(frame), "reloaded on pause");
        frame.putExtra("line", "The last bus is waiting by the old station")
                .putExtra("next", "We will meet again where the two rivers turn");
        show(frame, true);
        verifyCard(frame);
        check(cover == read(board, "cover"), "cover changed on resize");
        screenshot("three");
        show(frame.putExtra("title", "晚风").putExtra("cover", "").putExtra("line", "风从山谷吹来\n带着夏天的气息")
                .putExtra("next", "下一站是海边\n一起去看晚霞"), false);
        verifyCard(frame);
        check(read(board, "cover") == null, "stale cover");
        screenshot("fallback");
    }

    public static void run(Instrumentation ins, boolean frames) throws Exception {
        Context c = ins.getTargetContext();
        check(("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                && !c.getSharedPreferences("qq-session", 0).contains("credential")
                && !c.getSharedPreferences("native-session", 0).contains("cookie")
                && !c.getFileStreamPath("queue.json").exists() && !c.getFileStreamPath("queue-netease.json").exists(),
                "use a blank emulator");
        SharedPreferences prefs = c.getSharedPreferences("road", 0);
        Map<String, ?> old = prefs.getAll();
        final Activity home = ins.startActivitySync(new Intent(Intent.ACTION_MAIN)
                .setClassName(c, "cn.lightroad.home.Home").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            ins.waitForIdleSync();
            new CardCheck(ins, home, frames).exercise();
        } finally {
            ins.runOnMainSync(new Runnable() { public void run() { home.finish(); } });
            SharedPreferences.Editor restore = prefs.edit().remove("nav_three").remove("theme");
            if (old.containsKey("nav_three")) restore.putBoolean("nav_three", (Boolean)old.get("nav_three"));
            if (old.containsKey("theme")) restore.putInt("theme", (Integer)old.get("theme"));
            check(restore.commit(), "restore theme");
        }
    }
}
