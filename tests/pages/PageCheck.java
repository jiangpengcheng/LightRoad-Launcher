package cn.lightroad.home;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.FutureTask;

/** KitArm only. Uses the real view hierarchy without login or audio playback. */
public final class PageCheck extends Instrumentation {
    private static final int HOME_X=56, HOME_Y=603;
    private Home home;
    private Dashboard rail;
    private IBinder token;
    private Activity player;
    private boolean frames, exerciseSources,exerciseTheme;
    private int openCount;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        frames=args!=null && "true".equals(args.getString("frame"));
        exerciseSources=args!=null && "true".equals(args.getString("sources"));
        exerciseTheme=args!=null && "true".equals(args.getString("theme"));
        start();
    }
    @Override public void callActivityOnCreate(Activity activity,Bundle state){
        super.callActivityOnCreate(activity,state);
        if(Catalog.MUSIC.equals(activity.getClass().getName()))player=activity;
    }
    // The synthetic MusicCheck replaces the service. This test must exercise a
    // real system binding to catch ActivityManager rejecting an embedded token.
    private boolean connected(){
        if(player==null || player.isDestroyed() || player.getParent()!=home)return false;
        try{
            java.lang.reflect.Field service=player.getClass().getDeclaredField("service");
            service.setAccessible(true);
            return service.get(player) instanceof Service;
        }catch(ReflectiveOperationException ex){throw new AssertionError(ex);}
    }
    private void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private void main(Runnable fn) throws Exception {
        FutureTask<Void> call=new FutureTask<>(fn,null);
        runOnMainSync(call);
        call.get();
    }
    private void stage(String message){
        Bundle b=new Bundle();
        b.putString("stage",message);
        sendStatus(1,b);
        if(frames)SystemClock.sleep(3500);
    }
    private void verifyWindow(){
        check(home.board==rail && rail.getWindowToken()==token && home.hasWindowFocus(),"changed home window");
        check(home.pages.getLeft()==111 && home.pages.getRight()==1280,"rail width");
    }
    private void verifyHomeButton(){
        Bitmap strip=Bitmap.createBitmap(home.pages.getLeft(),rail.getHeight(),Bitmap.Config.ARGB_8888);
        try{
            rail.draw(new Canvas(strip));
            // The house is solid at its center. The app grid has a dark gap there.
            check(Color.red(strip.getPixel(HOME_X,HOME_Y))>220,"missing bottom home icon on "+home.pages.page());
        }finally{strip.recycle();}
    }
    private void open(String key) throws Exception {
        main(()->{
            if(ModuleHost.SETTINGS.equals(key))home.settings();
            else home.launchApp(home.catalog.module(key));
            ModuleHost deck=home.pages;
            check(key.equals(deck.page()),"cannot open "+key);
            check(deck.getChildAt(deck.getChildCount()-1).getTranslationX()>0,"no entry translation");
        });
        SystemClock.sleep(960);
        waitForIdleSync();
        if(Catalog.MUSIC.equals(key)){
            for(int i=0;i<30;i++){
                FutureTask<Boolean> probe=new FutureTask<>(this::connected);
                runOnMainSync(probe);
                if(probe.get())break;
                SystemClock.sleep(100);
            }
            main(()->check(connected(),"music service was not connected"));
        }
        main(()->{
            verifyWindow();
            check(home.pages.coversBoard() && home.pages.getChildCount()==1,"offscreen pages retained");
            verifyHomeButton();
            check(!rail.mapBounds(new Rect()),"map overlaps module");
            check(!text(home.pages).contains("云途"),"unexpected branding");
        });
        openCount++;
    }
    private String text(View view){
        if(view.getVisibility()!=View.VISIBLE)return "";
        if(view instanceof TextView)return ((TextView)view).getText().toString()+" ";
        StringBuilder result=new StringBuilder();
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)result.append(text(group.getChildAt(i)));
        }
        return result.toString();
    }
    private View find(View v,Class<?> type,String label){
        if(!v.isShown())return null;
        if(type.isInstance(v) && (label==null || v instanceof TextView &&
              label.contentEquals(((TextView)v).getText())))return v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){
                View child=find(group.getChildAt(i),type,label);
                if(child!=null)return child;
            }
        }
        return null;
    }
    private void touch(long t,int index,int action,int x,int y){
        MotionEvent event=MotionEvent.obtain(t,t+index*55,action,x,y,0);
        home.dispatchTouchEvent(event);
        event.recycle();
    }
    private void swipe(int x,int y,int dx,int dy,boolean moves){
        long t=SystemClock.uptimeMillis();
        touch(t,0,0,x,y);
        for(int i=1;i<=5;i++)touch(t,i,2,x+dx*i/5,y+dy*i/5);
        float offset=home.pages.getChildAt(0).getTranslationX();
        check(moves ? offset>0 && offset<=dx : offset==0,"drag "+offset+" at "+x+","+y);
        touch(t,6,1,x+dx,y+dy);
    }
    private void returned() throws Exception {
        SystemClock.sleep(720);
        waitForIdleSync();
        main(()->{
            verifyWindow();
            check(rail.page==0 && !home.pages.active() && home.pages.getChildCount()==0,"not released on return");
            check(player==null || player.isDestroyed(),"music page not destroyed");
            check(rail.mapBounds(new Rect()),"map not restored");
        });
    }
    private void back() throws Exception {
        main(()->swipe(422,304,625,2,true));
        returned();
    }
    private boolean isBluetooth(){
        return "bluetooth".equals(home.getSharedPreferences("yuntu_settings",0).getString("playbackSource","cloud"));
    }
    private void chooseSource(String label,String expected) throws Exception {
        main(()->check(find(home.pages,TextView.class,label).performClick(),"tap "+label));
        for(int i=0;i<40;i++){
            FutureTask<Boolean> updated=new FutureTask<>(()->{
                View choice=find(home.pages,TextView.class,label);
                return choice!=null && choice.isSelected() && text(home.pages).contains(expected);
            });
            runOnMainSync(updated);
            if(updated.get()){
                main(()->{
                    String all=text(home.pages);
                    boolean bt="蓝牙".equals(label);
                    check(bt==isBluetooth() && bt==all.contains("蓝牙歌名"),"Bluetooth settings");
                    check(all.contains("强制播放")==(!bt && Build.VERSION.SDK_INT==19),"focus setting "+label);
                    check(bt!=all.contains("音乐账号") && bt!=all.contains("播放音质")
                            && bt!=all.contains("私人 FM"),"wrong settings for "+label);
                    check(!all.contains("网易云音乐账号") || !all.contains("QQ 音乐账号"),"stale account");
                });
                return;
            }
            SystemClock.sleep(75);
        }
        throw new AssertionError("source did not update: "+label);
    }
    private void checkSettings() throws Exception {
        open(ModuleHost.SETTINGS);
        main(()->{
            String labels=text(home.pages);
            for(String s:new String[]{"桌面与应用","导航","音乐","系统与帮助","快捷控制"})check(labels.contains(s),s);
            home.pages.musicSettings();
        });
        waitForIdleSync();
        main(()->{
            String labels=text(home.pages);
            for(String s:new String[]{"播放音源","网易云","QQ 音乐","蓝牙","续播","常亮","音频诊断","停止播放"})
                check(labels.contains(s),"missing "+s);
            check(isBluetooth()==labels.contains("蓝牙歌名"),"Bluetooth settings");
            if(!isBluetooth())for(String s:new String[]{"音乐账号","播放音质","私人 FM"})
                check(labels.contains(s),"missing "+s);
        });
        if(exerciseSources){
            check(("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                    && !home.getSharedPreferences("qq-session",0).contains("credential")
                    && !home.getSharedPreferences("native-session",0).contains("cookie")
                    && !home.getFileStreamPath("queue.json").exists()
                    && !home.getFileStreamPath("queue-netease.json").exists(),"empty emulator only");
            String original=home.getSharedPreferences("yuntu_settings",0).getString("playbackSource","cloud");
            chooseSource("网易云","网易云音乐账号");
            chooseSource("蓝牙","蓝牙歌名");
            main(()->{
                Intent status=new Intent(MusicLink.LYRIC).putExtra("title","模拟手机")
                        .putExtra("directBluetooth",true).putExtra("playing",true);
                MusicLink.publish(status);
                check(home.getVolumeControlStream()==AudioManager.STREAM_MUSIC,"Bluetooth media keys");
                MusicLink.publish(new Intent(status).putExtra("playing",false));
                check(home.getVolumeControlStream()==AudioManager.USE_DEFAULT_STREAM_TYPE,"keys after pause");
                MusicLink.publish(status);
            });
            chooseSource("QQ 音乐","QQ 音乐账号");
            main(()->check(home.getVolumeControlStream()==AudioManager.USE_DEFAULT_STREAM_TYPE,
                    "keys after source switch"));
            if("netease".equals(original))chooseSource("网易云","网易云音乐账号");
            if("bluetooth".equals(original))chooseSource("蓝牙","蓝牙歌名");
            stage("SOURCES");
        }
        stage("SETTINGS");
        back();
    }
    private View preview(View v,String name){
        if(name.equals(v.getContentDescription()))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){
                View found=preview(g.getChildAt(i),name);
                if(found!=null)return found;
            }
        }
        return null;
    }
    private void palette(int state){
        Bundle b=new Bundle();b.putInt("EXTRA_STATE",state);
        home.daylight.frame(10019,b);
    }
    private void position(int type,double lat,double lon){
        Bundle b=new Bundle();b.putInt("TYPE",type);b.putDouble("CAR_LATITUDE",lat);
        b.putDouble("CAR_LONGITUDE",lon);
        home.daylight.frame(10001,b);
    }
    private void themes() throws Exception {
        check("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE),"emulator only");
        SharedPreferences prefs=home.prefs;
        boolean had=prefs.contains("theme"),hadDay=prefs.contains("auto_day");
        int previous=prefs.getInt("theme",0);
        boolean day=prefs.getBoolean("auto_day",false);
        try{
            open(ModuleHost.SETTINGS);
            main(()->{
                check(!text(home.pages).contains("07:00"),"fixed clock");
                preview(home.pages,"日间主题").performClick();
                palette(38);
                check(rail.isLight(),"manual day overridden");
                preview(home.pages,"夜间主题").performClick();
                palette(37);
                check(!rail.isLight(),"manual night overridden");
                preview(home.pages,"自动主题").performClick();
                position(1,31.2,121.5);position(0,0,0);position(2,Double.NaN,10);position(0,91,10);
                check(text(home.pages).contains("跟随系统"),"invalid/simulated position accepted");
                position(2,31.2,121.5);
                check(rail.isLight()==Sunlight.day(System.currentTimeMillis(),31.2,121.5)
                        && text(home.pages).contains("当地日出日落"),"solar fallback");
                palette(37);palette(8);
                check(rail.isLight() && text(home.pages).contains("跟随高德 · 日间"),"map day");
                palette(38);
                position(0,-32.1,-90.2);
                home.refreshTheme();
                check(!rail.isLight() && text(home.pages).contains("跟随高德 · 夜间"),"map night");
            });
            stage("AUTO_THEME");
            back();
            open(Catalog.MUSIC);
            main(()->{
                Activity same=player;
                TextView title=(TextView)find(home.pages,TextView.class,"音乐");
                check(title.getCurrentTextColor()==0xfff5f9ff,"night music");
                palette(37);
                title=(TextView)find(home.pages,TextView.class,"音乐");
                check(title.getCurrentTextColor()==0xff132745 && rail.isLight(),"day music");
                palette(38);
                check(!rail.isLight() && same==player && connected(),"lost playback service");
                verifyWindow();
            });
            stage("MUSIC_THEME");
            back();
            open(Catalog.MANAGER);
            main(()->check(find(home.pages,TextView.class,"仅第三方").performClick(),"manager filter"));
            for(int state:new int[]{37,38}){
                boolean light=state==37;
                main(()->{
                    palette(state);
                    TextView title=(TextView)find(home.pages,TextView.class,"轻途管家");
                    check(rail.isLight()==light && title.getCurrentTextColor()==(light?0xff132745:0xfff4f8ff),
                            "manager palette "+state);
                    check(find(home.pages,TextView.class,"✓ 第三方")!=null,"manager lost filter");
                    verifyWindow();
                });
                stage(light?"MANAGER_DAY":"MANAGER_NIGHT");
            }
            back();
        }finally{
            main(()->{
                SharedPreferences.Editor e=prefs.edit();
                if(had)e.putInt("theme",previous);else e.remove("theme");
                if(hadDay)e.putBoolean("auto_day",day);else e.remove("auto_day");
                e.apply();
                home.daylight.resetMap();
                home.refreshTheme();
            });
        }
    }
    @Override public void onStart(){
        Bundle out=new Bundle();
        int code=Activity.RESULT_CANCELED;
        try{
            home=(Home)startActivitySync(new Intent(getTargetContext(),Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            main(()->{
                rail=home.board;token=rail.getWindowToken();
                check(rail.getWidth()==1280 && rail.getHeight()==672,"KitArm 1280x672 required");
            });
            if(exerciseTheme)themes();
            checkSettings();
            open(Catalog.MUSIC);
            main(()->{
                String labels=text(home.pages);
                for(String s:new String[]{isBluetooth()?"蓝牙播放":"正在播放","歌单","私人 FM","搜索"})check(labels.contains(s),s);
                check(!labels.contains("设置"),"settings still in music");
                // The Bluetooth placeholder legitimately uses 蓝牙音乐 as its title.
                // Only the header should be checked for an unwanted source picker.
                for(String label:new String[]{"QQ 音乐","蓝牙音乐","网易云","蓝牙","播放音源"}){
                    View candidate=find(home.pages,TextView.class,label);
                    if(candidate==null)continue;
                    int[] xy=new int[2];
                    candidate.getLocationOnScreen(xy);
                    check(xy[1]>=96,"source picker still in header");
                }
                String source=home.getSharedPreferences("yuntu_settings",0).getString("playbackSource","cloud");
                for(String tab:new String[]{"歌单","私人 FM","cloud".equals(source)?"雷达模式":"心动播放","搜索"}){
                    View item=find(home.pages,TextView.class,tab);
                    check(item!=null && item.isEnabled()!=isBluetooth(),"online tab state "+tab);
                }
                View seek=find(home.pages,SeekBar.class,null);
                check(seek!=null,"seek bar");
                int[] pos=new int[2];seek.getLocationOnScreen(pos);
                swipe(pos[0]+10,pos[1]+seek.getHeight()/2,300,1,false);
                swipe(420,320,23,-120,false);
                swipe(420,320,50,2,true);
            });
            SystemClock.sleep(550);
            main(()->check(home.pages.coversBoard(),"short drag was not cancelled"));
            stage("MUSIC");
            back();
            main(()->rail.navigate(1));
            SystemClock.sleep(480);
            open(Catalog.MANAGER);
            stage("MANAGER");
            main(()->{
                long t=SystemClock.uptimeMillis();
                touch(t,0,MotionEvent.ACTION_DOWN,HOME_X,HOME_Y);
                touch(t,1,MotionEvent.ACTION_UP,HOME_X,HOME_Y);
            });
            returned();
            open(Catalog.MANAGER);
            back();
            open(Catalog.MUSIC);
            open(ModuleHost.SETTINGS);
            main(()->check(text(home.pages).contains("播放音源"),"gear from music"));
            open(Catalog.MANAGER);
            main(()->home.onBackPressed());
            returned();
            main(()->{
                home.settings();
                home.pages.show(Catalog.MUSIC);
                home.pages.show(Catalog.MANAGER);
                home.pages.close();
            });
            returned();
            code=Activity.RESULT_OK;
            out.putString("test","PASS "+openCount+" slide-ins, real music service binding, same window, rail, home button, settings, seek, vertical and short drags, swipe home, app grid, Back, rapid switching, map, view release");
        }catch(Throwable error){
            out.putString("test",android.util.Log.getStackTraceString(error));
        }finally{finish(code,out);}
    }
}
