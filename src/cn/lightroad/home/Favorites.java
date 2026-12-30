package cn.lightroad.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Reads the car edition's provider once, on demand. No location broadcasts or disk cache. */
final class Favorites {
    private static final String AUTHORITY=AmapLink.DEFAULT_PACKAGE+".provider.search";
    private static final Uri URI=Uri.parse("content://"+AUTHORITY+"/get_fav_poi");
    private static final int LIMIT=100;
    // The provider has a single callback slot. API 14 cannot cancel a pending Binder query.
    private static final AtomicBoolean busy=new AtomicBoolean();
    private final Home home;
    private Query current;
    private long nextNavigation;
    private final Runnable timeout=()->finish(Collections.emptyList(),"高德收藏读取超时，请稍后重试");

    static final class Place {
        final String name,address;
        private final String id;
        private final double lon,lat,entryLon,entryLat;
        private final int type;

        private Place(Cursor row) {
            name=text(row,0,80);
            address=text(row,1,160);
            lon=row.getDouble(2);
            lat=row.getDouble(3);
            id=text(row,4,128);
            entryLon=row.getDouble(5);
            entryLat=row.getDouble(6);
            type=row.getInt(7);
        }

        boolean background() { return type==1 || type==2; }
    }

    Favorites(Home home) { this.home=home; }

    void load() {
        if(!home.resumed || current!=null)return;
        if(!busy.compareAndSet(false,true)) {
            home.favoriteResult(Collections.emptyList(),"高德仍在处理上次查询，请稍后重试");
            return;
        }
        current=new Query(this);
        home.ui.postDelayed(timeout,8000);
        new Thread(current,"LightRoad-Favorites").start();
    }

    void cancel() {
        home.ui.removeCallbacks(timeout);
        if(current!=null)current.owner=null;
        current=null;
    }

    private void finish(List<Place> places,String error) {
        if(current==null)return;
        cancel();
        if(home.resumed)home.favoriteResult(places,error);
    }

    private static final class Query implements Runnable {
        private final Context app;
        private final Handler ui;
        private volatile Favorites owner;

        Query(Favorites owner) {
            this.owner=owner;
            app=owner.home.getApplicationContext();
            ui=owner.home.ui;
        }

        public void run() {
            List<Place> places=new ArrayList<>();
            String error;
            try {
                error=read(places);
            } catch(RuntimeException unavailable) {
                error="无法读取高德收藏，请在高德中查看";
            } finally {
                busy.set(false);
            }
            if(owner==null)return;
            String message=error;
            ui.post(()->{
                if(owner!=null)owner.finish(message==null?places:Collections.emptyList(),message);
            });
        }

        private String read(List<Place> places) {
            ProviderInfo info=app.getPackageManager().resolveContentProvider(AUTHORITY,0);
            if(info==null || !AmapLink.DEFAULT_PACKAGE.equals(info.packageName) || !info.exported)
                return "此版本高德不支持桌面读取收藏";
            if(owner==null)return null;
            // ThirdPartSearchProvider returns a MatrixCursor in exactly this projection order.
            String[] fields={"name","address","longitude","latitude","poiid",
                    "navilongitude","navilatitude","poitype"};
            Cursor rows=app.getContentResolver().query(URI,fields,null,null,null);
            if(rows==null)return "高德未返回收藏，请先打开高德再试";
            try {
                for(int i=0;i<fields.length;i++) {
                    if(rows.getColumnIndex(fields[i])!=i)return "此版本高德的收藏格式不兼容";
                }
                int read=0;
                while(owner!=null && read<LIMIT*3 && places.size()<LIMIT && rows.moveToNext()) {
                    read++;
                    if(rows.isNull(2) || rows.isNull(3))continue;
                    Place p=new Place(rows);
                    if(!p.name.isEmpty() && valid(p.lon,p.lat))places.add(p);
                }
                return read>0 && places.isEmpty()?"未找到带有效名称和坐标的收藏地点":null;
            } finally {
                rows.close();
            }
        }
    }

    private static String text(Cursor row,int index,int limit) {
        String value=row.getString(index);
        if(value==null)return "";
        return value.substring(0,Math.min(value.length(),limit)).replace('\n',' ').replace('\r',' ').trim();
    }

    private static boolean valid(double lon,double lat) {
        return Math.abs(lon)<=180 && Math.abs(lat)<=90 && lon!=0 && lat!=0;
    }

    // Called only after confirmation. Ordinary favorites use the foreground direct-navigation action.
    void navigate(Place p) {
        if(p==null || !home.resumed || !AmapLink.DEFAULT_PACKAGE.equals(home.navigationPackage()))return;
        if(home.map.visible()!=null){home.toast("请先结束当前导航");return;}
        long now=SystemClock.elapsedRealtime();
        if(now<nextNavigation)return;
        nextNavigation=now+1500;
        if(p.background()) {
            home.map.navigateTo(p.type-1);
            return;
        }
        try {
            Intent request=new Intent("AUTONAVI_STANDARD_BROADCAST_RECV")
                    .setClassName(AmapLink.DEFAULT_PACKAGE,AmapLink.DEFAULT_PACKAGE+
                            ".adapter.internal.AmapAutoBroadcastReceiver")
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra("KEY_TYPE",10038).putExtra("POINAME",p.name)
                    .putExtra("LON",p.lon).putExtra("LAT",p.lat).putExtra("DEV",0);
            if(!p.id.isEmpty())request.putExtra("EXTRA_D_POI_ID",p.id);
            if(valid(p.entryLon,p.entryLat))
                request.putExtra("ENTRY_LON",p.entryLon).putExtra("ENTRY_LAT",p.entryLat);
            home.sendBroadcast(request);
            home.toast("已请求高德导航至收藏地点");
        } catch(RuntimeException unavailable) {
            home.toast("无法发送导航请求，请打开高德");
        }
    }
}
