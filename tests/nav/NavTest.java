package cn.lightroad.home;

import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.SystemClock;
import java.util.*;

/** Test the real broadcast receiver against a virtual clock. No emulator or navigation state needed. */
final class Home extends Context {
    final Home ui=this, board=this, prefs=this, daylight=this, mapOverlay=this;
    boolean mapOverlayVisible;
    void show(Intent intent,Rect bounds){
        assert bounds.right>bounds.left && bounds.bottom>bounds.top;
        sendBroadcast(intent);
        mapOverlayVisible=true;
    }
    void hide(){mapOverlayVisible=false;}
    boolean automatic(){return false;}
    void resetMap(){}
    void frame(int key,android.os.Bundle data){}
    boolean resumed=true;
    boolean focus;
    int page;
    final Map<String,Boolean> options=new HashMap<>();
    final List<Intent> sent=new ArrayList<>();
    final Map<Runnable,Long> tasks=new HashMap<>();
    final PackageManager pm=new PackageManager();
    PackageManager getPackageManager(){return pm;}
    String getPackageName(){return "cn.lightroad.home";}
    IntentFilter registered;
    void registerReceiver(BroadcastReceiver receiver,IntentFilter filter){registered=filter;}
    void unregisterReceiver(BroadcastReceiver receiver){registered=null;}
    void sendBroadcast(Intent i){sent.add(i);}
    boolean hasWindowFocus(){return focus;}
    boolean mapBounds(Rect bounds){
        bounds.left=111;bounds.top=21;bounds.right=610;bounds.bottom=651;
        return focus;
    }
    boolean getBoolean(String key,boolean fallback){return options.getOrDefault(key,fallback);}
    void redrawTop(){}
    void invalidate(){}
    void toast(String message){}
    void post(Runnable r){assert focus;r.run();}
    void postDelayed(Runnable r,long delay) {
        assert delay>0 && !tasks.containsKey(r);
        tasks.put(r,SystemClock.now+delay);
    }
    void removeCallbacks(Runnable r){tasks.remove(r);}
    void advance(long ms) {
        long deadline=SystemClock.now+ms;
        while(!tasks.isEmpty()) {
            Map.Entry<Runnable,Long> next=Collections.min(tasks.entrySet(),Map.Entry.comparingByValue());
            if(next.getValue()>deadline)break;
            SystemClock.now=next.getValue();
            Runnable task=next.getKey();
            tasks.remove(task);
            task.run();
        }
        SystemClock.now=deadline;
    }
}

public final class NavTest {
    private static final String BEGIN="cn.lightroad.home.MAP_IME_BEGIN";
    private static final String END="cn.lightroad.home.MAP_IME_END";
    private static final String CLOSE="com.autonavi.plus.closemap";
    private static boolean grant(Home h,AmapLink map,String token) {
        map.ordered=true;
        map.result=0;
        map.onReceive(h,new Intent(BEGIN).setPackage(h.getPackageName()).putExtra("token",token));
        map.ordered=false;
        return map.result==-1;
    }
    private static String lastToken(Home h) {
        return h.sent.get(h.sent.size()-1).getStringExtra("lr_ime_token");
    }
    private static void searchFocus() {
        Home h=new Home();
        AmapLink map=new AmapLink(h);
        h.focus=true;
        map.resume(AmapLink.DEFAULT_PACKAGE);
        assert lastToken(h)==null && !h.registered.actions.contains(BEGIN);
        assert !grant(h,map,null);
        h.pm.sameSigner=true;
        map.resume("other.app");
        assert lastToken(h)==null && !h.registered.actions.contains(BEGIN);
        map.resume(AmapLink.DEFAULT_PACKAGE);
        assert h.registered.actions.contains(BEGIN) && h.registered.actions.contains(END);
        String token=lastToken(h);
        assert UUID.fromString(token).toString().equals(token);
        h.advance(1000);
        assert token.equals(lastToken(h));
        assert !grant(h,map,null) && !grant(h,map,"") && !grant(h,map,"stale");
        h.page=1;
        assert !grant(h,map,token);
        h.page=0;
        h.resumed=false;
        assert !grant(h,map,token);
        h.resumed=true;
        map.ordered=true;
        map.onReceive(h,new Intent(BEGIN).putExtra("token",token));
        assert map.result==0;
        map.ordered=false;
        map.onReceive(h,new Intent(BEGIN).setPackage(h.getPackageName()).putExtra("token",token));
        map.focusChanged(h.focus=false);
        assert !h.mapOverlayVisible;
        assert CLOSE.equals(h.sent.get(h.sent.size()-1).getAction());
        assert !grant(h,map,token);
        map.focusChanged(h.focus=true);
        assert !token.equals(lastToken(h)) && !grant(h,map,token);
        assert grant(h,map,lastToken(h));
        h.advance(3000); // No handoff. Losing focus must close the map normally.
        map.focusChanged(h.focus=false);
        assert CLOSE.equals(h.sent.get(h.sent.size()-1).getAction());
        map.focusChanged(h.focus=true);
        token=lastToken(h);
        int count=h.sent.size();
        assert grant(h,map,token);
        map.focusChanged(h.focus=false);
        h.advance(30000);
        assert h.mapOverlayVisible; // A paired map search still owns the window.
        assert h.tasks.isEmpty() && h.sent.size()==count;
        map.onReceive(h,new Intent(END).setPackage(h.getPackageName()).putExtra("token","stale"));
        h.advance(3000);
        assert h.sent.size()==count;
        Intent end=new Intent(END).setPackage(h.getPackageName()).putExtra("token",token);
        map.onReceive(h,end);
        h.advance(250);
        map.focusChanged(h.focus=true);
        h.advance(3000);
        assert h.sent.size()==count && h.tasks.isEmpty(); // No close/show loop on keyboard return.
        assert grant(h,map,token);
        map.focusChanged(h.focus=false);
        map.focusChanged(h.focus=true);
        map.onReceive(h,end);
        h.advance(3000);
        assert h.sent.size()==count && h.tasks.isEmpty();
        map.focusChanged(h.focus=false);
        assert CLOSE.equals(h.sent.get(count++).getAction());
        map.focusChanged(h.focus=true);
        assert grant(h,map,lastToken(h));
        map.focusChanged(h.focus=false);
        map.dismissInput(); // Fullscreen button.
        assert CLOSE.equals(h.sent.get(h.sent.size()-1).getAction()) && h.tasks.isEmpty();
        map.focusChanged(h.focus=true);
        token=lastToken(h);
        assert grant(h,map,token);
        map.focusChanged(h.focus=false);
        map.onReceive(h,end.putExtra("token",token));
        h.advance(2000); // No window focus after END.
        assert CLOSE.equals(h.sent.get(h.sent.size()-1).getAction());
        map.focusChanged(h.focus=true);
        token=lastToken(h);
        assert grant(h,map,token);
        map.focusChanged(h.focus=false);
        map.pause();
        assert CLOSE.equals(h.sent.get(h.sent.size()-1).getAction()) && h.tasks.isEmpty();
        assert h.registered==null && !grant(h,map,token);
    }
    private static Intent frame(int type) {
        return new Intent("AUTONAVI_STANDARD_BROADCAST_SEND").putExtra("KEY_TYPE",type);
    }
    private static Intent light(int color,int seconds) {
        return frame(60073).putExtra("trafficLightStatus",color)
                .putExtra("redLightCountDownSeconds",seconds).putExtra("greenLightLastSecond",3);
    }
    private static Intent cruise(String road) {
        return frame(10001).putExtra("TYPE",2).putExtra("CUR_ROAD_NAME",road);
    }
    private static Intent guidance() {
        return frame(10001).putExtra("TYPE",0).putExtra("NEW_ICON",3).putExtra("SEG_REMAIN_DIS",24)
                .putExtra("NEXT_ROAD_NAME","宏泰西街").putExtra("ROUTE_REMAIN_DIS",9200)
                .putExtra("ROUTE_ALL_DIS",10000).putExtra("ROUTE_REMAIN_TIME",1260)
                .putExtra("ROUTE_REMAIN_TIME_AUTO","21分钟").putExtra("ROUTE_REMAIN_DIS_AUTO","9.2公里");
    }
    private static void detailFrames() {
        Home h=new Home();
        AmapLink map=new AmapLink(h);
        map.resume(AmapLink.DEFAULT_PACKAGE);
        Intent data=guidance().putExtra("ETA_TEXT","23:45到达").putExtra("endPOIName","测试终点")
                .putExtra("CUR_ROAD_NAME","广泽西街").putExtra("NEXT_NEXT_TURN_ICON",3)
                .putExtra("NEXT_SEG_REMAIN_DIS",208).putExtra("NEXT_SEG_REMAIN_DIS_AUTO","208米")
                .putExtra("NEXT_NEXT_ROAD_NAME","宏泰东街");
        map.onReceive(h,data);
        Turn first=map.visible();
        assert first!=null && "广泽西街".equals(first.currentRoad) && "测试终点".equals(first.destination);
        assert "23:45".equals(first.eta) && "184米后右转 · 宏泰东街".equals(first.then);
        assert "9.2公里".equals(first.leftDistance) && "21分钟".equals(first.duration);
        map.onReceive(h,data.putExtra("ETA_TEXT","23:46到达"));
        assert "23:46".equals(map.visible().eta);
        map.onReceive(h,data.putExtra("CUR_ROAD_NAME","新路"));
        assert "新路".equals(map.visible().currentRoad);
        map.onReceive(h,data.putExtra("endPOIName","新终点"));
        assert "新终点".equals(map.visible().destination);
        map.onReceive(h,data.putExtra("NEXT_NEXT_TURN_ICON",2));
        assert "184米后左转 · 宏泰东街".equals(map.visible().then);
        map.onReceive(h,data.putExtra("NEXT_SEG_REMAIN_DIS",23));
        assert map.visible().then.isEmpty();
        map.onReceive(h,data.putExtra("NEXT_SEG_REMAIN_DIS",24));
        assert map.visible().then.isEmpty();
        map.onReceive(h,data.putExtra("NEXT_SEG_REMAIN_DIS",0));
        assert map.visible().then.isEmpty();
        map.onReceive(h,guidance());
        assert map.visible().then.isEmpty() && map.visible().currentRoad.isEmpty() && map.visible().destination.isEmpty();
        map.onReceive(h,data);
        h.advance(9500);
        Turn same=map.visible();
        map.onReceive(h,data);
        h.advance(9500);
        assert same!=null && map.visible()==same;
        h.advance(500);
        assert map.visible()==null && h.tasks.isEmpty();
        map.onReceive(h,data);
        map.onReceive(h,cruise("巡航路"));
        assert map.visible()==null && "巡航路".equals(map.cruiseRoad());
        map.pause();
    }
    private static void windowMode() {
        Home h=new Home();
        AmapLink map=new AmapLink(h);
        map.onExpandedSizeChanged(1169,672);
        h.focus=true;
        map.resume(AmapLink.DEFAULT_PACKAGE);
        assert h.sent.size()==1 && h.sent.get(0).getExtras().getInt("lr_crop",-1)==0;
        assert h.mapOverlayVisible;
        map.onReceive(h,guidance());
        assert h.sent.size()==1; // A narrow map needs no AMap crop compensation.
        h.options.put(AmapLink.THREE_PREF,false);
        map.request();
        assert h.sent.size()==2 && h.sent.get(1).getExtras().getInt("lr_crop",-1)==1;
        h.options.put(AmapLink.CROP_PREF,false);
        map.request();
        assert h.sent.size()==3 && h.sent.get(2).getExtras().getInt("lr_crop",-1)==0;
        map.pause();
        assert h.tasks.isEmpty() && !h.mapOverlayVisible;
    }
    public static void main(String[] args) {
        searchFocus();
        detailFrames();
        windowMode();
        Home h=new Home();
        AmapLink map=new AmapLink(h);
        map.resume(AmapLink.DEFAULT_PACKAGE);
        Intent guide=frame(10001).putExtra("TYPE",0).putExtra("NEW_ICON",3).putExtra("SEG_REMAIN_DIS",123);
        map.onReceive(h,cruise(" 夏林路 "));
        assert "夏林路".equals(map.cruiseRoad()) && map.visible()==null;
        h.advance(9800);
        map.onReceive(h,cruise("夏林路"));
        h.advance(500);
        assert "夏林路".equals(map.cruiseRoad());
        h.advance(9500);
        assert map.cruiseRoad()==null && h.tasks.isEmpty();
        map.onReceive(h,cruise("夏\n林路"));
        assert map.cruiseRoad()==null;
        h.options.put("nav_road",false);
        map.onReceive(h,cruise("夏林路"));
        assert map.cruiseRoad()==null;
        h.options.put("nav_road",true);
        map.onReceive(h,cruise("夏林路"));
        map.endNavigation();
        assert h.sent.isEmpty();
        map.onReceive(h,guide);
        map.onReceive(h,light(1,12));
        assert map.cruiseRoad()==null && map.visible()!=null && map.signal()==null;
        h.options.put("nav_countdown",true);
        map.onReceive(h,light(1,12));
        assert map.signal().red && map.signal().seconds==12;
        h.advance(1000);
        assert map.signal().red && map.signal().seconds==11;
        map.onReceive(h,light(4,11));
        assert !map.signal().red && map.signal().seconds==11;
        h.advance(2000);
        assert !map.signal().red && map.signal().seconds==9;
        h.advance(1000);
        assert map.signal()==null && map.visible()!=null;
        map.onReceive(h,light(4,6));
        assert !map.signal().red && map.signal().seconds==6;
        map.onReceive(h,light(4,1));
        h.advance(1000);
        assert map.signal()==null;
        map.onReceive(h,light(1,5));
        map.onReceive(h,light(2,5));
        assert map.signal()==null;
        map.onReceive(h,light(1,Integer.MAX_VALUE));
        assert map.signal()==null;
        map.onReceive(h,light(1,8));
        map.onReceive(h,cruise("夏林路"));
        assert map.signal()==null && map.visible()==null && "夏林路".equals(map.cruiseRoad());
        map.onReceive(h,guide);
        map.onReceive(h,light(4,9));
        assert h.sent.isEmpty();
        map.endNavigation();
        assert h.sent.size()==1 && map.visible()!=null;
        Intent stop=h.sent.get(0);
        assert "AUTONAVI_STANDARD_BROADCAST_RECV".equals(stop.getAction());
        assert AmapLink.DEFAULT_PACKAGE.equals(stop.target);
        assert "com.autonavi.amapauto.adapter.internal.AmapAutoBroadcastReceiver".equals(stop.receiver);
        assert stop.getExtras().getInt("KEY_TYPE",-1)==10010;
        map.onReceive(h,frame(10019).putExtra("EXTRA_STATE",9));
        assert map.visible()==null && map.signal()==null && h.tasks.isEmpty();
        map.onReceive(h,light(4,8));
        assert map.signal()==null;
        map.resume("other.app");
        map.onReceive(h,guide);
        map.endNavigation();
        assert h.sent.size()==1;
        map.pause();
        map.onReceive(h,guide);
        assert map.visible()==null && h.tasks.isEmpty();
        System.out.println("PASS NavTest");
    }
}
