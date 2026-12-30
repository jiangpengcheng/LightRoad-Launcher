package io.github.yuntumusic.qq;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import android.widget.LinearLayout.LayoutParams;
import cn.lightroad.home.Home;
import java.util.ArrayList;
import org.json.JSONArray;

/** The child owns only the music content. Home owns the window, dock and transition. */
final class MusicPage {
    private static final int FULL = LayoutParams.MATCH_PARENT, WRAP = LayoutParams.WRAP_CONTENT;
    private static final String PLAYING = "当前播放";
    private static final String HEART = "心动播放";
    private static final String[] SECTIONS = {PLAYING, "歌单", "FM", HEART, "搜索"};
    private static boolean day; // Only primitive palette state is shared with rc.4's canvas views.
    private final MainActivity a;
    private final float factor;
    private final int ink, muted, accent, panel, chip, blue;
    private final TextView[] tabs = new TextView[SECTIONS.length];
    private final LinearLayout footer, mini, controls;
    private LinearLayout seekRow, details, empty;
    private View record;
    private TextView primary, emptyTitle;
    private String displayedSource;
    private HeartList recommendations;

    static float scale(Context context) {
        DisplayMetrics d = context.getResources().getDisplayMetrics();
        return Math.max(.6f, Math.min(d.widthPixels / 1200f, d.heightPixels / 640f));
    }

    static void build(MainActivity activity) {
        activity.musicPage = new MusicPage(activity);
    }

    // LocalActivityManager's child has a local token. KitKat only accepts the
    // registered parent token when binding a service. Use the same owner to release it.
    private static Activity owner(Activity page) {
        return page.getParent() == null ? page : page.getParent();
    }

    static boolean bindPlayback(Activity page, Intent intent, ServiceConnection connection, int flags) {
        Activity host = owner(page);
        try {
            if (host.bindService(intent, connection, flags)) return true;
        } catch (SecurityException denied) {
            android.util.Log.w("LightRoad", "Playback binding denied");
        }
        Toast.makeText(host, "无法连接播放服务，请重新打开音乐页", Toast.LENGTH_SHORT).show();
        return false;
    }

    static void unbindPlayback(Activity page, ServiceConnection connection) {
        owner(page).unbindService(connection);
    }

    int dp(float value) { return Math.round(value * factor); }

    // Resolve the embedded binary's inline colors here, including list rows and canvas controls.
    static int color(int value) {
        switch (value) {
            case -0xa0a09: return day ? 0xff132745 : 0xfff5f9ff;
            case -0x787870: case -0x9c9c91: case -0x9e9e92: return day ? 0xff425d7e : 0xffa3bbd9;
            case -0xce3d84: return day ? 0xff225ecf : 0xff80bcff;
            case -0xdcc4cf: return day ? 0xff96bcff : 0xff336ed4;
            case -0xd7bac6: case -0xdfc5d1: return day ? 0xffc4dbff : 0xff2c5184;
            case -0xd8d8d2: return day ? 0xffb9cdec : 0xff334a6b;
            case -0xdadad3: case -0xdbdbd4: case -0xe6e6e1: return day ? 0xffe1edff : 0xff233958;
            case -0xebebe7: case -0xf2f2ef: return day ? 0xfff4f9ff : 0xff152640;
            default: return value;
        }
    }

    static GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    GradientDrawable bg(int color) { return round(color, dp(14)); }

    private Drawable card(boolean cover) {
        int top = day ? (cover ? 0xffd5e8ff : 0xfffbfdff) : (cover ? 0xff204776 : 0xff1a3150);
        int bottom = day ? (cover ? 0xffb3d2ff : 0xffe4efff) : (cover ? 0xff132440 : 0xff112139);
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{top, bottom});
        d.setCornerRadius(dp(26));
        d.setStroke(1, day ? 0x200a529f : 0x19ffffff);
        return d;
    }

    private Drawable touch(int normal, int radius) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                round(normal == blue ? 0xff205cce : day ? 0xffc1d9ff : 0xff33598d, dp(radius)));
        states.addState(new int[]{}, round(normal, dp(radius)));
        return states;
    }

    TextView text(String value, int size, int color) {
        TextView label = new TextView(a);
        label.setText(value);
        label.setGravity(Gravity.CENTER_VERTICAL);
        label.setTextColor(color);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(size));
        return label;
    }

    private TextView line(String title, int size, int color, int align) {
        TextView label = text(title, size, color);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setGravity(align | Gravity.CENTER_VERTICAL);
        return label;
    }

    Button button(String value, Runnable action) {
        Button button = new Button(a);
        button.setText(value);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(17));
        button.setTextColor(ink);
        button.setBackground(touch(chip, 14));
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    EditText edit(String hint, String value) {
        EditText edit = new EditText(a);
        edit.setSingleLine(true);
        edit.setTextColor(ink);
        edit.setHintTextColor(muted);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(19));
        edit.setHint(hint);
        edit.setText(value);
        edit.setBackground(bg(day ? 0xffe5effd : 0xff0e1d33));
        edit.setPadding(dp(16), 0, dp(16), 0);
        return edit;
    }

    private LinearLayout row(boolean vertical) {
        LinearLayout group = new LinearLayout(a);
        if (vertical) group.setOrientation(LinearLayout.VERTICAL);
        group.setGravity(Gravity.CENTER);
        return group;
    }

    private LayoutParams flex(float weight) { return new LayoutParams(0, FULL, weight); }
    private LayoutParams grow() { return new LayoutParams(FULL, 0, 1f); }

    private MusicPage(MainActivity activity) {
        a = activity;
        day = Home.light(a.getSharedPreferences("road", 0));
        factor = scale(a);
        ink = color(-0xa0a09);
        muted = color(-0x787870);
        accent = color(-0xce3d84);
        panel = color(-0xebebe7);
        chip = color(-0xdadad3);
        blue = day ? 0xff2c68de : 0xff397afa;
        a.compact = a.getResources().getDisplayMetrics().heightPixels < dp(690);
        LinearLayout root = row(true);
        root.setPadding(dp(20), dp(14), dp(20), dp(18));
        root.setBackgroundColor(day ? 0xffe8eff9 : 0xff0b1322);
        root.setFocusableInTouchMode(true);
        root.addView(header(), FULL, dp(64));
        a.content = row(true);
        a.content.setGravity(Gravity.TOP);
        LayoutParams space = grow();
        space.topMargin = space.bottomMargin = dp(14);
        root.addView(a.content, space);

        footer = row(true);
        footer.setBackground(round(panel, dp(24)));
        footer.setPadding(dp(18), dp(4), dp(18), dp(8));
        a.bottomProgress = new PlayerViews.Progress(a);
        footer.addView(a.bottomProgress, FULL, dp(3));
        LinearLayout strip = row(false);
        mini = row(false);
        a.miniArt = new PlayerViews.Art(a, false);
        mini.addView(a.miniArt, dp(64), dp(64));
        LinearLayout info = row(true);
        info.setPadding(dp(16), 0, 0, 0);
        a.nowTitle = line("暂无播放", 20, ink, Gravity.LEFT);
        a.nowState = line("", 16, muted, Gravity.LEFT);
        info.addView(a.nowTitle, FULL, dp(32));
        info.addView(a.nowState, FULL, dp(26));
        mini.addView(info, flex(1));
        mini.setOnClickListener(v -> a.nowPlaying());
        strip.addView(mini, flex(4));
        a.time = line("", 16, muted, Gravity.CENTER);
        strip.addView(a.time, dp(138), FULL);
        controls = row(false);
        strip.addView(controls, flex(8));
        control("heart", "喜欢当前歌曲", a::toggleLike);
        control("order", "顺序播放", () -> {
            if (MusicHeart.isHeart(a.service)) {
                Toast.makeText(a, MusicRadio.label(a) + "按推荐顺序播放，播放其他列表即可退出", Toast.LENGTH_SHORT).show();
            } else if (a.service != null) a.service.cycleMode();
        });
        control("previous", "上一首", () -> { if (a.service != null) a.service.previous(); });
        control("play", "播放", this::togglePlayback);
        control("next", "下一首", () -> { if (a.service != null) a.service.next(true); });
        control("queue", "播放列表", a::queue);
        control("save", "收藏到歌单", a::choosePlaylist);
        footer.addView(strip, grow());
        root.addView(footer, FULL, dp(134));
        a.setContentView(root);
    }

    private void togglePlayback() {
        PlaybackService service = a.service;
        if (service != null) MusicSources.align(service);
        if (service != null && (service.isBluetooth() || service.current() != null)) {
            if (service.isBluetooth()) service.toggle();
            else a.togglePlayback();
            return;
        }
        if (recommendations != null) {
            recommendations.play(0);
            return;
        }
        if (MusicAccount.promptIfEmpty(a)) return;
        // Keep the pending recommendation request alive during a swipe home.
        Activity host = owner(a);
        try {
            if (host.startService(new Intent(host, PlaybackService.class).setAction("toggle")) != null) return;
        } catch (IllegalStateException | SecurityException ignored) {}
        Toast.makeText(host, "暂时无法连接播放服务，请重试", Toast.LENGTH_SHORT).show();
    }

    private View header() {
        LinearLayout bar = row(false);
        TextView title = line("音乐", 32, ink, Gravity.LEFT);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(dp(6), 0, 0, 0);
        bar.addView(title, flex(1));
        LinearLayout nav = row(false);
        nav.setPadding(dp(5), dp(5), dp(5), dp(5));
        nav.setBackground(round(panel, dp(32)));
        Runnable[] actions = {a::nowPlaying, a::playlists, a::fm, () -> heart(0), a::search};
        String[] labels = {"正在播放", "歌单", "私人 FM", MusicRadio.label(a), "搜索"};
        for (int i = 0; i < tabs.length; i++) {
            Runnable action = actions[i];
            TextView tab = line(labels[i], 20, muted, Gravity.CENTER);
            tab.setOnClickListener(v -> action.run());
            tab.setFocusable(true);
            tabs[i] = tab;
            nav.addView(tab, flex(i == 0 || i == 3 ? 1.35f : i == 2 ? 1.15f : 1f));
        }
        bar.addView(nav, dp(696), dp(60));
        bar.addView(new View(a), flex(1));
        return bar;
    }

    private void control(String kind, String name, Runnable action) {
        PlayerViews.Icon icon = "order".equals(kind) ? new ModeIcon(action)
                : new PlayerViews.Icon(a, kind, name, action);
        icon.bare = !"play".equals(kind);
        if (!icon.bare) { a.play = icon; icon.active = true; }
        else if ("heart".equals(kind)) a.likeButton = icon;
        else if ("save".equals(kind)) a.saveButton = icon;
        else if ("queue".equals(kind)) a.queueButton = icon;
        else if ("order".equals(kind)) a.mode = icon;
        FrameLayout slot = new FrameLayout(a);
        int size = dp(!icon.bare ? 78 : "next".equals(kind) || "previous".equals(kind) ? 68 : 64);
        slot.addView(icon, new FrameLayout.LayoutParams(FULL, size, Gravity.CENTER));
        controls.addView(slot, flex(1));
    }

    void keepScreen() {
        a.content.setKeepScreenOn(Api.prefs(a).getBoolean("screen", false));
    }

    void selectNav(String key) {
        recommendations = null;
        if ("搜索".equals(a.navSection) && !"搜索".equals(key)) {
            InputMethodManager ime = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
            ime.hideSoftInputFromWindow(a.content.getWindowToken(), 0);
        }
        a.navSection = key;
        for (int i = 0; i < tabs.length; i++) {
            boolean active = SECTIONS[i].equals(key);
            tabs[i].setSelected(active);
            tabs[i].setTextColor(active ? Color.WHITE : muted);
            tabs[i].setBackground(touch(active ? blue : 0, 26));
        }
        boolean playing = PLAYING.equals(key);
        int miniVisibility = playing ? View.GONE : View.VISIBLE;
        mini.setVisibility(miniVisibility);
        a.time.setVisibility(miniVisibility);
        a.bottomProgress.setVisibility(miniVisibility);
        a.content.setBackground(playing ? null : card(false));
        footer.getLayoutParams().height = dp(playing ? 134 : 92);
        controls.setPadding(playing ? dp(56) : 0, 0, playing ? dp(56) : 0, 0);
        if (seekRow != null) footer.removeView(seekRow);
        a.scrubbing = false;
        seekRow = details = empty = null;
        record = primary = emptyTitle = null;
    }

    void refreshTheme() {
        // Preserve edits, scroll position and the active service. While browsing,
        // defer rebuilding the controls until the user returns to Now Playing.
        if (PLAYING.equals(a.navSection) && !a.scrubbing && day != Home.light(a.getSharedPreferences("road", 0)))
            nowPlaying();
    }

    void nowPlaying() {
        if (day != Home.light(a.getSharedPreferences("road", 0))) {
            build(a);
            a.musicPage.keepScreen();
            a.musicPage.nowPlaying();
            return;
        }
        a.section = PLAYING;
        selectNav(PLAYING);
        a.clearPage();
        a.content.setPadding(0, 0, 0, 0);
        LinearLayout body = row(false);
        a.content.addView(body, FULL, FULL);
        LinearLayout cover = row(true);
        cover.setBackground(card(true));
        cover.setPadding(dp(22), dp(20), dp(22), dp(18));
        FrameLayout art = new FrameLayout(a) {
            protected void onMeasure(int w, int h) {
                int size = Math.min(dp(324), Math.min(MeasureSpec.getSize(w), MeasureSpec.getSize(h)));
                android.view.ViewGroup.LayoutParams lp = getChildAt(0).getLayoutParams();
                lp.width = lp.height = size;
                super.onMeasure(w, h);
            }
        };
        a.albumArt = new PlayerViews.Art(a, false);
        art.addView(a.albumArt, new FrameLayout.LayoutParams(0, 0, Gravity.CENTER));
        record = new Record(a);
        art.addView(record, FULL, FULL);
        cover.addView(art, grow());
        a.songTitle = line("", 27, ink, Gravity.CENTER);
        a.songTitle.setTypeface(null, Typeface.BOLD);
        a.songTitle.setPadding(0, dp(10), 0, 0);
        cover.addView(a.songTitle, FULL, dp(52));
        a.songArtist = line("", 18, muted, Gravity.CENTER);
        cover.addView(a.songArtist, FULL, dp(30));
        body.addView(cover, flex(42));
        FrameLayout right = new FrameLayout(a);
        right.setBackground(card(false));
        details = row(true);
        details.setPadding(dp(22), dp(12), dp(22), dp(14));
        a.lyricsView = new PlayerViews.Lyrics(a);
        a.lyricsView.setOnClickListener(v -> {
            if (a.service != null && a.service.current() != null && a.lyricEmpty.contains("重试"))
                a.loadPresentation(a.service.current());
        });
        details.addView(a.lyricsView, grow());
        a.playerStatus = line("", 16, muted, Gravity.CENTER);
        details.addView(a.playerStatus, FULL, dp(30));
        right.addView(details, FULL, FULL);
        empty = emptyState();
        right.addView(empty, FULL, FULL);
        LayoutParams rightSize = flex(58);
        rightSize.leftMargin = dp(16);
        body.addView(right, rightSize);
        seekRow = progress();
        footer.addView(seekRow, 0, new LayoutParams(FULL, dp(44)));
        ArtworkLoader.load(a.albumArt, a.coverUrl, 320);
        a.renderLyrics();
        refresh();
        a.changed();
    }

    private LinearLayout emptyState() {
        LinearLayout group = row(true);
        group.addView(new Wave(a), dp(238), dp(80));
        emptyTitle = line("暂无播放", 24, ink, Gravity.CENTER);
        emptyTitle.setTypeface(null, Typeface.BOLD);
        group.addView(emptyTitle, FULL, dp(74));
        LinearLayout actions = row(false);
        primary = line("", 19, Color.WHITE, Gravity.CENTER);
        primary.setBackground(touch(blue, 28));
        primary.setOnClickListener(v -> {
            if (MusicAccount.signedIn(a)) a.playlists();
            else MusicAccount.login(a);
        });
        actions.addView(primary, dp(152), dp(56));
        TextView search = line("搜索音乐", 19, accent, Gravity.CENTER);
        search.setBackground(touch(chip, 28));
        search.setOnClickListener(v -> a.search());
        LayoutParams gap = new LayoutParams(dp(152), dp(56));
        gap.leftMargin = dp(16);
        actions.addView(search, gap);
        group.addView(actions, FULL, dp(90));
        return group;
    }

    void refresh() {
        String source = MusicAccount.source(a);
        boolean bluetooth = MusicAccount.BLUETOOTH.equals(source);
        if (!source.equals(displayedSource)) {
            boolean changed = displayedSource != null;
            displayedSource = source;
            tabs[0].setText(bluetooth ? "蓝牙播放" : "正在播放");
            tabs[3].setText(MusicRadio.label(a));
            for (int i = 1; i < tabs.length; i++) {
                tabs[i].setEnabled(!bluetooth);
                tabs[i].setAlpha(bluetooth ? .4f : 1f);
            }
            // Do not leave results or playlist actions from an old provider on screen.
            if (changed && !PLAYING.equals(a.navSection)) {
                a.nowPlaying();
                return;
            }
        }
        if (MusicHeart.isHeart(a.service)) {
            a.mode.setContentDescription(MusicRadio.label(a) + " · 按推荐顺序续播");
        }
        if (recommendations != null) recommendations.syncSelection();
        if (details == null) return;
        boolean track = a.service != null && a.service.current() != null;
        // The first layout can precede onServiceConnected on KitKat.
        if (a.service != null) bluetooth = a.service.isBluetooth();
        int info = track || bluetooth ? View.VISIBLE : View.GONE;
        details.setVisibility(info);
        empty.setVisibility(info == View.VISIBLE ? View.GONE : View.VISIBLE);
        if (empty.getVisibility() == View.VISIBLE) {
            boolean signedIn = MusicAccount.signedIn(a);
            boolean loading = a.service != null && a.service.channel != null && a.service.channel.loadingRadio();
            String radio = MusicRadio.label(a);
            emptyTitle.setText(loading ? "正在加载" + radio + "…" : signedIn ? "点播放收听" + radio : "暂无播放");
            primary.setText(signedIn ? "我的歌单" : "扫码登录");
        }
        record.setVisibility(track ? View.GONE : View.VISIBLE);
        a.albumArt.setVisibility(track ? View.VISIBLE : View.GONE);
        a.songTitle.setVisibility(track ? View.VISIBLE : View.GONE);
        a.songArtist.setVisibility(track ? View.VISIBLE : View.GONE);
        a.seek.setEnabled(track && !bluetooth && a.service.ready && a.service.duration() > 0);
    }

    /** The selected mode stays in the player. Only the visible glyph changes for radio queues. */
    private final class ModeIcon extends PlayerViews.Icon {
        final Paint pulse = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path = new Path();

        ModeIcon(Runnable action) {
            super(MusicPage.this.a, "order", "顺序播放", action);
            pulse.setStyle(Paint.Style.STROKE);
            pulse.setStrokeCap(Paint.Cap.ROUND);
            pulse.setStrokeJoin(Paint.Join.ROUND);
            pulse.setStrokeWidth(3.2f);
            pulse.setColor(day ? 0xffd93159 : 0xffff6589);
            path.moveTo(-17, 0);
            path.lineTo(-10, 0); path.lineTo(-6, -6); path.lineTo(-1, 12);
            path.lineTo(5, -13); path.lineTo(9, 0); path.lineTo(17, 0);
        }

        @Override protected void onDraw(Canvas c) {
            if (!MusicHeart.isHeart(a.service)) {
                super.onDraw(c);
                return;
            }
            int save = c.save();
            c.translate(getWidth() / 2f, getHeight() / 2f);
            float size = factor * (isPressed() ? .88f : 1f);
            c.scale(size, size);
            c.drawPath(path, pulse);
            c.restoreToCount(save);
        }
    }

    private void heart(int offset) {
        if (MusicAccount.BLUETOOTH.equals(MusicAccount.source(a))) return;
        a.section = HEART;
        selectNav(HEART);
        a.clearPage();
        a.content.setPadding(dp(20), dp(14), dp(20), dp(10));
        HeartList list = new HeartList();
        recommendations = list;
        list.load(offset);
    }

    /** Browsing and changing batches never touch the active queue until a song is selected. */
    private final class HeartList extends BaseAdapter {
        final int version = a.pageVersion;
        final String label = MusicRadio.label(a);
        final TextView status = line("", 16, muted, Gravity.LEFT);
        final Button all = button("播放全部", () -> play(0));
        final Button more = button("换一批", this::refreshBatch);
        final ListView rows = new ListView(a);
        final String source = MusicAccount.source(a);
        ArrayList<Track> songs;
        Track selected;
        boolean[] liked;
        boolean loading, playWhenReady;
        int nextOffset;

        HeartList() {
            LinearLayout actions = row(false);
            TextView title = line(label, 22, ink, Gravity.LEFT);
            title.setTypeface(null, Typeface.BOLD);
            actions.addView(title, dp(120), FULL);
            actions.addView(all, dp(180), dp(48));
            LayoutParams gap = new LayoutParams(dp(112), dp(48));
            gap.leftMargin = dp(12);
            actions.addView(more, gap);
            status.setPadding(dp(18), 0, 0, 0);
            actions.addView(status, flex(1));
            a.content.addView(actions, FULL, dp(56));
            rows.setCacheColorHint(Color.TRANSPARENT);
            rows.setDivider(new ColorDrawable(day ? 0x170c2c60 : 0x20ffffff));
            rows.setDividerHeight(1);
            rows.setAdapter(this);
            rows.setOnItemClickListener((list, v, index, id) -> play(index));
            LayoutParams body = grow();
            body.topMargin = dp(12);
            a.content.addView(rows, body);
            enable(all, false);
        }

        private boolean active() {
            return recommendations == this && a.pageVersion == version && !a.isDestroyed()
                    && !owner(a).isFinishing() && source.equals(MusicAccount.source(a));
        }

        private void enable(Button button, boolean enabled) {
            button.setEnabled(enabled);
            button.setAlpha(enabled ? 1f : .5f);
        }

        void load(int offset) {
            nextOffset = offset;
            if (!MusicAccount.signedIn(a)) {
                status.setText("登录后可获取推荐");
                more.setText("扫码登录");
                return;
            }
            loading = true;
            enable(more, false);
            status.setText("正在获取推荐…");
            MusicRadio.request(a, offset, (result, error) -> {
                if (!active()) return;
                loading = false;
                enable(more, true);
                if (error == null && result != null) {
                    try {
                        JSONArray items = result.getJSONArray("items");
                        ArrayList<Track> batch = Track.parse(items);
                        if (!batch.isEmpty()) {
                            liked = new boolean[batch.size()];
                            for (int i = 0; i < batch.size(); i++) liked[i] = items.getJSONObject(i).optBoolean("liked");
                            songs = batch;
                            nextOffset = MusicRadio.next(result);
                            notifyDataSetChanged();
                            all.setText("播放全部 · " + songs.size() + " 首");
                            all.setTextColor(Color.WHITE);
                            all.setBackground(touch(blue, 14));
                            enable(all, true);
                            status.setText("根据红心歌曲推荐，播完自动续播");
                            if (playWhenReady) play(0);
                            return;
                        }
                    } catch (org.json.JSONException | RuntimeException invalid) {
                        error = label + "响应异常，请重试";
                    }
                }
                status.setText(TextUtils.isEmpty(error) ? "暂时没有推荐，请重试" : error);
                more.setText(result != null && "LOGIN_REQUIRED".equals(result.optString("code")) ? "扫码登录" : "重试");
            });
        }

        void refreshBatch() {
            if (!active() || loading) return;
            if (!MusicAccount.signedIn(a) || "扫码登录".contentEquals(more.getText())) {
                MusicAccount.login(a);
                more.setText("重试");
            } else heart(nextOffset);
        }

        void play(int index) {
            if (!active()) return;
            if (loading) {
                playWhenReady = true;
                return;
            }
            if (songs == null) {
                refreshBatch();
                if (recommendations != null && recommendations.loading) recommendations.playWhenReady = true;
                return;
            }
            if (a.service == null) {
                Toast.makeText(a, "正在连接播放服务，请稍后重试", Toast.LENGTH_SHORT).show();
                return;
            }
            a.service.playQueue(songs, index, true, MusicHeart.PATH, nextOffset, false);
        }

        void syncSelection() {
            if (songs == null) return;
            Track current = a.service == null ? null : a.service.current();
            boolean changed = selected != current;
            selected = current;
            if (!a.likeBusy && !TextUtils.isEmpty(a.displayedId)) {
                for (int i = 0; i < songs.size(); i++) {
                    if (liked[i] != a.liked && a.displayedId.equals(songs.get(i).id)) {
                        liked[i] = a.liked;
                        changed = true;
                    }
                }
            }
            if (changed) notifyDataSetChanged();
        }

        @Override public int getCount() { return songs == null ? 0 : songs.size(); }
        @Override public Track getItem(int position) { return songs.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout item = (LinearLayout) recycled;
            if (item == null) {
                item = row(false);
                item.setLayoutParams(new AbsListView.LayoutParams(FULL, dp(72)));
                StateListDrawable background = new StateListDrawable();
                background.addState(new int[]{android.R.attr.state_pressed},
                        round(day ? 0xffc1d9ff : 0xff33598d, dp(12)));
                background.addState(new int[]{android.R.attr.state_activated}, round(chip, dp(12)));
                background.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
                item.setBackground(background);
                item.addView(line("", 17, muted, Gravity.CENTER), dp(54), FULL);
                LinearLayout info = row(true);
                info.addView(line("", 19, ink, Gravity.LEFT), FULL, dp(31));
                info.addView(line("", 15, muted, Gravity.LEFT), FULL, dp(24));
                item.addView(info, flex(1));
                item.addView(line("♥  已喜欢", 16, day ? 0xffc32d51 : 0xffff85a4, Gravity.CENTER), dp(112), FULL);
            }
            Track t = getItem(position);
            // A repeated song shares a like state but only one occurrence is selected.
            boolean active = selected == t;
            TextView index = (TextView)item.getChildAt(0);
            index.setText(Integer.toString(position + 1));
            index.setTextColor(active ? accent : muted);
            LinearLayout info = (LinearLayout)item.getChildAt(1);
            TextView title = (TextView)info.getChildAt(0);
            title.setText(t.name);
            title.setTextColor(active ? accent : ink);
            item.setActivated(active);
            ((TextView)info.getChildAt(1)).setText(TextUtils.isEmpty(t.album) ? t.artist : t.artist + " · " + t.album);
            item.getChildAt(2).setVisibility(liked[position] ? View.VISIBLE : View.INVISIBLE);
            return item;
        }
    }

    private LinearLayout progress() {
        LinearLayout row = row(false);
        a.elapsed = line("0:00", 17, muted, Gravity.CENTER);
        a.total = line("0:00", 17, muted, Gravity.CENTER);
        row.addView(a.elapsed, dp(75), FULL);
        // KitKat's AbsSeekBar can stretch replacement drawables to the full touch area.
        // Keep its drag, accessibility and key handling, drawing both parts on one centerline.
        SeekBar seek = new SeekBar(a) {
            final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
            protected synchronized void onDraw(Canvas canvas) {
                float l = getPaddingLeft(), r = getWidth() - getPaddingRight(), y = getHeight() * .5f;
                float x = l + (r - l) * getProgress() / getMax();
                brush.setStrokeCap(Paint.Cap.ROUND);
                brush.setStrokeWidth(dp(5));
                brush.setColor(color(-0xd8d8d2));
                canvas.drawLine(l, y, r, y, brush);
                brush.setColor(blue);
                canvas.drawLine(l, y, x, y, brush);
                canvas.drawCircle(x, y, dp(9), brush);
            }
        };
        a.seek = seek;
        seek.setMax(1000);
        seek.setPadding(dp(10), 0, dp(10), 0);
        seek.setBackground(null);
        seek.setContentDescription("播放进度");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar bar) { a.scrubbing = true; }
            public void onProgressChanged(SeekBar bar, int position, boolean user) {
                if (user && a.service != null && a.elapsed != null)
                    a.elapsed.setText(a.clock((int) (a.service.duration() * (long)position / 1000)));
            }
            public void onStopTrackingTouch(SeekBar bar) {
                a.scrubbing = false;
                if (a.service != null && bar.isEnabled())
                    a.service.seek((int) (a.service.duration() * (long)bar.getProgress() / 1000));
            }
        });
        row.addView(seek, flex(1));
        row.addView(a.total, dp(75), FULL);
        return row;
    }

    /** A static record replaces the cover while no song is selected. No bitmaps or timers. */
    private static final class Record extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Shader shine, label;
        Record(Context context) {
            super(context);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            shine = new SweepGradient(0, 0, new int[]{0xff0d1729,0xff233954,0xff0e192d,
                    0xff101c31,0xff334d70,0xff0c172c,0xff17263d,0xff0d1729}, null);
            label = new LinearGradient(-27,-27,24,28,0xff72d3ff,0xff3262e7,Shader.TileMode.CLAMP);
        }
        protected void onDraw(Canvas c) {
            c.translate(getWidth() * .5f, getHeight() * .5f);
            float unit = Math.min(getWidth(), getHeight()) / 236f;
            c.scale(unit, unit);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x18081123);
            c.drawCircle(0, 6, 99, paint);
            paint.setColor(0xff081932);
            paint.setShader(shine);
            c.drawCircle(0, 0, 98, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(.7f);
            paint.setColor(0x2697c9ff);
            for (int r = 44; r < 96; r += 4) c.drawCircle(0, 0, r, paint);
            paint.setColor(0x48d4e9ff);
            c.drawCircle(0, 0, 98, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setShader(label);
            c.drawCircle(0, 0, 36, paint);
            paint.setShader(null);
            paint.setStrokeWidth(4);
            c.drawLine(-5, 7, -5, -10, paint);
            c.drawLine(-5, -10, 13, -14, paint);
            c.drawLine(13, -14, 13, 4, paint);
            c.drawCircle(-10, 9, 6, paint);
            c.drawCircle(8, 5, 6, paint);
        }
    }

    private static final class Wave extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        static final int[] H = {5,10,6,15,23,11,33,24,9,18,30,39,19,12,26,17,28,20,12,6,10,4};
        Wave(Context context) {
            super(context);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            paint.setShader(new LinearGradient(0,0,w,0,new int[]{0xff69beff,0xff3674f8,0xff85b3ff},null,Shader.TileMode.CLAMP));
            paint.setStrokeWidth(w / 40f);
        }
        protected void onDraw(Canvas c) {
            float step = (float)getWidth() / H.length, mid = getHeight() / 2f;
            for (int i = 0; i < H.length; i++) {
                float x = (i + .5f) * step, y = mid * H[i] / 44f;
                c.drawLine(x, mid-y, x, mid+y, paint);
            }
        }
    }
}
