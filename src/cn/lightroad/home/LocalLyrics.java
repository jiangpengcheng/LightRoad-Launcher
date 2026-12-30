package cn.lightroad.home;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.RemoteControlClient;
import android.media.RemoteController;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import java.io.InputStream;

/** One user-selected, in-memory LRC. No background scans, storage permission or position polling. */
final class LocalLyrics {
    static final int PICK=41;
    private final Home home;
    private String picking,pickingArtist,song,artist;
    private Lrc cues;
    private Sync sync;
    private int generation;
    String line,next;

    LocalLyrics(Home h) { home=h; }

    void configure() {
        if(Build.VERSION.SDK_INT<19){home.toast("本地歌词需要 Android 4.4 或以上");return;}
        if(home.music.paired()){home.bridgeHelp();return;}
        String title=home.music.title,by=home.music.artist;
        AlertDialog.Builder dialog=new AlertDialog.Builder(home).setTitle("云途音乐 · 本地歌词")
            .setMessage("此版云途不向桌面发送歌词。可为当前歌曲选择带时间标签的 UTF-8 LRC 文件，最大 128 KiB。仅在内存中保留一首，桌面进程结束后需重新选择。\n\n"+
                (title==null?"请先选用云途，启用歌名显示并授予通知使用权，然后播放歌曲。":
                  "当前歌曲　"+title+"\n同步需要云途提供播放位置。"))
            .setNegativeButton("返回",null);
        if(title!=null)dialog.setPositiveButton("选择 LRC",(d,i)->{
            picking=title;pickingArtist=by;
            try {
                home.startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true),PICK);
            }catch(RuntimeException unavailable){picking=pickingArtist=null;home.toast("未找到本地文件选择器");}
        });
        else dialog.setPositiveButton("歌名显示设置",(d,i)->MusicLink.configure(home));
        if(cues!=null)dialog.setNeutralButton("清除歌词",(d,i)->{forget();home.board.refreshPlayer();});
        dialog.show();
    }

    void picked(Uri file) {
        String name=picking,by=pickingArtist;
        picking=pickingArtist=null;
        if(file==null || name==null)return;
        if(!"content".equals(file.getScheme()) && !"file".equals(file.getScheme())){
            home.toast("请选择本地歌词文件");return;
        }
        int id=++generation;
        new Thread(()->{
            try(InputStream in=home.getContentResolver().openInputStream(file)){
                Lrc parsed=Lrc.read(in);
                home.ui.post(()->{
                    if(generation!=id)return;
                    stop();
                    cues=parsed;song=name;artist=by;
                    match();
                    if(home.resumed)home.toast("已载入《"+name+"》的歌词");
                });
            }catch(Exception failure){
                home.ui.post(()->{
                    if(generation==id && home.resumed)home.toast("无法读取歌词，请检查文件权限、大小和 UTF-8 时间标签");
                });
            }
        },"LightRoad-LRC").start();
    }

    void forget() {
        generation++;stop();song=artist=null;cues=null;
    }

    void stop() {
        Sync old=sync;
        sync=null;line=next=null;
        if(old!=null)old.close();
    }

    void match() {
        if(cues==null || !home.resumed || Build.VERSION.SDK_INT<19 ||
                !song.equals(home.music.title) || !TextUtils.equals(artist,home.music.artist)){
            stop();
        }else if(sync==null){
            try {
                sync=new Sync();
                if(sync.start())return;
            }catch(RuntimeException unavailable){ /* Optional on vendor ROMs. */ }
            stop();
            home.toast("无法获取播放位置，请检查通知使用权");
        }
    }

    // Only loaded on KitKat and newer. Check the active media client's track too.
    private final class Sync implements RemoteController.OnClientUpdateListener {
        private final AudioManager audio=(AudioManager)home.getSystemService(Context.AUDIO_SERVICE);
        private final RemoteController remote=new RemoteController(home,this);
        private final Runnable tick=this::update;
        private boolean active,matched;
        private long base=-1,stamp;
        private float speed;

        boolean start(){
            active=audio.registerRemoteController(remote);
            return active;
        }
        void close(){
            home.ui.removeCallbacks(tick);
            if(active)try{audio.unregisterRemoteController(remote);}catch(RuntimeException ignored){}
        }
        public void onClientChange(boolean clearing){matched=false;base=-1;update();}
        public void onClientTransportControlUpdate(int flags){}
        public void onClientMetadataUpdate(RemoteController.MetadataEditor meta){
            if(sync!=this)return;
            String title=meta.getString(MediaMetadataRetriever.METADATA_KEY_TITLE,null);
            String by=meta.getString(MediaMetadataRetriever.METADATA_KEY_ARTIST,null);
            matched=song.equals(title) && (TextUtils.isEmpty(by)||TextUtils.isEmpty(artist)||artist.equals(by));
            update();
        }
        public void onClientPlaybackStateUpdate(int state){
            if(state==RemoteControlClient.PLAYSTATE_PAUSED && base>=0){
                base+=(long)(Math.max(0,SystemClock.elapsedRealtime()-stamp)*speed);
                speed=0;
            }else base=-1;
            update();
        }
        public void onClientPlaybackStateUpdate(int state,long time,long position,float rate){
            if(position<0){onClientPlaybackStateUpdate(state);return;}
            speed=state==RemoteControlClient.PLAYSTATE_PLAYING && rate>0 && rate<=8 ? rate:0;
            base=(speed>0 || state==RemoteControlClient.PLAYSTATE_PAUSED)?position:-1;
            stamp=time;
            update();
        }
        private void update(){
            if(sync!=this)return;
            home.ui.removeCallbacks(tick);
            int i=-1;
            if(matched && base>=0){
                long pos=base+(long)(Math.max(0,SystemClock.elapsedRealtime()-stamp)*speed);
                i=cues.index(pos);
                long due=cues.time(i+1);
                if(speed>0 && due>=0)home.ui.postDelayed(tick,Math.max(40,(long)Math.ceil((due-pos)/speed)));
            }
            String current=cues.line(i),following=i<0?null:cues.line(i+1);
            if(!TextUtils.equals(line,current) || !TextUtils.equals(next,following)){
                line=current;next=following;
                home.board.refreshPlayer();
            }
        }
    }
}
