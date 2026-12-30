package io.github.yuntumusic.lr;

import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs on the player's main thread. Reuse the player's parsed and cached presentation. */
final class LyricBridge implements Runnable {
    private static LyricBridge active;
    private final FloatingPlayer player;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private String oldId="",oldTitle="",oldArtist="",oldLine="",oldNext="";
    private boolean oldPlaying;
    private long sentAt;
    private boolean updating,uiVisible;

    private LyricBridge(FloatingPlayer player){ this.player=player; }

    static void update(FloatingPlayer player,boolean visible,boolean stopped) {
        try {
            if(active!=null && active.player!=player)destroy(active.player);
            if(active==null)active=new LyricBridge(player);
            if(active.uiVisible && !visible)active.sentAt=-30000L;
            active.uiVisible=visible;
            active.refresh(stopped);
        } catch(RuntimeException ignored){ /* Keep transport and audio independent. */ }
    }

    static void loaded(FloatingPlayer player) {
        if(active!=null && active.player==player && !active.updating)active.run();
    }

    static void destroy(FloatingPlayer player) {
        if(active==null || active.player!=player)return;
        LyricBridge last=active;
        active=null;
        last.handler.removeCallbacks(last);
        try{last.refresh(true);}catch(RuntimeException ignored){}
    }

    public void run(){
        if(active==this)try{refresh(false);}catch(RuntimeException ignored){}
    }

    private static String clean(String s){
        if(s==null)return "";
        String t=s.replace('\n',' ').replace('\r',' ').replace('\t',' ').trim();
        if(t.length()>200)t=t.substring(0,Character.isHighSurrogate(t.charAt(199))?199:200);
        return t;
    }

    private static String row(JSONArray lines,int i){
        JSONObject o=lines.optJSONObject(i);
        return o==null?"":clean(o.optString("text",""));
    }

    private void refresh(boolean stopped) {
        if(updating)return;
        updating=true;
        handler.removeCallbacks(this);
        try{
            PlaybackService service=player.lrService();
            Track track=stopped?null:service.current();
            boolean playing=track!=null && service.isPlaying();
            String id=track==null?"":clean(track.id);
            String name=track==null?"":clean(track.name);
            String by=track==null?"":clean(track.artist);
            String line="",next="";
            if(!playing && !id.isEmpty() && id.equals(oldId) && name.equals(oldTitle) && by.equals(oldArtist)){
                // A paused player can report a transient zero position. Freeze the last visible pair.
                line=oldLine;
                next=oldNext;
            }else if(playing && !id.isEmpty() && !service.isBluetooth()){
                JSONArray data=player.lrRead(track);
                if(data!=null && data.length()>0){
                    int pos=service.position(),lo=0,hi=data.length();
                    // The stock loader returns a time-ordered array in milliseconds.
                    while(lo<hi){
                        int mid=(lo+hi)>>>1;
                        JSONObject cue=data.optJSONObject(mid);
                        if(cue!=null && cue.optLong("time",Long.MAX_VALUE)<=pos)lo=mid+1;
                        else hi=mid;
                    }
                    if(lo>0)line=row(data,lo-1);
                    if(!line.isEmpty())next=row(data,lo);
                    JSONObject up=data.optJSONObject(lo);
                    if(up!=null){
                        long delay=up.optLong("time",-1)-pos;
                        // The existing 1 s player tick handles longer waits.
                        if(delay>0 && delay<1000)handler.postDelayed(this,Math.max(200,delay+10));
                    }
                }
            }
            long now=SystemClock.elapsedRealtime();
            boolean changed=playing!=oldPlaying || !id.equals(oldId) || !name.equals(oldTitle)
                    || !by.equals(oldArtist) || !line.equals(oldLine) || !next.equals(oldNext);
            // A foreground-only receiver may have missed the last transition.
            if(!changed && (track==null || now-sentAt<(playing?3000L:12000L)))return;
            Intent frame=new Intent("cn.lightroad.home.LYRIC").setPackage("cn.lightroad.home")
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                    .putExtra("title",name).putExtra("artist",by).putExtra("playing",playing)
                    .putExtra("line",line).putExtra("next",next);
            service.sendBroadcast(frame);
            oldId=id;oldTitle=name;oldArtist=by;oldPlaying=playing;
            oldLine=line;oldNext=next;sentAt=now;
        }finally{updating=false;}
    }
}
