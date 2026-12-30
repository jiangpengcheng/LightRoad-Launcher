package cn.lightroad.home;

import android.content.res.Configuration;
import android.os.Bundle;
import android.os.SystemClock;

/** Only consumes display state and already-broadcast guide data, never starts GPS. */
final class Daylight {
    private static final long HOUR=3600000L;
    private final Home home;
    private int mapState;
    private long mapUntil, positionUntil;
    private long cachedUntil;
    private double north,east;
    private String source="";

    Daylight(Home home){
        this.home=home;
        // Avoid a bright flash while waiting for the first map response on a night drive.
        if(automatic() && home.prefs.contains("auto_day"))cachedUntil=SystemClock.elapsedRealtime()+15000;
    }

    boolean automatic(){ return home.prefs.getInt("theme",0)==2; }

    String description(){
        if(!automatic())return "自动模式优先跟随高德，按当地日出日落补充";
        return "自动 · "+source+" · "+(Home.light(home.prefs)?"日间":"夜间");
    }

    void resetMap(){
        mapUntil=0;
        positionUntil=0;
        cachedUntil=0;
        north=east=0;
    }

    void frame(int key,Bundle extras){
        if(!automatic())return;
        long now=SystemClock.elapsedRealtime();
        if(key==10019){
            int state=extras.getInt("EXTRA_STATE",-1);
            if(state!=37 && state!=38)return;
            boolean same=state==mapState && now<mapUntil;
            mapState=state;
            mapUntil=now+HOUR;
            if(same)return;
        }else if(key==10001){
            int type=extras.getInt("TYPE",-1);
            if(type!=0 && type!=2)return; // Simulated trips must not change the cabin theme.
            double lat=extras.getDouble("CAR_LATITUDE",Double.NaN);
            double lon=extras.getDouble("CAR_LONGITUDE",Double.NaN);
            if(!(Math.abs(lat)<=90 && Math.abs(lon)<=180) || (lat==0 && lon==0))return;
            // Retain only a coarse cell in RAM. The existing minute tick updates solar time.
            boolean first=positionUntil<=now;
            north=Math.rint(lat*10)/10;
            east=Math.rint(lon*10)/10;
            positionUntil=now+6*HOUR;
            if(!first || now<mapUntil)return;
        }else return;
        home.refreshTheme();
    }

    boolean update(){
        if(!automatic())return false;
        long now=SystemClock.elapsedRealtime();
        String old=source;
        boolean light;
        if(now<mapUntil){
            source="跟随高德";
            light=mapState==37;
        }else if(now<positionUntil){
            source="当地日出日落";
            light=Sunlight.day(System.currentTimeMillis(),north,east);
        }else if(now<cachedUntil){
            source="等待高德";
            light=Home.light(home.prefs);
        }else{
            int night=home.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            source="跟随系统，等待高德";
            light=night==Configuration.UI_MODE_NIGHT_NO;
        }
        // Keep the resolved palette accessible to the embedded music activity.
        // Never persist coordinates, destinations or the route.
        if(!home.prefs.contains("auto_day") || light!=Home.light(home.prefs))
            home.prefs.edit().putBoolean("auto_day",light).apply();
        return !source.equals(old);
    }
}
