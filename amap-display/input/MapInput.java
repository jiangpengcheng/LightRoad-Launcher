package floatapp;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

/**
 * Hosts AMap's own editor inside its floating window for an opted-in LightRoad
 * session. The launcher only authorizes the focus transition. No text is sent.
 * Called on the UI thread by FloatWindowsManage and InputMethodWrapper.
 */
public final class MapInput extends BroadcastReceiver implements Runnable,
        ViewTreeObserver.OnGlobalLayoutListener {
    private static final String HOME = "cn.lightroad.home";
    private static final String BEGIN = HOME + ".MAP_IME_BEGIN";
    private static final String END = HOME + ".MAP_IME_END";
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static FrameLayout window;
    private static String token;
    private static MapInput current;

    private final FrameLayout host;
    private final View editor;
    private final String key;
    private final Rect visible = new Rect();
    private final InputMethodManager keyboard;
    private final WindowManager wm;
    private int oldMode, attempts;
    private boolean focused, sawIme;

    private MapInput(FrameLayout host, View editor, String token) {
        this.host = host;
        this.editor = editor;
        this.key = token;
        Context c = host.getContext();
        keyboard = (InputMethodManager)c.getSystemService(Context.INPUT_METHOD_SERVICE);
        wm = (WindowManager)c.getSystemService(Context.WINDOW_SERVICE);
    }

    public static void session(Intent message) {
        String next = message.getStringExtra("lr_ime_token");
        if (current != null && !current.key.equals(next)) current.finish();
        token = next;
    }

    public static void mounted(FrameLayout frame) {
        window = frame;
        frame.setId(android.R.id.content);
    }

    public static void unmount() {
        if (current != null) current.finish();
        window = null;
        token = null;
    }

    private static boolean enabled() {
        return window != null && token != null && token.length() > 0;
    }

    public static View decor(View normal) {
        return enabled() ? window : normal;
    }

    public static void attach(ViewGroup normal, View view) {
        (enabled() ? window : normal).addView(view);
    }

    public static void detach(View view) {
        if (current != null && current.editor == view) current.finish();
    }

    // In multi-display mode AMap adds the observer after 60ms. Leaving the
    // page in that interval clears the root dereferenced by its callback.
    public static void deferObserver(Handler handler, Runnable callback, long delay, View view) {
        if (view == null || view.getParent() != window || !enabled()) {
            handler.postDelayed(callback, delay);
            return;
        }
        FrameLayout original = window;
        handler.postDelayed(() -> {
            if (window == original && view.getParent() == original) callback.run();
        }, delay);
    }

    public static boolean prepare(View view) {
        if (!enabled() || view == null || view.getParent() != window) return false;
        if (current != null) {
            if (current.editor == view) {
                if (current.focused) current.show();
                return true;
            }
            current.finish();
        }
        Context c = window.getContext();
        if (c.getPackageManager().checkSignatures(c.getPackageName(), HOME)
                != PackageManager.SIGNATURE_MATCH) return false;
        MapInput request = new MapInput(window, view, token);
        current = request;
        try {
            c.sendOrderedBroadcast(request.intent(BEGIN), null, request, UI,
                    Activity.RESULT_CANCELED, null, null);
        } catch (RuntimeException unavailable) {
            if (current == request) current = null;
        }
        return true;
    }

    private Intent intent(String action) {
        return new Intent(action).setPackage(HOME).putExtra("token", key);
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (current != this) return;
        if (getResultCode() != Activity.RESULT_OK || window != host ||
                editor.getParent() != host || host.getWindowToken() == null) {
            current = null;
            return;
        }
        WindowManager.LayoutParams p = (WindowManager.LayoutParams)host.getLayoutParams();
        oldMode = p.softInputMode;
        focused = true;
        try {
            // Keep NOT_TOUCH_MODAL. The music panel and side rail remain clickable.
            p.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            // The editor sits at the top. PAN keeps the surface at full size
            // and delivers visible-inset changes when Back dismisses the IME.
            p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
            wm.updateViewLayout(host, p);
            editor.requestFocus();
            host.getViewTreeObserver().addOnGlobalLayoutListener(this);
            show();
        } catch (RuntimeException gone) {
            finish();
        }
    }

    private void show() {
        attempts = 0;
        UI.removeCallbacks(this);
        UI.postDelayed(this, 100);
    }

    @Override public void run() {
        if (current != this) return;
        if (editor.getParent() != host || window != host) {
            finish();
            return;
        }
        if (editor.hasWindowFocus() && editor.requestFocus() &&
                keyboard.showSoftInput(editor, 0)) return;
        if (++attempts < 10) UI.postDelayed(this, 150);
        else finish();
    }

    @Override public void onGlobalLayout() {
        if (current != this || !focused) return;
        host.getWindowVisibleDisplayFrame(visible);
        int height = host.getResources().getDisplayMetrics().heightPixels;
        if (visible.bottom > 0 && visible.bottom < height * 4 / 5) {
            sawIme = true;
        } else if (sawIme && visible.bottom > 0) {
            finish();
        }
    }

    private void finish() {
        if (current != this) return;
        current = null;
        UI.removeCallbacks(this);
        if (focused) {
            ViewTreeObserver tree = host.getViewTreeObserver();
            if (tree.isAlive()) tree.removeOnGlobalLayoutListener(this);
            WindowManager.LayoutParams p = (WindowManager.LayoutParams)host.getLayoutParams();
            p.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            p.softInputMode = oldMode;
            if (host.getWindowToken() != null) {
                try {
                    keyboard.hideSoftInputFromWindow(host.getWindowToken(), 0);
                    wm.updateViewLayout(host, p);
                } catch (RuntimeException alreadyRemoved) {
                    // Window teardown can coincide with a destination selection.
                }
            }
        }
        host.getContext().sendBroadcast(intent(END));
    }
}
