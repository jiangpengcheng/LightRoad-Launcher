package cn.lightroad.home;

import android.app.AlertDialog;
import android.app.Notification;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.widget.Toast;
import io.github.yuntumusic.qq.MusicAccount;
import io.github.yuntumusic.qq.MusicCover;

/** YunTu QQ rc.4. Transport uses its exported receiver, independently of metadata access. */
public final class MusicLink implements MusicCover.Callback {
    private final MusicCover covers = new MusicCover();
    static final String PACKAGE="io.github.yuntumusic.qq";
    static final String BRIDGE="io.github.yuntumusic.lr";
    // Optional LightRoad integration. The stock YunTu 0.1.0-rc.4 APK does not send this.
    static final String LYRIC="cn.lightroad.home.LYRIC";
    private static final long LINE_TIMEOUT=20000L;
    private ComponentName buttons;
    private static volatile MusicLink visible;
    private static MusicLink internalPage;
    private static Intent frame;
    boolean internal,seekable;
    int position,duration;
    private static Runnable snapshot;
    private final Home home;
    private boolean selected,listening,paired;
    private final Runnable expire=this::expired;
    String title,artist;
    String line,nextLine,lyricTitle;
    String loadingRadio;
    Boolean playing;

    MusicLink(Home owner) { home=owner; }

    // Only the top-level Home window receives the standard volume keys. On CS11
    // direct Bluetooth the renderer lives outside our process. Do not consume keys.
    private void mediaKeys(boolean active) {
        int stream=active?AudioManager.STREAM_MUSIC:AudioManager.USE_DEFAULT_STREAM_TYPE;
        if(home.getVolumeControlStream()!=stream)home.setVolumeControlStream(stream);
    }

    boolean paired() { return paired; }

    // Called on the main thread by the bundled player. No exported control/status channel.
    public static void publish(Intent value) {
        frame=value;
        if(internalPage!=null)internalPage.applyFrame(value);
    }

    /** A delayed disk read must never replace newer playback or a user action. */
    public static void preview(Intent value) {
        if(frame==null)publish(value);
    }

    private void applyFrame(Intent data) {
        try {
            loadingRadio=data.getStringExtra("loadingRadio");
            title=field(data,"title");
            artist=field(data,"artist");
            playing=title==null?null:Boolean.valueOf(data.getBooleanExtra("playing",false));
            mediaKeys(Boolean.TRUE.equals(playing) && data.getBooleanExtra("directBluetooth",false));
            // These cues come from the private player in this process. Keep full
            // lines and explicit breaks. External broadcasts still use field().
            line=title==null?null:cue(data,"line");
            nextLine=line==null?null:cue(data,"next");
            duration=title==null?0:Math.max(0,data.getIntExtra("duration",0));
            position=Math.min(duration,Math.max(0,data.getIntExtra("position",0)));
            seekable=duration>0 && data.getBooleanExtra("seekable",false);
            covers.load(home,title==null?null:data.getStringExtra("cover"),this);
            home.board.refreshPlayer();
        }catch(IllegalArgumentException malformed) {
            mediaKeys(false);
            covers.cancel();
            onCover(null);
            title=artist=line=nextLine=null;
            duration=position=0;seekable=false;playing=null;
            home.board.refreshPlayer();
        }
    }

    private static String cue(Intent data,String key) {
        String value=data.getStringExtra(key);
        return TextUtils.isEmpty(value)?null:value;
    }

    @Override public void onCover(Bitmap bitmap) {
        home.board.coverChanged(bitmap);
    }

    void seek(int ms,String song) {
        if(!internal || !seekable || title==null || !title.equals(song))return;
        try {
            home.startService(new Intent("seek").setClassName(home,PACKAGE+".PlaybackService")
                .putExtra("position",Math.max(0,Math.min(duration,ms))).putExtra("title",title));
        }catch(RuntimeException unavailable){home.toast("暂时不能调整进度");}
    }

    private void expired() {
        if(paired)display(null,null,null);
        clearLine();
    }

    void resume(String pkg) {
        pause();
        internal=home.getPackageName().equals(pkg);
        paired=internal||BRIDGE.equals(pkg);
        selected=PACKAGE.equals(pkg)||paired;
        if (!selected || !home.resumed) return;
        buttons=new ComponentName(pkg,(internal?PACKAGE:pkg)+".MediaButtonReceiver");
        if(internal){
            internalPage=this;
            if(frame!=null)applyFrame(frame);
            else MusicAccount.restoreOnLaunch(home);
            return;
        }
        try {
            home.registerReceiver(lyrics,new IntentFilter(LYRIC));
            listening=true;
        } catch (SecurityException unavailable) { /* Transport remains available. */ }
        if (!paired && enabled(home)) {
            visible=this;
            if (snapshot!=null) snapshot.run();
        }
    }

    void pause() {
        if(internal)mediaKeys(false);
        covers.cancel();
        home.board.coverChanged(null);
        home.local.stop();
        if (listening) {
            listening=false;
            home.unregisterReceiver(lyrics);
        }
        home.ui.removeCallbacks(expire);
        line=nextLine=lyricTitle=null;
        if (visible==this) visible=null;
        if(internalPage==this)internalPage=null;
        internal=selected=paired=seekable=false;
        loadingRadio=null;
        duration=position=0;
        buttons=null;
        title=artist=null;
        playing=null;
    }

    private static String field(Intent intent,String key) {
        String text=intent.getStringExtra(key);
        if (text==null) return null;
        if (text.length()>200) throw new IllegalArgumentException("Oversized lyrics");
        text=text.trim();
        if (text.isEmpty()) return null;
        for (int i=0;i<text.length();i++) {
            char ch=text.charAt(i);
            if (Character.isISOControl(ch) || ch=='\u2028' || ch=='\u2029'
                    || (ch>='\u202a' && ch<='\u202e') || (ch>='\u2066' && ch<='\u2069'))
                throw new IllegalArgumentException("Invalid lyric character");
        }
        return text;
    }

    private void clearLine() {
        home.ui.removeCallbacks(expire);
        if (line==null) return;
        line=nextLine=lyricTitle=null;
        home.board.refreshPlayer();
    }

    private final BroadcastReceiver lyrics=new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            // setPackage limits delivery but does not authenticate the sender. Display text only.
            if (!listening || !selected || !home.resumed || isInitialStickyBroadcast()
                    || !LYRIC.equals(intent.getAction()) || !home.getPackageName().equals(intent.getPackage())) return;
            String song,current,next;
            try {
                if (!intent.hasExtra("line")) return;
                song=field(intent,"title");
                current=field(intent,"line");
                next=field(intent,"next");
                if(paired){
                    if(!intent.hasExtra("playing"))return;
                    String by=field(intent,"artist");
                    boolean active=intent.getBooleanExtra("playing",false);
                    if(active && song==null)return;
                    if(song==null || current==null)current=next=null;
                    home.ui.removeCallbacks(expire);
                    if(song!=null)home.ui.postDelayed(expire,LINE_TIMEOUT);
                    Boolean state=song==null?null:Boolean.valueOf(active);
                    if(TextUtils.equals(title,song) && TextUtils.equals(artist,by) && playing==state
                            && TextUtils.equals(current,line) && TextUtils.equals(next,nextLine))return;
                    title=song;artist=by;playing=state;
                    line=current;nextLine=next;
                    home.board.refreshPlayer();
                    return;
                }
                if (song!=null && title!=null && !song.equals(title)) return;
            } catch (RuntimeException badData) { return; }
            if(Boolean.FALSE.equals(playing))return;
            if (current==null) {
                clearLine();
                return;
            }
            home.ui.removeCallbacks(expire);
            home.ui.postDelayed(expire,LINE_TIMEOUT);
            if (TextUtils.equals(current,line) && TextUtils.equals(next,nextLine)
                    && TextUtils.equals(lyricTitle,song)) return;
            line=current; nextLine=next; lyricTitle=song;
            home.board.refreshPlayer();
        }
    };

    boolean send(int keyCode) {
        if (!selected) return false;
        if (internal && title==null && (keyCode==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || keyCode==KeyEvent.KEYCODE_MEDIA_PLAY) && MusicAccount.promptIfEmpty(home)) return true;
        if (!paired && (keyCode==KeyEvent.KEYCODE_MEDIA_NEXT || keyCode==KeyEvent.KEYCODE_MEDIA_PREVIOUS
                || keyCode==KeyEvent.KEYCODE_MEDIA_STOP)) clearLine();
        try {
            ActivityInfo info=home.getPackageManager().getReceiverInfo(buttons,0);
            if (!info.enabled || (!internal && !info.exported) || !info.applicationInfo.enabled) return false;
            // This receiver only processes the first ACTION_DOWN and starts its own private service.
            home.sendBroadcast(new Intent(Intent.ACTION_MEDIA_BUTTON)
                    .setComponent(buttons).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra(Intent.EXTRA_KEY_EVENT,new KeyEvent(KeyEvent.ACTION_DOWN,keyCode)));
            return true;
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return false;
        }
    }

    private void display(String name,String by,Boolean state) {
        if (TextUtils.equals(title,name) && TextUtils.equals(artist,by) && playing==state) return;
        if (state==null || !TextUtils.equals(title,name) || !TextUtils.equals(artist,by)) {
            home.ui.removeCallbacks(expire);
            line=nextLine=lyricTitle=null;
        }else if(line!=null){
            home.ui.removeCallbacks(expire);
            if(Boolean.TRUE.equals(state))home.ui.postDelayed(expire,LINE_TIMEOUT);
        }
        title=name;artist=by;playing=state;
        home.local.match();
        home.board.refreshPlayer();
    }

    // Do not resolve the newer service class in the launcher on Android 4.0–4.3.
    private static ComponentName component(Home h) {
        return new ComponentName(h,MusicLink.class.getName()+"$Notices");
    }

    private static boolean enabled(Home h) {
        if (Build.VERSION.SDK_INT<19) return false;
        try {
            return h.getPackageManager().getComponentEnabledSetting(component(h))
                    ==PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        } catch (RuntimeException unavailable) { return false; }
    }

    static void configure(Home h) {
        if (Build.VERSION.SDK_INT<19) {
            Toast.makeText(h,"云途歌名功能需要 Android 4.4 或更高版本",Toast.LENGTH_LONG).show();
            return;
        }
        boolean on=enabled(h);
        AlertDialog.Builder dialog=new AlertDialog.Builder(h).setTitle("云途音乐 · 歌名显示")
                .setMessage("上一首、播放和下一首无需授权。\n\n显示歌名需要系统的通知使用权。该权限可读取所有应用的通知。轻途仅在选用云途音乐·QQ 时处理它的播放通知，歌名和歌手只用于本机显示，不写入文件或上传。\n\n"
                        +(on?"可在系统中查看或撤销通知使用权。":"如需启用，请在系统通知使用权页面手动勾选轻途桌面。"))
                .setNegativeButton("返回",null)
                .setPositiveButton(on?"系统授权设置":"启用并前往设置",(d,i)->{
                    if (on || setEnabled(h,true)) openSettings(h);
                });
        if (on) dialog.setNeutralButton("关闭歌名",(d,i)->{
            if (!setEnabled(h,false)) return;
            if (visible!=null) visible.display(null,null,null);
            visible=null;
            new AlertDialog.Builder(h).setTitle("歌名显示已关闭")
                    .setMessage("请同时在系统通知使用权页面取消勾选轻途桌面，撤销之前授予的权限。")
                    .setPositiveButton("前往设置",(dd,j)->openSettings(h))
                    .setNegativeButton("返回",null).show();
        });
        dialog.show();
    }

    private static boolean setEnabled(Home h,boolean on) {
        try {
            h.getPackageManager().setComponentEnabledSetting(component(h),
                    on?PackageManager.COMPONENT_ENABLED_STATE_ENABLED:PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
            return true;
        } catch (RuntimeException failed) {
            Toast.makeText(h,"系统不支持调整通知组件",Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private static void openSettings(Home h) {
        for (String action:new String[]{"android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS",
                "android.settings.NOTIFICATION_LISTENER_SETTINGS","android.settings.SECURITY_SETTINGS"}) {
            try { h.startActivity(new Intent(action)); return; }
            catch (RuntimeException unavailable) { /* Some old head units omit these pages. */ }
        }
        Toast.makeText(h,"车机没有通知使用权设置入口，仍可使用播放按键",Toast.LENGTH_LONG).show();
    }

    /** Optional and disabled in the manifest. Do not inspect extras for any other package. */
    public static final class Notices extends NotificationListenerService {
        private final Handler ui=new Handler();
        private final Runnable sync=this::readCurrent;

        @Override public void onCreate() {
            super.onCreate();
            snapshot=sync;
            // API 19 lacks onListenerConnected. Allow the system to finish binding.
            ui.postDelayed(sync,650);
        }

        @Override public void onDestroy() {
            ui.removeCallbacksAndMessages(null);
            if (snapshot==sync) {
                snapshot=null;
                if (visible!=null) visible.display(null,null,null);
            }
            super.onDestroy();
        }

        private boolean matches(StatusBarNotification n) {
            return n!=null && PACKAGE.equals(n.getPackageName()) && n.getId()==1;
        }

        @Override public void onNotificationPosted(StatusBarNotification n) {
            if (visible!=null && matches(n)) ui.post(()->apply(n));
        }

        @Override public void onNotificationRemoved(StatusBarNotification n) {
            if (visible!=null && matches(n)) ui.post(()->apply(null));
        }

        private void readCurrent() {
            if (visible==null) return;
            try {
                StatusBarNotification[] items=getActiveNotifications();
                if (items!=null) for (StatusBarNotification n:items) {
                    if (matches(n)) { apply(n); return; }
                }
            } catch (RuntimeException notBound) { /* No metadata until access is available. */ }
            apply(null);
        }

        private void apply(StatusBarNotification item) {
            MusicLink link=visible;
            if (link==null || snapshot!=sync) return;
            try {
                Notification n=item==null?null:item.getNotification();
                if (n!=null && n.actions!=null && n.actions.length>=3 && n.extras!=null) {
                    // PlaybackService.changed() publishes [previous, toggle, next].
                    String name=clean(n.extras.getCharSequence(Notification.EXTRA_TITLE));
                    String by=clean(n.extras.getCharSequence(Notification.EXTRA_TEXT));
                    int separator=by.lastIndexOf(" · ");
                    if (separator>=0) by=by.substring(0,separator).trim();
                    String toggle=clean(n.actions[1].title);
                    if (!name.isEmpty() && ("暂停".equals(toggle) || "播放".equals(toggle))) {
                        link.display(name,by,"暂停".equals(toggle));
                        return;
                    }
                }
            } catch (RuntimeException malformed) { /* Ignore incompatible notifications. */ }
            link.display(null,null,null);
        }

        private static String clean(CharSequence text) {
            if (text==null || text.length()>200) return "";
            return text.toString().replace('\n',' ').replace('\r',' ').trim();
        }
    }
}
