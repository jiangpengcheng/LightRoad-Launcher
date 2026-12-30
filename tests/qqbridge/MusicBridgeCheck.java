package io.github.yuntumusic.lr;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.Service;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import org.json.JSONArray;
import org.json.JSONObject;

/** Exercises the installed player's real broadcast path on a clean KitKat AVD. */
public final class MusicBridgeCheck extends Instrumentation {
    private static final String PKG="io.github.yuntumusic.lr";
    private static final String TITLE="云途联动测试", ARTIST="测试歌手";
    private static final String FIRST="当前行显示测试", SECOND="下一行显示测试", THIRD="跳转显示测试";
    private boolean frames;
    private Relay relay;
    private Service service;
    private Object floating,player;
    private Object track;

    // Observe the sender's intents before forwarding them unchanged to the real launcher.
    // A receiver in this test APK cannot receive an intent restricted to cn.lightroad.home.
    private static final class Relay extends ContextWrapper {
        Intent sent;
        int count;
        Relay(Context target){ super(target); }
        @Override public void sendBroadcast(Intent intent){
            if("cn.lightroad.home.LYRIC".equals(intent.getAction())){
                if(!"cn.lightroad.home".equals(intent.getPackage()))
                    throw new AssertionError("Unexpected lyric destination");
                sent=new Intent(intent);
                count++;
            }
            super.sendBroadcast(intent);
        }
        @Override public SharedPreferences getSharedPreferences(String name,int mode){
            // Always exercise the default, floating-window-off path.
            return super.getSharedPreferences("qqbridge-test-defaults",Context.MODE_PRIVATE);
        }
    }

    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        frames=args!=null && "true".equals(args.getString("frame"));
        start();
    }

    private static Field field(Object owner,String key) throws Exception {
        Field f=owner.getClass().getDeclaredField(key);
        f.setAccessible(true);
        return f;
    }

    private static Object create(Class<?> type,Class<?>[] signature,Object... args) throws Exception {
        Constructor<?> c=type.getDeclaredConstructor(signature);
        c.setAccessible(true);
        return c.newInstance(args);
    }

    private static Object call(Object owner,String name) throws Exception {
        Method m=owner.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(owner);
    }

    private void ui(Callable<Void> op) throws Exception {
        FutureTask<Void> task=new FutureTask<>(op);
        runOnMainSync(task);
        task.get();
    }

    @SuppressWarnings("unchecked")
    private Void setup() throws Exception {
        Context target=getTargetContext();
        if(!PKG.equals(target.getPackageName()))throw new AssertionError("Wrong target");
        ClassLoader loader=target.getClassLoader();
        Class<?> svc=loader.loadClass(PKG+".PlaybackService");
        // Use the real service with a controlled base context. Skip onCreate so no saved
        // queue, account, startup action, system media registration or API call is needed.
        service=(Service)create(svc,new Class<?>[0]);
        relay=new Relay(target);
        Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);
        attach.setAccessible(true);
        attach.invoke(service,relay);

        String id="fixture-qqbridge";
        JSONObject song=new JSONObject().put("id",id).put("name",TITLE).put("artist",ARTIST).put("duration",60000);
        track=create(loader.loadClass(PKG+".Track"),new Class<?>[]{JSONObject.class},song);
        ((List<Object>)field(service,"queue").get(service)).add(track);
        field(service,"index").setInt(service,0);
        if(call(service,"current")!=track)throw new AssertionError("Missing test track");

        // Only its cached position is needed. Never prepare or start any audio.
        player=create(loader.loadClass(PKG+".AsyncPlayer"),
            new Class<?>[]{Context.class,loader.loadClass(PKG+".AsyncPlayer$Listener")},target,null);
        field(service,"player").set(service,player);
        field(service,"ready").setBoolean(service,true);
        floating=create(loader.loadClass(PKG+".FloatingPlayer"),new Class<?>[]{svc},service);
        field(service,"floatingPlayer").set(service,floating);
        // Seed the real track-id cache before the very first update to skip lyric fetching.
        field(floating,"lyricSong").set(floating,id);
        field(floating,"lyricLines").set(floating,new JSONArray()
            .put(new JSONObject().put("time",1000).put("text",FIRST))
            .put(new JSONObject().put("time",6000).put("text",SECOND))
            .put(new JSONObject().put("time",12000).put("text",THIRD)));
        return null;
    }

    private void step(int position,boolean playing,boolean stopped,String line,String next,String stage) throws Exception {
        ui(()->{
            field(player,"position").setInt(player,position);
            field(service,"stopped").setBoolean(service,stopped);
            field(service,"playing").setBoolean(service,playing);
            field(service,"wantsPlay").setBoolean(service,playing);
            if(!Integer.valueOf(position).equals(call(service,"position")))throw new AssertionError("Position mismatch");
            relay.sent=null;
            call(service,"updateFloatingPlayer");
            if(field(floating,"card").get(floating)!=null)throw new AssertionError("Unexpected overlay");
            Intent i=relay.sent;
            if(i==null || i.getBooleanExtra("playing",!playing)!=playing
                    || !(stopped?"":TITLE).equals(i.getStringExtra("title"))
                    || !(stopped?"":ARTIST).equals(i.getStringExtra("artist"))
                    || !line.equals(i.getStringExtra("line"))
                    || !next.equals(i.hasExtra("next")?i.getStringExtra("next"):""))
                throw new AssertionError("Broadcast mismatch at "+stage+" "+(i==null?"none":i.getExtras()));
            return null;
        });
        if(frames){
            SystemClock.sleep(450);
            Bundle b=new Bundle();
            b.putString("stage",stage);
            sendStatus(1,b);
            SystemClock.sleep(4000);
        }
    }

    @Override public void onStart(){
        Bundle result=new Bundle();
        int code=Activity.RESULT_CANCELED;
        try {
            try {
                ui(this::setup);
                step(2000,true,false,FIRST,SECOND,"QQ_LRC_FRAME");
                step(2000,false,false,FIRST,SECOND,"QQ_LRC_PAUSE");
                step(6100,true,false,SECOND,THIRD,"QQ_LRC_SEEK");
                step(6100,false,true,"","","QQ_LRC_STOPPED");
            } finally {
                ui(()->{
                    try { if(floating!=null)call(floating,"destroy"); }
                    finally { if(player!=null)call(player,"close"); }
                    return null;
                });
            }
            result.putString("test","PASS real service broadcasts, overlay off, timed lines, pause, seek, stop. Sent "+relay.count);
            code=Activity.RESULT_OK;
        } catch(Throwable failure) {
            result.putString("test",android.util.Log.getStackTraceString(failure));
        }
        finish(code,result);
    }
}
