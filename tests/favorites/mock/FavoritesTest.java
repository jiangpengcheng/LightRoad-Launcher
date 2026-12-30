package cn.lightroad.home;

import android.content.Context;
import android.database.Cursor;
import android.os.Handler;
import android.os.SystemClock;
import java.util.List;

final class Home extends Context {
    final Handler ui=new Handler();
    final AmapLink map=new AmapLink();
    boolean resumed=true;
    String target=AmapLink.DEFAULT_PACKAGE;
    int calls;
    String error;
    List<Favorites.Place> places;
    void toast(String s) {}
    String navigationPackage() { return target; }
    void favoriteResult(List<Favorites.Place> places,String error) {
        assert Thread.currentThread()==main;
        calls++;
        this.places=places;
        this.error=error;
    }
}

final class AmapLink {
    static final String DEFAULT_PACKAGE="com.autonavi.amapauto";
    int dest=-1;
    Object turn;
    Object visible() { return turn; }
    void navigateTo(int d) { dest=d; }
}

/** Runs the real Favorites.java with tiny in-memory substitutes for Android. */
public final class FavoritesTest {
    private final Home home=new Home();
    private final Favorites favorites=new Favorites(home);

    private static Object[] row(String name,Double lon,int type) {
        return new Object[]{name,"测试标签",lon,2.0,"test-id",1.5,2.5,type};
    }

    private void load(Cursor rows,boolean success,int expectedCount) throws Exception {
        int prior=home.calls;
        home.rows=rows;
        favorites.load();
        favorites.load();
        home.ui.dispatch();
        assert home.calls==prior+1;
        assert (home.error==null)==success;
        assert home.places.size()==expectedCount;
        assert rows==null || rows.closed;
        home.ui.idle();
    }

    private void validate() throws Exception {
        assert home.reads==0;
        home.resumed=false;
        favorites.load();
        home.ui.idle();
        home.resumed=true;
        home.info.packageName="test.other";
        load(null,false,0);
        home.info.packageName=AmapLink.DEFAULT_PACKAGE;
        home.info.exported=false;
        load(null,false,0);
        assert home.reads==0;
        home.info.exported=true;
        home.denied=true;
        load(null,false,0);
        home.denied=false;
        load(null,false,0);
        load(new Cursor(),true,0);
        Cursor wrongFormat=new Cursor(row("测试",1.0,0));
        wrongFormat.fields[2]="missing";
        load(wrongFormat,false,0);
        load(new Cursor(row("",1.0,0),row(" ",1.0,0),row("空值",null,0),
                row("无效",Double.NaN,0),row("超界",181.0,0),row("缺失",0.0,0)),false,0);
        Object[][] many=new Object[350][];
        for(int i=0;i<many.length;i++)many[i]=row("测试"+i,1.0,0);
        load(new Cursor(many),true,100);
        assert "测试99".equals(home.places.get(99).name);
        assert home.reads==6 && home.sends==0 && home.map.dest==-1;
    }

    private void navigation() throws Exception {
        Object[] plain=row("测试四",1.0,0);
        plain[4]=null;
        plain[5]=0;
        load(new Cursor(row("  测试\n一 ",1.0,0),row("测试二",1.1,1),row("测试三",1.2,2),
                row("跳过",Double.POSITIVE_INFINITY,0),plain),true,4);
        Favorites.Place p=home.places.get(0);
        assert !p.background() && home.places.get(1).background();
        assert p.name.equals("测试 一") && p.address.equals("测试标签");
        home.target="test.other";
        favorites.navigate(p);
        home.target=AmapLink.DEFAULT_PACKAGE;
        home.map.turn=new Object();
        favorites.navigate(p);
        home.map.turn=null;
        assert home.sends==0;
        favorites.navigate(p);
        assert home.sends==1;
        assert home.sent.action.equals("AUTONAVI_STANDARD_BROADCAST_RECV");
        assert home.sent.target.equals(AmapLink.DEFAULT_PACKAGE);
        assert home.sent.receiver.equals("com.autonavi.amapauto.adapter.internal.AmapAutoBroadcastReceiver");
        assert home.sent.data.get("KEY_TYPE").equals(10038);
        assert home.sent.data.get("LON").equals(1.0) && home.sent.data.get("LAT").equals(2.0);
        assert home.sent.data.get("ENTRY_LON").equals(1.5) && home.sent.data.get("ENTRY_LAT").equals(2.5);
        assert home.sent.data.get("EXTRA_D_POI_ID").equals("test-id");
        assert home.sent.data.get("DEV").equals(0) && !home.sent.data.containsValue(p.address);
        favorites.navigate(home.places.get(1));
        assert home.map.dest==-1;
        SystemClock.now+=1600;
        favorites.navigate(home.places.get(1));
        assert home.map.dest==0;
        SystemClock.now+=1600;
        favorites.navigate(home.places.get(2));
        assert home.map.dest==1 && home.sends==1;
        SystemClock.now+=1600;
        favorites.navigate(home.places.get(3));
        assert home.sends==2;
        assert !home.sent.data.containsKey("ENTRY_LAT") && !home.sent.data.containsKey("ENTRY_LON");
        assert !home.sent.data.containsKey("EXTRA_D_POI_ID");
    }

    private void delayed(boolean expire) throws Exception {
        int prior=home.calls,reads=home.reads;
        home.rows=new Cursor(row("模拟延迟",1.0,0));
        home.blockNextRead();
        favorites.load();
        home.awaitRead();
        if(expire)home.ui.expire();else favorites.cancel();
        assert home.calls==prior+(expire?1:0);
        if(expire)assert home.error!=null && home.places.isEmpty();
        favorites.load();
        assert home.error!=null && home.calls==prior+(expire?2:1);
        home.finishRead();
        assert home.rows.closed && home.reads==reads+1;
        home.ui.idle();
        load(new Cursor(row("重试",1.0,0)),true,1);
    }

    public static void main(String[] args) throws Exception {
        if(!FavoritesTest.class.desiredAssertionStatus())throw new IllegalStateException("Run with -ea");
        FavoritesTest t=new FavoritesTest();
        t.validate();
        t.navigation();
        t.delayed(true);
        t.delayed(false);
        System.out.println("Favorites OK - provider, validation, navigation, timeout, cancellation, retry");
    }
}
