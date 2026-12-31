package cn.lightroad.home;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.MotionEvent;
import java.util.*;
import java.io.*;
import java.util.concurrent.FutureTask;

/** AVD only. No real services, audio playback, permission grants or changes to other apps. */
public final class UnifiedCheck extends Instrumentation {
    private Home home;
    private SharedPreferences prefs;
    private boolean frames;
    private static final String GUIDE="AUTONAVI_STANDARD_BROADCAST_SEND";
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        frames=args!=null && "true".equals(args.getString("frame"));
        start();
    }

    private void stage(String message){
        Bundle status=new Bundle();
        status.putString("stage",message);
        sendStatus(1,status);
        if(frames)SystemClock.sleep(3700);
    }
    private void check(boolean ok,String message){
        if(!ok)throw new AssertionError(message);
    }
    private void main(Runnable fn) throws Exception {
        FutureTask<Void> call=new FutureTask<>(fn,null);
        runOnMainSync(call);
        call.get();
    }
    private void gesture(int x,int y,int endX,int endY){
        long t=SystemClock.uptimeMillis();
        for(int i=0;i<3;i++) {
            MotionEvent ev=MotionEvent.obtain(t,t+50*i,i==0?0:i==1?2:1,x+(endX-x)*i/2,y+(endY-y)*i/2,0);
            home.board.onTouchEvent(ev);
            ev.recycle();
        }
    }
    // The overlay has its own input window. Test the dashboard's fallback here.
    private void holdApps(){
        long t=SystemClock.uptimeMillis();
        MotionEvent ev=MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,58,603,0);
        try{
            home.board.onTouchEvent(ev);
            check(home.board.performLongClick(),"hold app grid");
            ev.setAction(MotionEvent.ACTION_UP);
            home.board.onTouchEvent(ev);
        }finally{ev.recycle();}
    }
    private void apps(){
        Catalog cat=home.catalog;
        Catalog.App music=cat.module(Catalog.MUSIC),manager=cat.module(Catalog.MANAGER);
        check(music!=null && manager!=null && cat.internal(music.component) && cat.internal(manager.component),"modules");
        check(cat.icon(manager)!=null && cat.icon(music)!=null,"resources");
        cat.resetOrder();cat.setHidden(Collections.<String>emptySet());
        gesture(1090,350,890,350);
        check(home.board.page==1,"grid swipe");
        int n=cat.grid().size();
        check(n>15,"requires two app pages");
        Catalog.App first=cat.grid().get(0);
        home.board.move(first);
        gesture(1000,300,300,300);
        check(home.board.page==2,"next page");
        gesture(236,166,236,166);
        cat.reloadList();
        check(cat.grid().get(15).component.equals(first.component),"cross-page move");
        cat.setHidden(Collections.singleton(first.component.flattenToString()));cat.reloadList();
        check(cat.grid().size()==n-1 && cat.all().size()==n,"hide only on grid");
        cat.setHidden(Collections.<String>emptySet());cat.reloadList();
        check(cat.grid().get(15).component.equals(first.component),"restore");
        home.board.navigate(0);
        holdApps();
        check(home.board.expanded,"expand");
        holdApps();
        check(!home.board.expanded,"restore map");
        gesture(1050,42,1050,210);
    }
    private void nav(){
        home.quick.dismiss();
        prefs.edit().putInt("theme",1).putBoolean("nav_countdown",true).putBoolean("nav_road",true).apply();
        home.board.refreshClock();check(Home.light(prefs),"day");
        home.map.onReceive(home,new Intent(GUIDE).putExtra("KEY_TYPE",10001).putExtra("TYPE",2).putExtra("CUR_ROAD_NAME","巡航测试路"));
        check("巡航测试路".equals(home.map.cruiseRoad()),"cruise");
        home.music.resume(home.getPackageName());
        MusicLink.publish(new Intent().putExtra("title","轻途联调测试").putExtra("artist","测试曲目")
            .putExtra("line","当前行显示测试").putExtra("next","下一行显示测试")
            .putExtra("duration",197000).putExtra("position",93000).putExtra("playing",false).putExtra("seekable",true));
        home.music.pause();home.music.resume(home.getPackageName());
        check("当前行显示测试".equals(home.music.line) && !home.music.playing && home.music.position==93000 &&
                    home.music.duration==197000 && home.music.seekable,"paused snapshot");
    }
    private void signal() {
        prefs.edit().putInt("theme",0).apply();
        home.board.refreshClock();check(!Home.light(prefs),"night");
        home.map.onReceive(home,new Intent(GUIDE).putExtra("KEY_TYPE",10001).putExtra("TYPE",1)
            .putExtra("NEW_ICON",3).putExtra("SEG_REMAIN_DIS",230).putExtra("NEXT_ROAD_NAME","引导测试路")
            .putExtra("ROUTE_REMAIN_DIS",4200).putExtra("ROUTE_REMAIN_TIME",600));
        home.map.onReceive(home,new Intent(GUIDE).putExtra("KEY_TYPE",60073).putExtra("trafficLightStatus",1)
            .putExtra("redLightCountDownSeconds",25));
        check(home.map.signal()!=null && home.map.cruiseRoad()==null && home.map.visible()!=null,"signal");
    }
    private void wall() throws Exception {
        File wall=new File(home.getFilesDir(),"wallpaper.jpg");
        if(wall.exists())return; // Never overwrite an existing wallpaper.
        File sample=File.createTempFile("cover",".png",home.getCacheDir());
        try {
            Bitmap picture=Bitmap.createBitmap(320,180,Bitmap.Config.RGB_565);
            picture.eraseColor(Color.rgb(40,100,150));
            try(FileOutputStream out=new FileOutputStream(sample)){
                picture.compress(Bitmap.CompressFormat.PNG,90,out);
            }
            picture.recycle();
            main(()->home.wallpaper.picked(Uri.fromFile(sample)));
            for(int i=0;i<80 && !wall.isFile();i++)SystemClock.sleep(100);
            check(wall.isFile(),"wallpaper import");
            BitmapFactory.Options o=new BitmapFactory.Options();
            o.inJustDecodeBounds=true;BitmapFactory.decodeFile(wall.getAbsolutePath(),o);
            check(o.outWidth>0 && o.outWidth<=800 && o.outHeight<=480,"bounded wallpaper");
        }finally{wall.delete();sample.delete();}
    }
    @Override public void onStart(){
        Bundle out=new Bundle();
        int code=Activity.RESULT_CANCELED;
        SharedPreferences.Editor restore=null;
        try {
            home=(Home)startActivitySync(new Intent(getTargetContext(),Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            prefs=home.prefs;
            check(home.board.getWidth()==1280 && home.board.getHeight()==672,"KitArm layout required");
            check(home.map.installed,"installed AMap required");
            restore=prefs.edit();
            Map<String,?> original=prefs.getAll();
            for(String key:new String[]{"hidden","order","theme","nav_countdown","nav_road"}){
                Object v=original.get(key);
                if(v instanceof Integer)restore.putInt(key,(Integer)v);
                else if(v instanceof Boolean)restore.putBoolean(key,(Boolean)v);
                else if(v instanceof String)restore.putString(key,(String)v);
                else if(v instanceof Set)restore.putStringSet(key,new HashSet<>(home.catalog.hidden()));
                else restore.remove(key);
            }
            main(this::apps);
            SystemClock.sleep(700);
            check(!home.hasWindowFocus(),"pull down panel");
            stage("PANEL");
            main(this::nav);
            SystemClock.sleep(1200);
            stage("DAY");
            main(this::signal);
            stage("NIGHT");
            if(!frames)SystemClock.sleep(3500);
            main(()->check(home.map.signal()==null,"signal expired"));
            wall();
            out.putString("test","PASS modules, icons, swipe, reorder, hide/restore, full map, pull-down, themes, cruise, lyrics, progress, signal expiry, wallpaper");
            code=Activity.RESULT_OK;
        }catch(Throwable error){
            out.putString("test",android.util.Log.getStackTraceString(error));
        }finally{
            if(restore!=null)restore.commit();
            finish(code,out);
        }
    }
}
