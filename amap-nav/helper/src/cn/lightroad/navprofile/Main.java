package cn.lightroad.navprofile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.os.Environment;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.Locale;

/** Offline, foreground-only settings editor for the ARMv7 head unit. */
public final class Main extends Activity {
    static final String PKG = "com.autonavi.amapauto";
    static final String CERT = "a40da80a59d170caa950cf15c18c454d47a39b26989d8b640ecd745ba71bf5dc";
    static final int INK = 0xfff5f8ff, SUB = 0xffabc0d6, CYAN = 0xff70e3cf, GOLD = 0xffffcc88;
    static final int FILL = -1, WRAP = -2;
    TextView state, detail, action, secondary;
    LinearLayout pad;
    float scale;
    boolean busy;

    int d(int v) { return Math.round(v * scale); }
    LinearLayout.LayoutParams box(int w, int h) {
        return new LinearLayout.LayoutParams(w > 0 ? d(w) : w, h > 0 ? d(h) : h);
    }
    GradientDrawable surface(int color, int radius) {
        GradientDrawable x = new GradientDrawable();
        x.setColor(color);
        x.setCornerRadius(d(radius));
        return x;
    }
    LinearLayout stack(LinearLayout parent, boolean row, int height) {
        LinearLayout x = new LinearLayout(this);
        x.setOrientation(row ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        x.setGravity(Gravity.CENTER_VERTICAL);
        if (parent != null) parent.addView(x, box(FILL, height));
        return x;
    }
    TextView label(LinearLayout parent, String s, int size, int color, boolean bold) {
        TextView x = new TextView(this);
        x.setText(s);
        x.setTextColor(color);
        x.setTextSize(0, d(size));
        if (bold) x.setTypeface(Typeface.DEFAULT_BOLD);
        x.setGravity(Gravity.CENTER_VERTICAL);
        x.setIncludeFontPadding(false);
        x.setLineSpacing(d(3), 1);
        parent.addView(x, box(WRAP, WRAP));
        return x;
    }
    void gap(LinearLayout p, int size) { p.addView(new View(this), box(size, size)); }
    void item(String title, String text, int tint) {
        LinearLayout row = stack(pad, true, 59);
        TextView t = label(row, title, 22, tint, true);
        t.setLayoutParams(box(116, WRAP));
        label(row, text, 22, INK, false);
    }
    TextView button(LinearLayout p, String s, int width, boolean primary) {
        TextView x = label(p, s, 24, primary ? 0xff092733 : INK, true);
        x.setGravity(Gravity.CENTER);
        x.setLayoutParams(box(width, 68));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, surface(primary ? 0xff46b6ab : 0xff415777, 15));
        bg.addState(new int[]{android.R.attr.state_focused}, surface(primary ? 0xffcbfff6 : 0xff466785, 15));
        bg.addState(new int[0], surface(primary ? CYAN : 0xff253950, 15));
        x.setBackground(bg);
        x.setFocusable(true);
        return x;
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        Point screen = new Point();
        getWindowManager().getDefaultDisplay().getSize(screen);
        scale = Math.min(screen.x / 1200f, Math.max(screen.x / 1360f, screen.y / 624f));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xff0c1727);
        LinearLayout root = stack(null, false, WRAP);
        root.setPadding(d(54), d(25), d(54), d(25));
        scroll.addView(root, new ScrollView.LayoutParams(FILL, WRAP));
        LinearLayout header = stack(root, true, 57);
        ImageView mark = new ImageView(this);
        mark.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        header.addView(mark, box(49,49));
        gap(header, 18);
        label(header, "轻途    /    高德车机版 9.1", 23, SUB, true);
        header.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        state = label(header, "", 22, CYAN, true);
        gap(root, 24);
        label(root, "精简导航功能", 43, INK, true);
        gap(root, 12);
        detail = label(root, "", 23, SUB, false);
        detail.setMinLines(2);
        gap(root, 13);
        pad = stack(root, false, WRAP);
        pad.setBackground(surface(0xff17273c, 21));
        pad.setPadding(d(29), d(9), d(29), d(9));
        item("保留", "导航播报、路况、红绿灯、离线地图、收藏和轻途地图浮窗", CYAN);
        item("基础", "关闭天气及城市播报、天气问候和插件日志，地图不加提示", SUB);
        item("扩展", "在基础上限制组队、手机互联、行程记录、小组件和路线动画", SUB);
        gap(root, 24);
        LinearLayout buttons = stack(root, true, WRAP);
        action = button(buttons, "备份并应用", 296, true);
        gap(buttons, 16);
        secondary = button(buttons, "重新检查", 218, false);
        buttons.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        button(buttons, "退出工具", 178, false).setOnClickListener(v -> finish());
        gap(root, 18);
        label(root, "仅编辑本机配置文件。卸载工具或清除工具数据前请先恢复，否则会丢失备份。", 19, SUB, false);
        setContentView(scroll);
    }
    @Override protected void onResume() {
        super.onResume();
        run(0);
    }
    private void setButton(TextView view, String text, int task) {
        view.setText(text);
        view.setEnabled(task >= 0);
        view.setAlpha(task >= 0 ? 1 : 0.42f);
        view.setOnClickListener(v -> {
            if (task == 1) {
                new AlertDialog.Builder(this).setTitle("应用扩展精简？")
                    .setMessage("高德会在地图中间显示红色的测试文件提示，部分功能入口仍可见。需要清爽地图时请选择基础精简。")
                    .setPositiveButton("备份并应用", (dialog, which) -> run(1))
                    .setNegativeButton("取消", null).show();
            } else if (task >= 0) run(task);
        });
    }
    private void display(String s, String note) {
        busy = false;
        state.setTextColor(GOLD);
        setButton(action, "备份并应用", -1);
        setButton(secondary, "重新检查", 0);
        if ("ready".equals(s)) {
            state.setTextColor(CYAN);
            state.setText("可应用");
            detail.setText(note == null ? "请停车退出高德。选择后自动备份，下次启动高德时生效。扩展模式会在地图中间显示红字。" : note);
            setButton(action, "备份并应用基础精简", 3);
            setButton(secondary, "扩展精简", 1);
        } else if ("applied".equals(s) || "basic".equals(s)) {
            state.setTextColor(CYAN);
            boolean basic = "basic".equals(s);
            state.setText(basic ? "已应用基础精简" : "已应用扩展精简");
            detail.setText(basic ? "已保存原配置。请完全退出并重新打开高德。切换模式前需先恢复原配置。"
                    : "请完全退出并重启高德。扩展模式有红色测试文件提示，恢复原配置后可切换为基础精简。");
            setButton(action, "恢复原配置", 2);
        } else if ("partial".equals(s)) {
            state.setText("配置未完成");
            detail.setText("已找到备份，可以继续应用或恢复原配置。操作前请退出高德。");
            setButton(action, "继续应用", 4);
            setButton(secondary, "恢复原配置", 2);
        } else if ("changed".equals(s)) {
            state.setText("已保留备份");
            detail.setText("检测到其他配置改动，为避免覆盖已暂停操作。请先另存改动，还原到应用时的内容后重新检查。");
        } else {
            state.setText("需要检查");
            detail.setText(note == null ? "请先运行一次指定高德，确认有 58 行的 hougeSettings.txt。已有其他 sm_channels.xml 时不会覆盖。" : note);
        }
    }
    private void checkPackage() throws Exception {
        PackageInfo p = getPackageManager().getPackageInfo(PKG, PackageManager.GET_SIGNATURES);
        if (p.versionCode != 25000001 || !"9.1.0.600087.公众号.罢罢的车机".equals(p.versionName)
                || new File(p.applicationInfo.sourceDir).length() != 82140414L || p.signatures == null || p.signatures.length != 1)
            throw new IOException("已安装的高德与指定的 9.1.0.600087 版本不匹配，未修改配置。");
        StringBuilder digest = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(p.signatures[0].toByteArray()))
            digest.append(String.format(Locale.US, "%02x", b & 255));
        if (!CERT.equals(digest.toString())) throw new IOException("高德证书与指定原包不匹配，未修改配置。");
    }
    private void run(final int task) {
        if (busy) return;
        busy = true;
        state.setText("正在检查");
        setButton(action, "请稍候", -1);
        setButton(secondary, "重新检查", -1);
        new Thread(() -> {
            try {
                if (!Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState()))
                    throw new IOException("共享存储不可写，请检查存储权限后重试。");
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                try (InputStream in = getAssets().open("sm_channels.xml")) {
                    byte[] buf = new byte[2048];
                    int n;
                    while ((n = in.read(buf)) != -1) data.write(buf, 0, n);
                }
                File root = Environment.getExternalStorageDirectory();
                Profile profile = new Profile(root, getFilesDir(), data.toByteArray());
                String current = profile.status();
                if (task == 1 || task == 3 || task == 4 || (task == 0 && ("ready".equals(current) || "conflict".equals(current))))
                    checkPackage();
                if (task == 4 && !"partial".equals(current)) throw new IOException("配置状态已变化，请重新检查。");
                if (task == 1 || task == 4) profile.apply();
                if (task == 3) profile.applyBasic();
                if (task == 2) profile.restore();
                String result = profile.status();
                String info = task == 2 ? "已恢复原配置。完全退出并重新打开高德后生效。" : null;
                if (result.equals("conflict") && !new File(root,"hougeSettings.txt").isFile())
                    info = "请先完整启动一次高德并退出，让它生成 hougeSettings.txt，再点重新检查。";
                String message = info;
                runOnUiThread(() -> display(result, message));
            } catch (Exception e) {
                String msg = e instanceof PackageManager.NameNotFoundException ? "未找到指定的高德车机版，请先安装原包。"
                    : e instanceof IOException ? e.getMessage() : "无法访问配置，请检查工具的存储权限。";
                runOnUiThread(() -> display("error", msg));
            }
        }, "profile-files").start();
    }
}
