package io.github.yuntumusic.qq;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import cn.lightroad.home.Home;

/** Shared account actions for Home's settings and the music page. */
public final class MusicAccount {
    // Keep rc.4's persisted value so existing QQ accounts and queues survive upgrades.
    public static final String QQ = "cloud", NETEASE = "netease", BLUETOOTH = "bluetooth";
    public static final String FORCE_MEDIA = "forceMedia";
    public static boolean legacyAudio() { return android.os.Build.VERSION.SDK_INT == 19; }

    private MusicAccount() {}

    public static String source(Context context) {
        String value = Api.prefs(context).getString("playbackSource", QQ);
        return NETEASE.equals(value) || BLUETOOTH.equals(value) ? value : QQ;
    }

    public static boolean signedIn(Context activity) {
        String selected = source(activity);
        if (NETEASE.equals(selected)) return MusicNetApi.signedIn(activity);
        return QQ.equals(selected) && activity.getSharedPreferences("qq-session", 0).contains("credential");
    }

    /** Called only by a manual Play gesture. Let the service restore existing queues first. */
    public static boolean promptIfEmpty(Activity host) {
        if (BLUETOOTH.equals(source(host)) || signedIn(host)
                || host.getFileStreamPath(MusicSources.queueFile(host)).length() > 0) return false;
        login(host);
        return true;
    }

    public static void restoreOnLaunch(Context context) {
        MusicResume.launch(context.getApplicationContext());
    }

    public static void stop(Activity activity) {
        activity.startService(new Intent(activity, PlaybackService.class).setAction("stop"));
    }

    public static void refreshTheme(Activity activity) {
        if (activity instanceof MainActivity) {
            MainActivity a = (MainActivity) activity;
            if (a.musicPage != null) a.musicPage.refreshTheme();
        }
    }

    public static void audioStatus(Activity activity) {
        String selected = source(activity);
        String sourceName = BLUETOOTH.equals(selected) ? "蓝牙" : NETEASE.equals(selected) ? "网易云音乐" : "QQ 音乐";
        String system = "无法读取", version = "";
        try {
            version = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
            android.media.AudioManager audio = (android.media.AudioManager)activity.getSystemService(Context.AUDIO_SERVICE);
            int mode = audio.getMode();
            String[] modes = {"正常", "响铃", "通话", "语音通信"};
            system = mode >= 0 && mode < modes.length ? modes[mode] : "模式 " + mode;
        } catch (Exception ignored) {}
        String message = "所选音源　" + sourceName + MusicFocus.report() + "\n系统音频　" + system;
        if (legacyAudio()) message += "\n强制播放　" + (Api.prefs(activity).getBoolean(FORCE_MEDIA, true) ? "开" : "关");
        new AlertDialog.Builder(activity, light(activity) ? AlertDialog.THEME_HOLO_LIGHT : AlertDialog.THEME_HOLO_DARK)
                .setTitle("音频诊断 · 轻途 " + version).setMessage(message)
                .setPositiveButton("关闭", null).show();
    }

    public static void selectSource(Activity host, String selected) {
        if (!QQ.equals(selected) && !NETEASE.equals(selected) && !BLUETOOTH.equals(selected)) return;
        if (selected.equals(source(host))) return;
        Intent request = new Intent(host, PlaybackService.class)
                .setAction("selectSource").putExtra("source", selected);
        try {
            if (host.startService(request) != null) return;
        } catch (IllegalStateException | SecurityException unavailable) {
            // Leave the last confirmed source selected.
        }
        Toast.makeText(host, "无法切换音源，请重新打开音乐页", Toast.LENGTH_SHORT).show();
    }

    public static void manage(Activity activity) {
        String selected = source(activity);
        if (BLUETOOTH.equals(selected)) return;
        if (!signedIn(activity)) {
            login(activity);
            return;
        }
        Activity owner = owner(activity);
        String platform = NETEASE.equals(selected) ? "网易云音乐" : "QQ 音乐";
        AlertDialog dialog = new AlertDialog.Builder(owner, light(owner)
                ? AlertDialog.THEME_HOLO_LIGHT : AlertDialog.THEME_HOLO_DARK)
                .setTitle("退出" + platform + "账号")
                .setMessage("将停止播放并清空当前播放列表，其他音源的登录状态会保留。")
                .setNegativeButton("取消", null)
                .setPositiveButton("退出", null)
                .show();
        dialog.getButton(-1).setOnClickListener(v -> {
            if (!selected.equals(source(owner))) { dialog.dismiss(); return; }
            v.setEnabled(false);
            owner.startService(new Intent(owner, PlaybackService.class).setAction("logout")
                    .putExtra("source", selected));
            Api.request(owner, "POST", "/v1/logout", (value, error) -> {
                if (dialog.isShowing()) dialog.dismiss();
                if (!owner.isDestroyed()) Toast.makeText(owner, error == null
                        ? "已退出" + platform + "账号" : error, Toast.LENGTH_SHORT).show();
            });
        });
    }

    private static boolean light(Activity a) {
        return Home.light(a.getSharedPreferences("road", 0));
    }

    private static Activity owner(Activity a) {
        return a.getParent() == null ? a : a.getParent();
    }

    static void login(Activity activity) {
        String selected = source(activity);
        if (!BLUETOOTH.equals(selected)) new Login(activity, selected).show();
    }

    private static final class Login implements SharedPreferences.OnSharedPreferenceChangeListener {
        final Handler handler = new Handler();
        final Activity origin, host;
        final String selected;
        final boolean netease;
        final float scale;
        final int ink, accent, selection;
        final Dialog dialog;
        final TextView qq, wx, message;
        final ImageView image;
        int serial;

        Login(Activity activity, String selected) {
            origin = activity;
            host = owner(activity);
            this.selected = selected;
            netease = NETEASE.equals(selected);
            scale = MusicPage.scale(host);
            boolean day = light(host);
            ink = day ? 0xff172e4e : 0xffeff6ff;
            accent = day ? 0xff215dcc : 0xff9fcaff;
            selection = day ? 0xffdaeaff : 0xff283f5e;
            dialog = new Dialog(host);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(0));
            dialog.setCanceledOnTouchOutside(true);
            LinearLayout panel = new LinearLayout(host);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setGravity(Gravity.CENTER);
            panel.setPadding(px(22), px(20), px(22), px(16));
            panel.setBackground(MusicPage.round(day ? 0xfff5f9ff : 0xff15253c, px(24)));
            if (netease) {
                qq = wx = null;
                TextView heading = label("网易云音乐");
                heading.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(26));
                heading.setTypeface(null, android.graphics.Typeface.BOLD);
                panel.addView(heading, px(360), px(52));
            } else {
                LinearLayout methods = new LinearLayout(host);
                qq = label("QQ 扫码");
                wx = label("微信扫码");
                methods.addView(qq, px(180), px(52));
                methods.addView(wx, px(180), px(52));
                panel.addView(methods);
                qq.setOnClickListener(v -> request("qq"));
                wx.setOnClickListener(v -> request("wx"));
            }
            message = label("");
            panel.addView(message, px(360), px(66));
            image = new ImageView(host);
            image.setContentDescription("登录二维码");
            image.setBackgroundColor(0xffffffff);
            panel.addView(image, px(234), px(234));
            LinearLayout actions = new LinearLayout(host);
            TextView refresh = label("刷新二维码");
            TextView close = label("关闭");
            actions.addView(refresh, px(180), px(60));
            actions.addView(close, px(180), px(60));
            panel.addView(actions);
            dialog.setContentView(panel);
            refresh.setOnClickListener(v -> request(provider()));
            close.setOnClickListener(v -> dialog.dismiss());
            dialog.setOnDismissListener(d -> {
                Api.prefs(host).unregisterOnSharedPreferenceChangeListener(this);
                cancel();
                image.setImageDrawable(null);
            });
        }

        int px(float n) { return Math.round(scale * n); }

        TextView label(String title) {
            TextView text = new TextView(host);
            text.setGravity(Gravity.CENTER);
            text.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(19));
            text.setTextColor(ink);
            text.setText(title);
            text.setFocusable(true);
            return text;
        }

        void show() {
            dialog.show();
            Api.prefs(host).registerOnSharedPreferenceChangeListener(this);
            request(provider());
        }

        @Override public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
            if ("playbackSource".equals(key) && !selected.equals(source(host))) dialog.dismiss();
        }

        String provider() {
            return netease ? NETEASE : Api.prefs(host).getString("login_provider", "wx");
        }

        void cancel() {
            if (serial++ > 0) {
                handler.removeCallbacksAndMessages(null);
                if (netease) MusicNetApi.get(host).cancelQr();
                else NativeApi.get(host).cancelQr();
            }
        }

        boolean active(int run) {
            return run == serial && selected.equals(source(host)) && dialog.isShowing() && !host.isFinishing()
                    && !host.isDestroyed() && !origin.isDestroyed();
        }

        void request(String provider) {
            if (!selected.equals(source(host))) { dialog.dismiss(); return; }
            cancel();
            final int run = serial;
            boolean useQQ = "qq".equals(provider);
            if (!netease) {
                Api.prefs(host).edit().putString("login_provider", provider).apply();
                qq.setTextColor(useQQ ? accent : ink);
                wx.setTextColor(useQQ ? ink : accent);
                qq.setBackground(MusicPage.round(useQQ ? selection : 0, px(16)));
                wx.setBackground(MusicPage.round(useQQ ? 0 : selection, px(16)));
            }
            image.setImageDrawable(null);
            message.setText("正在生成二维码…");
            String path = netease ? "/v1/login/qr" : "/v1/login/qr?provider=" + provider;
            Api.request(host, "POST", path, (data, error) -> {
                if (!active(run)) return;
                if (error != null) { message.setText(error); return; }
                try {
                    String encoded = data.getString("image");
                    byte[] bytes = Base64.decode(encoded.substring(encoded.indexOf(',') + 1), Base64.DEFAULT);
                    Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (bitmap == null) throw new IllegalArgumentException();
                    image.setImageBitmap(bitmap);
                    message.setText(netease ? "请用手机网易云音乐扫码登录"
                            : useQQ ? "请用手机 QQ 扫码登录" : "请用微信扫码登录");
                    poll(run, data.getString("id"));
                } catch (Exception invalid) {
                    message.setText("二维码生成失败，请刷新");
                }
            });
        }

        void poll(int run, String id) {
            if (!active(run)) return;
            Api.request(host, "GET", "/v1/login/qr/check?id=" + Api.encode(id), (data, error) -> {
                if (!active(run)) return;
                if (error != null || data == null) {
                    message.setText(error == null ? "请刷新二维码" : error);
                    return;
                }
                message.setText(data.optString("message"));
                int status = data.optInt("status");
                if (status == 803) {
                    dialog.dismiss();
                    Toast.makeText(host, "登录成功", Toast.LENGTH_SHORT).show();
                    if (origin instanceof MainActivity) ((MainActivity)origin).playlists();
                } else if (status != 800) {
                    handler.postDelayed(() -> poll(run, id), 2500);
                }
            });
        }
    }
}
