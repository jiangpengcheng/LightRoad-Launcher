package cn.lightroad.home;

import android.app.*;
import android.content.Intent;
import android.media.RemoteControlClient;
import android.media.RemoteController;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.concurrent.FutureTask;

/** Uses synthetic metadata, lyric messages and KitKat playback positions on a clean AVD. */
public final class MusicCheck extends Instrumentation {
    private Home home;
    private MusicLink.Notices notices;
    private boolean captureFrame;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        captureFrame=args!=null && "true".equals(args.getString("frame"));
        start();
    }

    private static Field field(Class<?> owner,String name) throws Exception {
        Field f=owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private StatusBarNotification notice(String pkg,int id,String title,String action) {
        Notification n=new Notification.Builder(home).setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title).setContentText("测试歌手 · 测试来源")
            .addAction(1,"上一首",null).addAction(2,action,null).addAction(3,"下一首",null).build();
        return new StatusBarNotification(pkg,pkg,id,null,10001,10002,0,n,
            android.os.Process.myUserHandle(),System.currentTimeMillis());
    }

    private void check(String title,Boolean playing) {
        waitForIdleSync();
        MusicLink state=home.music;
        if(!android.text.TextUtils.equals(state.title,title) || state.playing!=playing ||
            !android.text.TextUtils.equals(state.artist,title==null?null:"测试歌手"))
            throw new AssertionError("Unexpected state: "+state.title+" / "+state.artist+" / "+state.playing);
    }

    private void sendLine(String line,String next,String title) {
        Intent frame=new Intent(MusicLink.LYRIC).setPackage(home.getPackageName()).putExtra("line",line);
        if (next!=null) frame.putExtra("next",next);
        if (title!=null) frame.putExtra("title",title);
        home.sendBroadcast(frame);
        android.os.SystemClock.sleep(180);
        waitForIdleSync();
    }

    private void expectLine(String line,String next,String title) {
        waitForIdleSync();
        MusicLink link=home.music;
        if (!android.text.TextUtils.equals(line,link.line)
                || !android.text.TextUtils.equals(next,link.nextLine)
                || !android.text.TextUtils.equals(title,link.lyricTitle))
            throw new AssertionError("Unexpected lyric frame "+link.line+" / "+link.nextLine+" / "+link.lyricTitle);
    }

    private void expectLocal(String line,String next) {
        waitForIdleSync();
        LocalLyrics local=home.local;
        if (!android.text.TextUtils.equals(line,local.line) || !android.text.TextUtils.equals(next,local.next))
            throw new AssertionError("Expected local "+line+" / "+next+", got "+local.line+" / "+local.next);
    }

    private void checkLocal() throws Exception {
        notices.onNotificationPosted(notice(MusicLink.PACKAGE,1,"测试曲目","暂停"));
        check("测试曲目",true);
        String current="当前行显示测试",next="下一行显示测试",last="跳转显示测试";
        String data="[00:00]"+current+"\n[00:10]"+next+"\n[00:30]"+last;
        Lrc cues=Lrc.read(new ByteArrayInputStream(data.getBytes("UTF-8")));
        // Construct the real listener on the UI thread, without registering it with AudioManager.
        FutureTask<RemoteController.OnClientUpdateListener> setup=new FutureTask<>(()->{
            LocalLyrics local=home.local;
            Field sync=field(LocalLyrics.class,"sync");
            Constructor<?> ctor=sync.getType().getDeclaredConstructor(LocalLyrics.class);
            ctor.setAccessible(true);
            Object listener=ctor.newInstance(local);
            field(LocalLyrics.class,"song").set(local,home.music.title);
            field(LocalLyrics.class,"artist").set(local,home.music.artist);
            field(LocalLyrics.class,"cues").set(local,cues);
            field(sync.getType(),"matched").setBoolean(listener,true);
            sync.set(local,listener);
            return (RemoteController.OnClientUpdateListener)listener;
        });
        runOnMainSync(setup);
        RemoteController.OnClientUpdateListener listener=setup.get();
        int play=RemoteControlClient.PLAYSTATE_PLAYING,pause=RemoteControlClient.PLAYSTATE_PAUSED;
        runOnMainSync(()->listener.onClientPlaybackStateUpdate(play,SystemClock.elapsedRealtime(),0,1f));
        expectLocal(current,next);
        // Optional host screenshot window for am instrument -w -r -e frame true.
        if(captureFrame){
            SystemClock.sleep(350);
            Bundle progress=new Bundle();
            progress.putString("stage","LRC_FRAME");
            sendStatus(1,progress);
            SystemClock.sleep(5000);
        }
        runOnMainSync(()->listener.onClientPlaybackStateUpdate(play,SystemClock.elapsedRealtime(),30000,1f));
        expectLocal(last,null);
        runOnMainSync(()->listener.onClientPlaybackStateUpdate(play,SystemClock.elapsedRealtime(),8800,1f));
        expectLocal(current,next);
        SystemClock.sleep(1600); // No new callback. The scheduled tick must advance both rows.
        expectLocal(next,last);
        runOnMainSync(()->listener.onClientPlaybackStateUpdate(pause,SystemClock.elapsedRealtime(),29900,0f));
        expectLocal(next,last);
        SystemClock.sleep(350);
        expectLocal(next,last);
        runOnMainSync(()->listener.onClientPlaybackStateUpdate(pause));
        expectLocal(next,last);
        runOnMainSync(()->listener.onClientPlaybackStateUpdate(play,SystemClock.elapsedRealtime(),10400,1f));
        expectLocal(next,last);
        runOnMainSync(()->listener.onClientPlaybackStateUpdate(play)); // Unknown position.
        expectLocal(null,null);
        runOnMainSync(()->listener.onClientPlaybackStateUpdate(play,SystemClock.elapsedRealtime(),8800,1f));
        expectLocal(current,next);
        runOnMainSync(()->home.music.pause());
        expectLocal(null,null);
        runOnMainSync(()->listener.onClientPlaybackStateUpdate(play,SystemClock.elapsedRealtime(),30000,1f));
        expectLocal(null,null);
        SystemClock.sleep(1600); // Neither the old callback nor its timer may restore a line.
        expectLocal(null,null);
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        int status=Activity.RESULT_CANCELED;
        try {
            if(android.os.Build.VERSION.SDK_INT!=19)throw new AssertionError("Run on Android 4.4 only");
            home=(Home)startActivitySync(new Intent(getTargetContext(),Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            if(field(MusicLink.class,"visible").get(null)!=null)throw new AssertionError("Use an isolated AVD with notices off");
            String pkg=MusicLink.PACKAGE;
            runOnMainSync(()->home.music.resume(pkg));
            sendLine(" 测试当前句 ","测试下一句","测试曲目一");
            expectLine("测试当前句","测试下一句","测试曲目一");
            sendLine("跨行\n内容",null,null);
            expectLine("测试当前句","测试下一句","测试曲目一");
            sendLine(new String(new char[201]).replace('\0','x'),null,null);
            expectLine("测试当前句","测试下一句","测试曲目一");
            sendLine("",null,null);
            expectLine(null,null,null);
            sendLine("测试单句",null,null);
            expectLine("测试单句",null,null);
            runOnMainSync(()->home.music.resume("other.player"));
            sendLine("不应显示",null,null);
            expectLine(null,null,null);
            runOnMainSync(()->home.music.resume(pkg));
            sendLine("离开桌面前",null,null);
            expectLine("离开桌面前",null,null);
            runOnMainSync(()->home.music.pause());
            sendLine("离开后不应显示",null,null);
            expectLine(null,null,null);
            runOnMainSync(()->home.music.resume(pkg));
            runOnMainSync(()->notices=new MusicLink.Notices());
            // Mock only the in-process binding. Never invoke onCreate or getActiveNotifications.
            field(MusicLink.class,"snapshot").set(null,field(MusicLink.Notices.class,"sync").get(notices));
            field(MusicLink.class,"visible").set(null,home.music);
            notices.onNotificationPosted(notice(pkg,1,"测试曲目一","暂停"));
            check("测试曲目一",true);
            sendLine("第一句","第二句","测试曲目一");
            expectLine("第一句","第二句","测试曲目一");
            sendLine("忽略不匹配内容",null,"测试曲目二");
            expectLine("第一句","第二句","测试曲目一");
            notices.onNotificationPosted(notice("cn.lightroad.other",1,"其他应用","播放"));
            notices.onNotificationRemoved(notice(pkg,2,"其他通知","播放"));
            check("测试曲目一",true);
            notices.onNotificationPosted(notice(pkg,1,"测试曲目一","播放"));
            check("测试曲目一",false);
            expectLine("第一句","第二句","测试曲目一");
            StatusBarNotification paused=notice(pkg,1,"测试曲目二","播放");
            notices.onNotificationPosted(paused);
            check("测试曲目二",false);
            expectLine(null,null,null);
            sendLine("暂停后不应显示",null,"测试曲目二");
            expectLine(null,null,null);
            notices.onNotificationPosted(notice(pkg,1,"测试曲目二","暂停"));
            check("测试曲目二",true);
            sendLine("换歌前",null,"测试曲目二");
            expectLine("换歌前",null,"测试曲目二");
            notices.onNotificationPosted(notice(pkg,1,"测试曲目三","暂停"));
            check("测试曲目三",true);
            expectLine(null,null,null);
            notices.onNotificationRemoved(paused);
            check(null,null);
            notices.onNotificationPosted(notice(pkg,1,"格式不符","未知操作"));
            check(null,null);
            sendLine("超时检查",null,null);
            expectLine("超时检查",null,null);
            android.os.SystemClock.sleep(20300);
            expectLine(null,null,null);
            checkLocal();
            result.putString("test","PASS metadata, artist, playing, paused, removal, lyric frames, filtering, lifecycle, expiry, local LRC position, seek, timer, pause, resume, unknown position, exit");
            status=Activity.RESULT_OK;
        } catch(Throwable failure) {
            result.putString("test",android.util.Log.getStackTraceString(failure));
        } finally {
            finish(status,result);
        }
    }
}
