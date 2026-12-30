import com.android.tools.smali.baksmali.Baksmali;
import com.android.tools.smali.baksmali.BaksmaliOptions;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.smali.Smali;
import com.android.tools.smali.smali.SmaliOptions;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/** Reproducible single-dex input for the launcher, restricted to the supplied QQ rc.4 binary. */
public final class Integrate {
    private static final String PKG = "io/github/yuntumusic/qq/";
    private static final String TYPE = "L" + PKG;
    private static final Path ROOT = Path.of("smali"), CLASSES = ROOT.resolve(PKG);
    private static final Opcodes API = Opcodes.forApi(19);

    private static void require(boolean ok, String error) throws IOException {
        if (!ok) throw new IOException(error);
    }

    private static void decode(Path dex) throws IOException {
        var options = new BaksmaliOptions();
        options.apiLevel = 19;
        require(Baksmali.disassembleDexFile(DexFileFactory.loadDexFile(dex.toFile(), API),
                ROOT.toFile(), 2, options), "Cannot disassemble " + dex);
    }

    private static String once(String code, String before, String after) throws IOException {
        int i = code.indexOf(before);
        require(i >= 0 && i == code.lastIndexOf(before), "Expected one match for " + before);
        return code.substring(0, i) + after + code.substring(i + before.length());
    }

    private static String method(String code, String signature, String body) throws IOException {
        int i = code.indexOf(".method " + signature);
        int end = code.indexOf(".end method", i);
        require(i >= 0 && end >= 0, "Missing method " + signature);
        String replacement = body == null ? "" : ".method " + signature + "\n" + body + "\n.end method";
        return code.substring(0, i) + replacement + code.substring(end + ".end method".length());
    }

    /** Route old UI entry points into the source-built page without changing the rc.4 callbacks. */
    private static String delegate(String code, String signature, int args) throws IOException {
        int n = args + 1;
        String result = signature.substring(signature.indexOf(')') + 1);
        String suffix = result.equals("I") ? "" : "-object";
        String end = result.equals("V") ? "return-void" : "move-result" + suffix + " p0\n    return" + suffix + " p0";
        return method(code, "private " + signature, ".registers " + n
                + "\n    iget-object p0, p0, " + TYPE + "MainActivity;->musicPage:" + TYPE + "MusicPage;"
                + "\n    invoke-virtual/range {p0 .. p" + args + "}, " + TYPE + "MusicPage;->" + signature
                + "\n    " + end);
    }

    private static String literal(String text) {
        StringBuilder encoded = new StringBuilder();
        for (char ch : text.toCharArray()) {
            if (ch == '\n') encoded.append("\\n");
            else if (ch < 128) encoded.append(ch);
            else encoded.append(String.format(Locale.US, "\\u%04x", (int) ch));
        }
        return encoded.toString();
    }

    private static void activity() throws IOException {
        Path file = CLASSES.resolve("MainActivity.smali");
        String code = Files.readString(file);
        code = once(code, ".field private service:", ".field musicPage:" + TYPE + "MusicPage;\n.field service:");
        code = once(code, "invoke-direct {p0}, " + TYPE + "MainActivity;->removeOldOverlayLogs()V", "");
        code = once(code, "invoke-direct {p0}, " + TYPE + "MainActivity;->immersive()V", "");
        for (String obsolete : List.of("removeOldOverlayLogs()V", "immersive()V", "settings()V", "chooseSource()V", "login()V",
                "login(Ljava/lang/String;)V", "logout()V", "pollQr(Ljava/lang/String;ILandroid/widget/TextView;)V",
                "addActionIcon(Landroid/widget/LinearLayout;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Runnable;)" + TYPE + "PlayerViews$Icon;",
                "addIcon(Landroid/widget/LinearLayout;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Runnable;I)" + TYPE + "PlayerViews$Icon;",
                "transparencyControl(Landroid/widget/LinearLayout;Ljava/lang/String;Z)Landroid/widget/SeekBar;")) {
            code = method(code, "private " + obsolete, null);
        }
        code = code.replaceAll("(?s)\\.method static synthetic access\\$(1800|4900|5000|5200|5500|5800)\\(.*?\\.end method", "");
        code = once(code, ".field private sourceChoice:Landroid/widget/TextView;", "");
        int sourceLabel = code.indexOf("iget-object v2, p0, " + TYPE + "MainActivity;->sourceChoice:");
        int seek = code.indexOf("iget-object v2, p0, " + TYPE + "MainActivity;->seek:", sourceLabel);
        require(sourceLabel >= 0 && seek > sourceLabel && seek - sourceLabel < 800, "Unexpected source control code");
        code = code.substring(0, sourceLabel) + code.substring(seek);
        code = method(code, "private build()V", """
                .registers 1
                invoke-static {p0}, Lio/github/yuntumusic/qq/MusicPage;->build(Lio/github/yuntumusic/qq/MainActivity;)V
                return-void
                """);
        code = method(code, "private account()V", """
                .registers 1
                invoke-static {p0}, Lio/github/yuntumusic/qq/MusicAccount;->login(Landroid/app/Activity;)V
                return-void
                """);
        code = delegate(code, "nowPlaying()V", 0);
        code = delegate(code, "keepScreen()V", 0);
        code = delegate(code, "selectNav(Ljava/lang/String;)V", 1);
        code = delegate(code, "dp(F)I", 1);
        code = delegate(code, "bg(I)Landroid/graphics/drawable/GradientDrawable;", 1);
        code = delegate(code, "button(Ljava/lang/String;Ljava/lang/Runnable;)Landroid/widget/Button;", 2);
        code = delegate(code, "edit(Ljava/lang/String;Ljava/lang/String;)Landroid/widget/EditText;", 2);
        code = delegate(code, "text(Ljava/lang/String;II)Landroid/widget/TextView;", 3);
        // Bind via the registered Home activity, including when the child is
        // swiped away before onServiceConnected. Balance that exact binding.
        String bindArgs = "Landroid/content/Intent;Landroid/content/ServiceConnection;I)Z";
        code = once(code, "invoke-virtual {p0, p1, v0, v1}, Landroid/app/Activity;->bindService(" + bindArgs,
                "invoke-static {p0, p1, v0, v1}, " + TYPE + "MusicPage;->bindPlayback(Landroid/app/Activity;" + bindArgs
                + "\n    move-result v0\n    iput-boolean v0, p0, " + TYPE + "MainActivity;->bound:Z");
        code = once(code, "invoke-virtual {p0, v0}, Landroid/app/Activity;->unbindService(Landroid/content/ServiceConnection;)V",
                "invoke-static {p0, v0}, " + TYPE + "MusicPage;->unbindPlayback(Landroid/app/Activity;Landroid/content/ServiceConnection;)V");
        code = once(code, "invoke-virtual {p1, v0, v0}, Landroid/view/Window;->setFlags(II)V", "");
        String progress = "invoke-direct {p0}, " + TYPE + "MainActivity;->updateProgress()V";
        int mark = code.lastIndexOf(progress);
        require(mark > code.indexOf(".method public changed()V"), "Missing player state callback");
        code = code.substring(0, mark) + """
                iget-object v0, p0, Lio/github/yuntumusic/qq/MainActivity;->musicPage:Lio/github/yuntumusic/qq/MusicPage;
                invoke-virtual {v0}, Lio/github/yuntumusic/qq/MusicPage;->refresh()V
                """ + code.substring(mark);
        code = code.replace(literal("云途音乐·QQ"), "暂无播放")
                .replace(literal("让喜欢的音乐，一路相伴"), "")
                .replace(literal("歌单 / FM / 搜索"), "")
                .replace(literal("选一首歌，开始旅途"), "")
                .replace(literal("从歌单、FM 或搜索中\n选一首喜欢的歌"), "")
                .replace(literal("输入关键词，再选择搜索分类"), "");
        int start = code.indexOf(".method private loadPresentation(");
        int end = code.indexOf(".end method", start);
        String block = code.substring(start, end);
        code = code.substring(0, start) + once(block, TYPE + "Api;->request(",
                TYPE + "MusicFrame;->request(") + code.substring(end);
        // Share only package-local access with the replacement UI. Dalvik uses invoke-virtual
        // for package-private methods, including calls from synthetic accessors.
        String hooks = "(clearPage|choosePlaylist|loadPresentation|nowPlaying|playlists|fm|search|queue|renderLyrics|togglePlayback|toggleLike|clock)";
        code = code.replace(".field private ", ".field ")
                .replaceAll("\\.method private " + hooks + "\\(", ".method $1(")
                .replaceAll("invoke-direct(/range)? (\\{[^}]+\\}, " + TYPE + "MainActivity;->)" + hooks + "\\(",
                        "invoke-virtual$1 $2$3(");
        Files.writeString(file, code);
        // The launcher owns the startup decision. Rebinding a music page after
        // pause/stop must not re-run StartupPlayback on a newly created service.
        Path connection = CLASSES.resolve("MainActivity$1.smali");
        Files.writeString(connection, once(Files.readString(connection),
                "invoke-virtual {p1}, " + TYPE + "PlaybackService;->startAfterLaunch()V", ""));
        // Dashboard artwork uses the player's existing request queue and image cache.
        Path art = CLASSES.resolve("PlayerViews$Art.smali");
        Files.writeString(art, once(Files.readString(art), ".class final " + TYPE + "PlayerViews$Art;",
                ".class " + TYPE + "PlayerViews$Art;"));
        Path icon = CLASSES.resolve("PlayerViews$Icon.smali");
        Files.writeString(icon, once(Files.readString(icon), ".class final " + TYPE + "PlayerViews$Icon;",
                ".class " + TYPE + "PlayerViews$Icon;"));
        Path graphics = CLASSES.resolve("PlayerViews.smali");
        Files.writeString(graphics, method(Files.readString(graphics), "static density(Landroid/content/Context;)F", """
                .registers 1
                invoke-static {p0}, Lio/github/yuntumusic/qq/MusicPage;->scale(Landroid/content/Context;)F
                move-result p0
                return p0
                """));
        // Day/night colors for the retained list and canvas UI. Match only inline ARGB constants.
        try (var paths = Files.list(CLASSES)) {
            for (Path path : paths.toList()) {
                if (!path.getFileName().toString().matches("(MainActivity|PlayerViews)(\\$.*)?\\.smali")) continue;
                String source = Files.readString(path).replace(literal("云途音乐·QQ"), "专辑封面")
                        .replace(literal("连接 / 登录"), "扫码登录")
                        .replace(literal("打开账号和设置"), "请使用手机扫码")
                        .replace(literal("还没有可编辑的歌单，请先在QQ 音乐创建"), "请先在手机音乐应用中创建歌单");
                source = source.replaceAll("(?m)^(\\s*const ([vp]\\d+), -0x[0-9a-f]{5,6})$",
                        "$1\n    invoke-static/range {$2 .. $2}, " + TYPE + "MusicPage;->color(I)I\n    move-result $2");
                Files.writeString(path, source);
            }
        }
    }

    private static void service() throws IOException {
        Path file = CLASSES.resolve("PlaybackService.smali");
        String code = Files.readString(file).replace("\r\n", "\n");
        // Preserve the once-per-service startup guard, but do not post an ongoing
        // notification when the player has no song to resume.
        Path startup = CLASSES.resolve("StartupPlayback.smali");
        String resume = Files.readString(startup).replace("\r\n", "\n");
        String empty = "const-string v1, \"" + literal("请先选择歌曲，下一次启动时自动播放") + "\"\n\n    "
                + "invoke-virtual {v0, v1}, " + TYPE + "PlaybackService;->startupStatus(Ljava/lang/String;)V";
        resume = once(resume, empty, "");
        // The old terminal messages also posted a permanent foreground notification.
        // Keep its temporary network wait, release it on cancel/timeout.
        String status = TYPE + "PlaybackService;->startupStatus(Ljava/lang/String;)V";
        String finish = TYPE + "MusicFrame;->endResume(" + TYPE + "PlaybackService;Ljava/lang/String;)V";
        String disabled = "const-string v1, \"" + literal("自动播放已关闭") + "\"\n\n    ";
        Files.writeString(startup, once(resume, disabled + "invoke-virtual {v0, v1}, " + status,
                disabled + "invoke-static {v0, v1}, " + finish));
        Path attempt = CLASSES.resolve("StartupPlayback$1.smali");
        String retry = Files.readString(attempt);
        for (String args : List.of("{v0, v1}, ", "{v0, v2}, ")) {
            retry = once(retry, "invoke-virtual " + args + status, "invoke-static " + args + finish);
        }
        Files.writeString(attempt, retry);
        code = method(code, "public floatingError()Ljava/lang/String;", null);
        code = method(code, "public setFloatingEnabled(Z)V", null);
        code = method(code, "public setUiVisible(Z)V", """
                .registers 2
                iput-boolean p1, p0, Lio/github/yuntumusic/qq/PlaybackService;->uiVisible:Z
                invoke-virtual {p0}, Lio/github/yuntumusic/qq/PlaybackService;->updateMusicFrame()V
                return-void
                """);
        code = method(code, "public onStartCommand(Landroid/content/Intent;II)I", """
                .registers 4
                invoke-static {p0, p1}, Lio/github/yuntumusic/qq/MusicFrame;->command(Lio/github/yuntumusic/qq/PlaybackService;Landroid/content/Intent;)I
                move-result p2
                return p2
                """);
        code = once(code, ".field private ready:Z", ".field ready:Z");
        for (String field : List.of("final handler", "final mediaTick", "stallCheck", "wantsPlay", "player", "stopped", "generation", "listener")) {
            code = once(code, ".field private " + field + ":", ".field " + field + ":");
        }
        String seek = "invoke-virtual {v0, p1}, " + TYPE + "AsyncPlayer;->seek(I)V";
        code = once(code, seek, seek + "\n    invoke-virtual {p0}, " + TYPE + "PlaybackService;->updateMusicFrame()V");
        int failedStart = code.indexOf(".method private failed(");
        int failedEnd = code.indexOf(".end method", failedStart);
        String failed = code.substring(failedStart, failedEnd);
        code = code.substring(0, failedStart) + once(failed, "return-void", """
                const/4 v0, 0x1
                invoke-virtual {p0, v0}, Landroid/app/Service;->stopForeground(Z)V
                invoke-virtual {p0}, Landroid/app/Service;->stopSelf()V
                return-void
                """) + code.substring(failedEnd);
        code = once(code, ".field private floatingPlayer:", ".field channel:");
        code = code.replace("->floatingPlayer:", "->channel:").replace("FloatingPlayer", "MusicFrame");
        code = code.replace(literal("云途音乐·QQ"), "音乐");
        for (String[] pair : List.of(new String[]{"v5", "v6"}, new String[]{"v0", "v1"})) {
            String target = pair[0], clazz = pair[1];
            String create = "invoke-direct {" + target + ", p0, " + clazz
                    + "}, Landroid/content/Intent;-><init>(Landroid/content/Context;Ljava/lang/Class;)V";
            String type = "const-class " + clazz + ", ";
            String original = type + TYPE + "MainActivity;\n\n    " + create;
            String launch = type + "Lcn/lightroad/home/Home;\n\n    " + create
                    + "\n    const-string " + clazz + ", \"cn.lightroad.home.MUSIC\""
                    + "\n    invoke-virtual {" + target + ", " + clazz
                    + "}, Landroid/content/Intent;->setAction(Ljava/lang/String;)Landroid/content/Intent;";
            code = once(code, original, launch);
        }
        Files.writeString(file, mediaFocus(heartQueues(cloudQueues(code))));
        Path tick = CLASSES.resolve("PlaybackService$1.smali");
        String clock = Files.readString(tick).replace("updateFloatingPlayer", "updateMusicFrame");
        String call = "->updateMusicFrame()V";
        require(clock.contains(call), "Missing playback clock");
        // MusicFrame now posts the next tick only while playback is active.
        Files.writeString(tick, clock.substring(0, clock.indexOf(call) + call.length()) + "\n    return-void\n.end method\n");
        Path async = CLASSES.resolve("AsyncPlayer.smali");
        String worker = Files.readString(async);
        for (String field : List.of("final worker", "final poll", "volatile closed")) {
            worker = once(worker, ".field private " + field + ":", ".field " + field + ":");
        }
        // A paused seek must update the cached position even though polling is suspended.
        String seekStart = "new-instance v0, " + TYPE + "AsyncPlayer$8;";
        worker = once(worker, seekStart, "iput p1, p0, " + TYPE + "AsyncPlayer;->position:I\n    " + seekStart);
        Files.writeString(async, worker);
        queueHighlight();
    }

    /** Only a deliberate media command can enable the legacy head unit fallback.
     * StartupPlayback calls play() directly. Completion calls next(false). */
    private static String mediaFocus(String code) throws IOException {
        String player = TYPE + "PlaybackService;";
        for (String name : List.of("audio", "hasFocus", "resumeOnFocus", "lastProgressAt",
                "bluetooth", "bluetoothFocusSuppressed")) {
            code = once(code, ".field private " + name + ":", ".field " + name + ":");
        }
        for (String method : List.of("acquireFocus()Z", "releaseFocus()V")) {
            code = once(code, ".method private " + method, ".method " + method);
            code = code.replace("invoke-direct {p0}, " + player + "->" + method,
                    "invoke-virtual {p0}, " + player + "->" + method);
        }
        // A Bluetooth focus callback can be queued while the source is being changed.
        // Keep registration of media controls in rc.4, but scope the focus listener to one request.
        code = once(code, "invoke-virtual {v0, p0, v1, v2}, Landroid/media/AudioManager;->requestAudioFocus(Landroid/media/AudioManager$OnAudioFocusChangeListener;II)I",
                "invoke-static {v0, p0, v1, v2}, " + TYPE + "MusicFocus;->request(Landroid/media/AudioManager;" + player + "II)I");
        code = method(code, "releaseFocus()V", ".registers 1\n    invoke-static {p0}, "
                + TYPE + "MusicFocus;->release(" + player + ")V\n    return-void");
        // Phone-originated playback uses a different path from a local PLAY button.
        // Keep the original checks for OEM ownership, focus loss and pending resume.
        int from = code.indexOf(".method private bluetoothChanged()V");
        int to = code.indexOf(".end method", from);
        require(from >= 0 && to > from, "Missing Bluetooth status listener");
        code = code.substring(0, from) + once(code.substring(from, to),
                "invoke-virtual {p0}, " + player + "->acquireFocus()Z",
                "invoke-static {p0}, " + TYPE + "MusicBluetooth;->phoneStarted(" + player + ")Z")
                + code.substring(to);
        Path source = CLASSES.resolve("BluetoothSource.smali");
        String bt = Files.readString(source).replace("\r\n", "\n");
        for (String name : List.of("volatile epoch", "volatile controlVersion", "volatile closed", "final worker", "peer",
                "final context", "final connection", "final main", "bound", "remote", "callback")) {
            bt = once(bt, ".field private " + name + ":", ".field " + name + ":");
        }
        // The service can stop as soon as a saved online queue replaces Bluetooth.
        // Keep the receiver binding alive until the worker finishes releasing the route.
        String context = "iput-object p1, p0, " + TYPE + "BluetoothSource;->context:Landroid/content/Context;";
        bt = once(bt, context, "invoke-virtual {p1}, Landroid/content/Context;->getApplicationContext()Landroid/content/Context;\n"
                + "    move-result-object p1\n    " + context);
        int close = bt.indexOf(".method close(Z)V");
        int unbind = bt.indexOf("iget-boolean v0, p0, " + TYPE + "BluetoothSource;->bound:Z", close);
        int endClose = bt.indexOf(".end method", close);
        require(close >= 0 && unbind > close && endClose > unbind
                && bt.substring(unbind, endClose).contains("BluetoothSource$10;"), "Unexpected A2DP close");
        bt = bt.substring(0, unbind) + "invoke-static {p0, p1}, " + TYPE + "MusicBluetooth;->finish("
                + TYPE + "BluetoothSource;Z)V\n    return-void\n" + bt.substring(endClose);
        Files.delete(CLASSES.resolve("BluetoothSource$10.smali"));
        bt = once(bt, literal("其他音源正在使用音频，请稍后播放"), literal("蓝牙未取得音频焦点，请重试"));
        String call = "call(ILjava/lang/Object;Z)Ljava/lang/Object;";
        bt = once(bt, ".method private " + call, ".method " + call);
        String target = TYPE + "BluetoothSource;->" + call;
        Files.writeString(source, bt.replaceAll("invoke-direct (\\{[^}]+\\}, " + Pattern.quote(target) + ")",
                "invoke-virtual $1"));
        code = method(code, "private startReady()V", ".registers 1\n    invoke-static {p0}, "
                + TYPE + "MusicFocus;->start(" + player + ")V\n    return-void");
        for (String entry : List.of("toggle()V", "playQueue(Ljava/util/ArrayList;IZLjava/lang/String;IZ)V",
                "select(I)V", "previous()V", "next(Z)V")) {
            int at = code.indexOf(".method public " + entry + "\n");
            int regs = code.indexOf(".registers ", at);
            require(at >= 0 && regs > at && regs < code.indexOf(".end method", at), "Missing " + entry);
            int end = code.indexOf('\n', regs);
            boolean next = entry.equals("next(Z)V");
            String mark = "\n    invoke-static " + (next ? "{p0, p1}" : "{p0}") + ", " + TYPE
                    + "MusicFocus;->manual(" + player + (next ? "Z" : "") + ")V";
            code = code.substring(0, end) + mark + code.substring(end);
        }
        return code;
    }

    /** Delegate only the heart queue. The original paths remain intact for playlists, FM and BT. */
    private static String heartGuard(String code, String signature, String after, String check, String result)
            throws IOException {
        int start = code.indexOf(".method " + signature + "\n");
        int pos = code.indexOf(after, start);
        require(start >= 0 && pos > start && pos < code.indexOf(".end method", start),
                "Missing recommendation hook " + signature);
        pos += after.length();
        boolean manual = signature.equals("public next(Z)V");
        String call = "invoke-static " + (manual ? "{p0, p1}" : "{p0}") + ", " + TYPE + "MusicHeart;->"
                + check + "(" + TYPE + "PlaybackService;" + (manual ? "Z" : "") + ")Z";
        return code.substring(0, pos) + "\n    " + call + "\n    move-result v0\n    if-eqz v0, :ordinary_queue"
                + "\n    " + result + "\n    :ordinary_queue\n" + code.substring(pos);
    }

    private static String heartQueues(String code) throws IOException {
        String player = TYPE + "PlaybackService;";
        for (String field : List.of("fm", "playing", "index", "pagePath", "pageOffset", "queueRevision",
                "skippedFmBatches", "pendingUnavailable", "state", "final queue", "final unavailableTracks")) {
            code = once(code, ".field private " + field + ":", ".field " + field + ":");
        }
        code = once(code, ".field generation:I", ".field generation:I\n.field heartTicket:I");
        for (String method : List.of("changed", "failed", "load", "loadContinuation", "releasePlayer", "resetUnavailable")) {
            code = once(code, ".method private " + method + "(", ".method " + method + "(");
            code = code.replaceAll("invoke-direct (\\{[^}]+\\}, " + player + "->" + method + "\\()", "invoke-virtual $1");
        }
        // Run after rc.4's startup cancellation, BT dispatch and the empty-queue check.
        code = heartGuard(code, "public next(Z)V", "\n    :cond_20\n", "next", "return-void");
        code = heartGuard(code, "private advanceUnavailable()V", ".registers 7", "skipUnavailable", "return-void");
        code = heartGuard(code, "public play()V", "iput-boolean v0, p0, " + player + "->wantsPlay:Z",
                "resumePending", "return-void");
        code = heartGuard(code, "public cycleMode()V", ".registers 4", "isHeart", "return-void");
        code = heartGuard(code, "public mode()Ljava/lang/String;", ".registers 2", "isHeart",
                "const-string v0, \"order\"\n    return-object v0");
        code = heartGuard(code, "public queueLoading()Z", ".registers 2", "loading", "return v0");
        return once(code, "const-string v0, \"" + literal("私人 FM") + "\"",
                "invoke-static {p0}, " + TYPE + "MusicHeart;->radioStatus(" + player + ")Ljava/lang/String;"
                + "\n    move-result-object v0");
    }

    /** Identical song IDs can occupy adjacent queue slots, including across batch boundaries. */
    private static void queueHighlight() throws IOException {
        String index = TYPE + "MusicHeart;->currentIndex(" + TYPE + "PlaybackService;)I";
        String activity = TYPE + "MainActivity;";
        Path page = CLASSES.resolve("MainActivity.smali");
        String code = Files.readString(page).replace("\r\n", "\n");
        // The revision is reset to -1 when leaving the queue. Cache an index instead of an ID.
        String old = activity + "->shownQueueCurrent:Ljava/lang/String;";
        code = once(code, ".field shownQueueCurrent:Ljava/lang/String;", ".field shownQueueIndex:I");
        code = code.replace("iput-object v2, p0, " + old, "");
        int method = code.indexOf(".method private renderQueue()V");
        int begin = code.indexOf("\n    :cond_14\n", method);
        int end = code.indexOf("\n    :cond_37\n", begin);
        int finish = code.indexOf(".end method", method);
        require(method >= 0 && begin > method && end > begin && finish > end, "Unknown queue refresh");
        code = code.substring(0, begin) + "\n    :cond_14\n    invoke-static {v0}, " + index + "\n    " + """
                move-result v0
                iget v1, p0, Lio/github/yuntumusic/qq/MainActivity;->shownQueueRevision:I
                iget-object v2, p0, Lio/github/yuntumusic/qq/MainActivity;->service:Lio/github/yuntumusic/qq/PlaybackService;
                invoke-virtual {v2}, Lio/github/yuntumusic/qq/PlaybackService;->queueRevision()I
                move-result v2
                if-ne v1, v2, :cond_37
                iget v1, p0, Lio/github/yuntumusic/qq/MainActivity;->shownQueueIndex:I
                if-eq v0, v1, :cond_56
                """ + code.substring(end);
        code = once(code, "iput-object v0, p0, " + old, "iput v0, p0, " + activity + "->shownQueueIndex:I");
        begin = code.indexOf("iget-object v0, p0, " + activity + "->queueItems:", method);
        end = code.indexOf("if-ltz v0, :cond_70", begin);
        require(begin > method && end > begin && end < code.indexOf(".end method", method)
                && !code.contains("shownQueueCurrent:"), "Unknown queue positioning");
        code = code.substring(0, begin) + "iget v0, p0, " + activity + "->shownQueueIndex:I\n    " + code.substring(end);
        Files.writeString(page, code);

        Path adapter = CLASSES.resolve("MainActivity$38.smali");
        String row = Files.readString(adapter).replace("\r\n", "\n");
        begin = row.indexOf("if-eqz v4, :cond_bd", row.indexOf(".method public getView("));
        end = row.indexOf("const/4 v4, 0x1", begin);
        require(begin >= 0 && end > begin && row.substring(begin, end).contains("Track;->id:"),
                "Unknown queue row highlight");
        Files.writeString(adapter, row.substring(0, begin) + "invoke-static {v4}, " + index
                + "\n    move-result v4\n    if-ne p1, v4, :cond_bd\n    " + row.substring(end));
    }

    /** Keep rc.4's queue format. All read/write/delete sites select the provider's own file. */
    private static String cloudQueues(String code) throws IOException {
        String queue = "const-string v0, \"queue.json\"";
        require(code.split(Pattern.quote(queue), -1).length == 4, "Queue storage changed");
        String path = "invoke-static {p0}, " + TYPE
                + "MusicSources;->queueFile(Landroid/content/Context;)Ljava/lang/String;\n    move-result-object v0";
        code = code.replace(queue, path);
        String last = "invoke-static {p0}, " + TYPE
                + "MusicSources;->cloud(Landroid/content/Context;)Ljava/lang/String;\n    move-result-object ";
        code = once(code, "const-string v1, \"cloud\"", last + "v1");
        code = once(code, "const-string v2, \"playbackSource\"\n\n    const-string v3, \"cloud\"",
                "const-string v2, \"playbackSource\"\n\n    " + last + "v3");
        code = once(code, literal("QQ 音乐 · 点击播放继续原队列"), literal("点击播放继续原队列"));
        // Reuse clearQueue's in-memory reset and notification without deleting either file.
        int clear = code.indexOf(".method public clearQueue()V");
        int reset = code.indexOf("iget-object v0, p0, " + TYPE + "PlaybackService;->queue:", clear);
        int file = code.indexOf(path, reset);
        int listener = code.indexOf("iget-object v0, p0, " + TYPE + "PlaybackService;->listener:", file);
        int end = code.indexOf(".end method", clear);
        require(clear >= 0 && clear < reset && reset < file && file < listener && listener < end,
                "Unknown clearQueue layout");
        return code + "\n.method reloadCloudQueue()V\n    .registers 3\n    "
                + code.substring(reset, file)
                + "iput v0, p0, " + TYPE + "PlaybackService;->pageOffset:I\n"
                + "    invoke-direct {p0}, " + TYPE + "PlaybackService;->restore()V\n    "
                + code.substring(listener, end) + ".end method\n";
    }

    private static void optimize() throws IOException {
        // Retain rc.4's protocol selection and the platform hostname verifier.
        Path tls = CLASSES.resolve("Api$Tls12.smali");
        Files.writeString(tls, method(Files.readString(tls), "constructor <init>(Landroid/content/Context;)V", """
                .registers 2
                invoke-direct {p0}, Ljavax/net/ssl/SSLSocketFactory;-><init>()V
                invoke-static {p1}, Lio/github/yuntumusic/qq/MusicTls;->factory(Landroid/content/Context;)Ljavax/net/ssl/SSLSocketFactory;
                move-result-object p1
                iput-object p1, p0, Lio/github/yuntumusic/qq/Api$Tls12;->delegate:Ljavax/net/ssl/SSLSocketFactory;
                return-void
                """));
        Path artwork = CLASSES.resolve("ArtworkLoader.smali");
        String code = once(Files.readString(artwork), "const/high16 v1, 0x400000", "const/high16 v1, 0x100000");
        code = once(code, "const/4 v0, 0x2", "const/4 v0, 0x1");
        String pool = "Ljava/util/concurrent/Executors;->newFixedThreadPool(I)";
        String elastic = TYPE + "MusicPool;->create(I)";
        Files.writeString(artwork, once(code, pool, elastic));
        for (String name : List.of("MainActivity", "MainActivity$25")) {
            Path file = CLASSES.resolve(name + ".smali");
            // Only parameters immediately before ArtworkLoader.load, in raw pixels.
            String art = "(?=\\s+invoke-static \\{[^}]+}, " + TYPE + "ArtworkLoader;->load\\()";
            Files.writeString(file, Files.readString(file)
                    .replaceAll("0x1e0" + art, "0x140").replaceAll("0xa0" + art, "0x60"));
        }
        Path api = CLASSES.resolve("Api.smali");
        String client = once(once(Files.readString(api), "\"settings\"", "\"yuntu_settings\""), pool, elastic);
        String signature = "(Landroid/content/Context;Ljava/lang/String;Ljava/lang/String;" + TYPE + "Api$Callback;)V";
        client = once(client, ".field private static final POOL:", ".field static final POOL:");
        client = once(client, ".method public static request" + signature, ".method static qqRequest" + signature);
        Files.writeString(api, client + "\n.method public static request" + signature
                + "\n    .registers 4\n    invoke-static {p0, p1, p2, p3}, " + TYPE
                + "MusicSources;->request" + signature + "\n    return-void\n.end method\n");
    }

    private static void verify(Path dex) throws IOException {
        var file = DexFileFactory.loadDexFile(dex.toFile(), API);
        var classes = new HashSet<String>();
        var references = new HashSet<String>();
        int notificationTargets = 0;
        var own = Pattern.compile(TYPE + "[A-Za-z0-9_$]+;");
        for (var c : file.getClasses()) {
            classes.add(c.getType());
            require(c.getType().startsWith(TYPE)
                    || c.getType().startsWith("Lorg/bouncycastle/")
                    || c.getType().startsWith("Lio/nayuki/qrcodegen/")
                    || c.getType().startsWith("Landroid/support/v4/media/session/MediaSessionCompat$Token"),
                    "Compilation stub leaked into dex " + c.getType());
            for (var m : c.getMethods()) if (m.getImplementation() != null) {
                for (var i : m.getImplementation().getInstructions()) if (i instanceof ReferenceInstruction r) {
                    String ref = r.getReference().toString();
                    require(!ref.contains("MANAGE_OVERLAY_PERMISSION") && !ref.contains("悬浮")
                            && !ref.contains("云途") && !ref.contains("ModuleHost;->wrap")
                            && !ref.contains("System;->exit") && !ref.contains("->killProcess("), ref);
                    if (c.getType().equals(TYPE + "PlaybackService;")) {
                        require(!ref.contains(TYPE + "MainActivity;"), "Standalone player notification");
                        if (ref.equals("cn.lightroad.home.MUSIC")) notificationTargets++;
                    }
                    var match = own.matcher(ref);
                    while (match.find()) references.add(match.group());
                }
            }
        }
        references.removeAll(classes);
        require(notificationTargets == 2, "Both playback notifications must open Home");
        require(references.isEmpty(), "Unresolved music types " + references);
        System.out.println("Integrated music classes: " + classes.size());
    }

    /** Keep QQ's session refresh, validation, network transport and worker pool for Radar. */
    private static void radar() throws IOException {
        Path file = CLASSES.resolve("NativeApi.smali");
        String code = Files.readString(file);
        String anchor = "    const-string v2, \"/v1/fm\"";
        String dispatch = """
                    const-string v2, "/v1/radar"
                    invoke-virtual {v0, v2}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
                    move-result v2
                    if-eqz v2, :skip_radar
                    const-string v2, "GET"
                    invoke-virtual {v2, p2}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
                    move-result v2
                    if-eqz v2, :skip_radar
                    invoke-direct {p0, p1}, @NativeApi;->require(@NativeApi$Session;)V
                    invoke-static {p0, p1, p3}, @MusicQqHeart;->read(@NativeApi;@NativeApi$Session;Landroid/net/Uri;)Lorg/json/JSONObject;
                    move-result-object v0
                    iget-object v1, p0, @NativeApi;->lock:Ljava/lang/Object;
                    iget-object v2, p0, @NativeApi;->liked:Ljava/util/Set;
                    iget-wide v3, p0, @NativeApi;->likedAt:J
                    invoke-static {v0, v1, v2, v3, v4}, @MusicQqHeart;->mark(Lorg/json/JSONObject;Ljava/lang/Object;Ljava/util/Set;J)V
                    invoke-direct {p0, p1}, @NativeApi;->current(@NativeApi$Session;)V
                    return-object v0

                    :skip_radar
                """;
        String access = """

                .method radarPage(@NativeApi$Session;Lorg/json/JSONObject;)Lorg/json/JSONObject;
                    .registers 5
                    const-string v0, "music.recommend.TrackRelationServer"
                    const-string v1, "GetRadarSong"
                    invoke-direct {p0, p1, v0, v1, p2}, @NativeApi;->call(@NativeApi$Session;Ljava/lang/String;Ljava/lang/String;Lorg/json/JSONObject;)Lorg/json/JSONObject;
                    move-result-object p1
                    return-object p1
                .end method
                """;
        Files.writeString(file, once(code, anchor, dispatch.replace("@", TYPE) + anchor) + access.replace("@", TYPE));
    }

    public static void main(String[] args) throws Exception {
        Path target = Path.of(args[1]);
        try (var archive = new ZipFile(args[0])) {
            var entries = archive.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                String path = entry.getName();
                if (!path.equals("classes.dex") && !path.matches("res/drawable-[a-z]+-v4/ic_launcher\\.png")
                        && !path.equals("res/raw/native_notices.txt") && !path.equals("res/raw/isrg_root_x1.pem")) continue;
                Path out = path.equals("classes.dex") ? Path.of(path) : target.resolve(path);
                if (out.getParent() != null) Files.createDirectories(out.getParent());
                try (var in = archive.getInputStream(entry)) {
                    Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        decode(Path.of("classes.dex"));
        // Omit the old floating UI, the log migration, boot startup and unused resource constants.
        try (var entries = Files.list(CLASSES)) {
            for (Path file : entries.toList()) {
                String name = file.getFileName().toString();
                if (name.matches("(FloatingPlayer|OverlayStyleEditor|OverlayAppearance|BootReceiver|R)(\\$.*)?\\.smali")
                        || name.matches("MainActivity\\$([3-9]|1[0-9]|2[0-4]|4[1-9]|5[0-4])(\\$.*)?\\.smali")) Files.delete(file);
            }
        }
        activity();
        service();
        radar();
        optimize();
        decode(Path.of("bridge/classes.dex"));
        SmaliOptions opts = new SmaliOptions();
        opts.apiLevel = 19;
        opts.jobs = 2;
        opts.outputDexFile = "integrated.dex";
        require(Smali.assemble(opts, ROOT.toString()), "Cannot assemble unified player");
        Path result = Path.of("integrated.dex");
        verify(result);
        Files.copy(result, target.resolve("yuntu.dex"), StandardCopyOption.REPLACE_EXISTING);
    }
}
