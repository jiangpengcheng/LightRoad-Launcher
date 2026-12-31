package cn.lightroad.home;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/** Use a clean, idle KitKat AVD. No provider, playback, routing or media key calls. */
public final class ColumnsCheck extends Instrumentation {
    private Home home;
    private Dashboard board;
    private boolean capture, prepared, hadPref, oldPref, guiding;
    private Field frame;
    private Intent oldFrame;
    private Method hit;
    private float scale;
    private RectF[] hits;
    private RectF track;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        capture=args!=null && "true".equals(args.getString("frame"));
        guiding=args!=null && "true".equals(args.getString("guiding"));
        start();
    }

    private static void check(boolean ok,String why) {
        if(!ok)throw new AssertionError(why);
    }
    private static boolean same(RectF a,RectF b) {
        return a.left==b.left && a.right==b.right && a.top==b.top && a.bottom==b.bottom;
    }
    private void ui(Callable<Void> op) throws Exception {
        FutureTask<Void> task=new FutureTask<>(op);
        runOnMainSync(task);
        task.get();
        waitForIdleSync();
    }
    private Object field(String name) throws Exception {
        Field f=Dashboard.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(board);
    }
    private void prepare() throws Exception {
        board=home.board;
        check(home.resumed && board.page==0 && !board.expanded && !board.showingFavorites
                && (guiding || home.map.visible()==null) && home.music.internal && home.music.title==null,
                "Use the test home screen with an idle built-in player");
        scale=(Float)field("u");
        hits=(RectF[])field("hits");
        track=(RectF)field("track");
        hit=Dashboard.class.getDeclaredMethod("hit",MotionEvent.class);
        hit.setAccessible(true);
        frame=MusicLink.class.getDeclaredField("frame");
        frame.setAccessible(true);
        oldFrame=(Intent)frame.get(null);
        hadPref=home.prefs.contains(AmapLink.THREE_PREF);
        oldPref=home.prefs.getBoolean(AmapLink.THREE_PREF,true);
        check(!guiding || oldPref,"Enable three columns before route test");
        prepared=true;
    }
    private void restore() throws Exception {
        SharedPreferences.Editor prefs=home.prefs.edit();
        if(hadPref)prefs.putBoolean(AmapLink.THREE_PREF,oldPref);
        else prefs.remove(AmapLink.THREE_PREF);
        check(prefs.commit(),"Could not restore layout preference");
        board.expanded=false;
        board.navigate(0);
        board.closeFavorites();
        board.layoutCards();
        MusicLink.publish(oldFrame!=null?oldFrame:new Intent());
        if(oldFrame==null)frame.set(null,null);
    }
    private Rect bounds() {
        Rect out=new Rect();
        check(board.mapBounds(out),"Map bounds unavailable");
        return out;
    }
    private void draw() {
        // Stale targets must not make a hidden player pass the favorites check.
        for(int i=8;i<=14;i++)hits[i].setEmpty();
        track.setEmpty();
        Bitmap image=Bitmap.createBitmap(board.getWidth(),board.getHeight(),Bitmap.Config.RGB_565);
        try {board.draw(new Canvas(image));} finally {image.recycle();}
    }
    // Query dispatch without sending a tap, even when checking the transport buttons.
    private void expectHit(RectF rect,int id) throws Exception {
        check(!rect.isEmpty(),"Missing target "+id);
        expectHit(rect.centerX(),rect.centerY(),id);
    }
    private void expectHit(float x,float y,int id) throws Exception {
        long now=SystemClock.uptimeMillis();
        MotionEvent e=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,x*scale,y*scale,0);
        try {check((Integer)hit.invoke(board,e)==id,"Blocked target "+id);}
        finally {e.recycle();}
    }
    private void dock() throws Exception {
        check(home.shortcuts.length==4,"Expected four shortcuts");
        String key=home.prefs.getString("侧栏3",null);
        Catalog.App expected=key==null?home.catalog.module(Catalog.MANAGER):home.catalog.binding(key);
        Catalog.App fourth=home.shortcuts[3];
        check(expected==null?key!=null && fourth==null:fourth!=null && expected.key.equals(fourth.key),
                "Fourth shortcut binding mismatch");

        float h=board.getHeight()/scale;
        int[] ids={0,1,2,3,Dock.SETTINGS,Dock.MAIN};
        for(int page=0;page<=1;page++){
            draw();
            for(int i=0;i<ids.length;i++)expectHit(53,72+i*(h-138)/5,ids[i]);
            // Only tap the bottom button, never a user-selected app.
            long now=SystemClock.uptimeMillis();
            MotionEvent e=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,53*scale,(h-66)*scale,0);
            try {
                board.onTouchEvent(e);
                e.setAction(MotionEvent.ACTION_UP);
                board.onTouchEvent(e);
            } finally {e.recycle();}
            board.settle();
            check(board.page==1-page && !board.expanded,"Bottom button did not switch home/grid");
        }
    }
    private void player() throws Exception {
        check(!track.isEmpty() && hits[9].contains(track),"Progress outside music column");
        expectHit(track,(Integer)field("SEEK"));
        for(int id:new int[]{8,10,11}){
            check(hits[9].contains(hits[id]),"Control outside music column");
            expectHit(hits[id],id);
        }
    }
    private void exercise() throws Exception {
        home.prefs.edit().putBoolean(AmapLink.THREE_PREF,true).apply();
        board.layoutCards();
        Rect map=bounds();
        check(map.width()<map.height() && map.left>0,"Expected a portrait map beside the dock");
        board.expanded=true;
        Rect wide=bounds();
        board.expanded=false;
        check(wide.left==map.left && wide.width()>map.width() && map.equals(bounds()),
                "Map size or dock changed on return");
        if(!guiding)dock();
        Intent song=new Intent().putExtra("title","沿海公路").putExtra("artist","轻途测试")
                .putExtra("line","蓝色路牌在风里摇晃").putExtra("next","下一站是海边的灯塔")
                .putExtra("position",62000).putExtra("duration",204000)
                .putExtra("seekable",true).putExtra("playing",false);
        MusicLink.publish(song);
        check("沿海公路".equals(home.music.title) && home.music.line!=null && home.music.nextLine!=null
                && Boolean.FALSE.equals(home.music.playing),"Paused lyric frame missing");
        draw();
        player();
        int[] xy=new int[2];
        board.getLocationOnScreen(xy);
        if(guiding){
            check(home.map.visible()!=null,"Start a test route on AMap first");
            RectF finish=(RectF)field("finish");
            expectHit(finish,(Integer)field("END"));
            check(finish.left*scale+xy[0]>=map.right && finish.right<hits[9].left,"End overlaps map or player");
            board.invalidate();
            return;
        }
        for(int i=12;i<=14;i++){
            expectHit(hits[i],i);
            check(xy[0]+hits[i].left*scale>=map.right && hits[i].right<=hits[9].left,
                    "Place target outside middle column");
        }
        RectF panel=new RectF(hits[9]);
        board.showingFavorites=true;
        home.favoriteResult(null,"测试收藏");
        draw();
        player();
        check(same(panel,hits[9]),"Favorites displaced music");
        int close=(Integer)field("FAV_CLOSE");
        expectHit(hits[close],close);
        check(hits[close].right<=panel.left,"Favorites overlap player");
        board.closeFavorites();
        home.prefs.edit().putBoolean(AmapLink.THREE_PREF,false).apply();
        board.layoutCards();
        draw();
        check(bounds().width()>map.width(),"Legacy layout did not widen map");
        for(int i=12;i<=14;i++){
            expectHit(hits[i],i);
            check(hits[i].bottom<=hits[9].top,"Expected stacked cards");
        }
        home.prefs.edit().putBoolean(AmapLink.THREE_PREF,true).apply();
        board.layoutCards();
        draw();
        check(map.equals(bounds()) && same(panel,hits[9]),"Three-column return mismatch");
        board.invalidate();
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        int status=Activity.RESULT_CANCELED;
        try {
            home=(Home)startActivitySync(new Intent(getTargetContext(),Home.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            try {
                if(guiding){
                    // Observe only distances on the public test route. No location or road names.
                    BroadcastReceiver distances=new BroadcastReceiver(){
                        @Override public void onReceive(Context c,Intent frame){
                            if(frame.getIntExtra("KEY_TYPE",-1)!=10001 || frame.getIntExtra("TYPE",-1)==2)return;
                            result.putInt("first",frame.getIntExtra("SEG_REMAIN_DIS",-1));
                            result.putInt("second",frame.getIntExtra("NEXT_SEG_REMAIN_DIS",-1));
                        }
                    };
                    home.registerReceiver(distances,new IntentFilter("AUTONAVI_STANDARD_BROADCAST_SEND"));
                    try {SystemClock.sleep(5000);}
                    finally {home.unregisterReceiver(distances);}
                }
                ui(()->{prepare();exercise();return null;});
                if(capture){
                    SystemClock.sleep(350);
                    Bundle progress=new Bundle();
                    progress.putString("stage","COLUMNS_MUSIC");
                    sendStatus(1,progress);
                    SystemClock.sleep(8000);
                }
            } finally {
                if(prepared)ui(()->{restore();return null;});
            }
            result.putString("test",guiding?"PASS guidance, end target, paused lyrics, seek, restore":
                    "PASS portrait map, four shortcuts, home/grid, places, paused lyrics, seek, favorites, two columns, restore");
            status=Activity.RESULT_OK;
        } catch(Throwable failure) {
            result.putString("test",android.util.Log.getStackTraceString(failure));
        } finally {finish(status,result);}
    }
}
