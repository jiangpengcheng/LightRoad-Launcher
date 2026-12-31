package cn.lightroad.home;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import java.util.UUID;

/** AMap owns the overlay. Only an active, paired search may borrow window focus. */
final class AmapLink extends BroadcastReceiver {
    static final String DEFAULT_PACKAGE = "com.autonavi.amapauto";
    static final String CROP_PREF = "nav_crop";
    static final String THREE_PREF = "nav_three";
    private static final String SHOW = "com.autonavi.plus.showmap";
    private static final String CLOSE = "com.autonavi.plus.closemap";
    private static final String GUIDE = "AUTONAVI_STANDARD_BROADCAST_SEND";
    private static final String BEGIN = "cn.lightroad.home.MAP_IME_BEGIN";
    private static final String END = "cn.lightroad.home.MAP_IME_END";
    private static final long TTL = 10000;
    private static final long SIGNAL_TTL = 3000;
    private final Home home;
    private final Rect bounds = new Rect();
    private final Runnable show = () -> sendBounds(false);
    private final Runnable queryDaylight = this::requestDaylight;
    private long nextDaylightQuery;
    private boolean retryDaylight;
    private final Runnable expire = this::clear;
    private int destination=-1;
    private final Runnable unanswered=()->finishDestination(-1);
    private boolean registered, requested, sentGuide;
    private boolean paired, lendingFocus;
    private String imeToken;
    private final Runnable inputTimeout = this::checkInputFocus;
    private String target;
    private int expandedWidth, expandedHeight;
    private long validUntil;
    private Turn turn;
    private String road;
    private long signalEnd, signalUntil;
    private Signal signal;
    private final Runnable tickSignal = () -> {
        if (signal!=null) refreshSignal(signal.red);
    };
    boolean installed, denied;

    static final class Signal {
        final boolean red;
        final int seconds;

        Signal(boolean red,int seconds) {
            this.red=red;
            this.seconds=seconds;
        }
    }

    AmapLink(Home home) { this.home = home; }

    void resume(String pkg) {
        pause();
        resetDaylightQuery();
        target = pkg;
        denied = false;
        try {
            installed = home.getPackageManager().getApplicationInfo(pkg,0).enabled;
        } catch (PackageManager.NameNotFoundException absent) {
            installed = false;
        }
        if(!installed || !DEFAULT_PACKAGE.equals(pkg))home.daylight.resetMap();
        if (installed && home.resumed) {
            IntentFilter filter=new IntentFilter(GUIDE);
            paired=DEFAULT_PACKAGE.equals(pkg) && home.getPackageManager()
                    .checkSignatures(home.getPackageName(),pkg)==PackageManager.SIGNATURE_MATCH;
            if (paired) {
                filter.addAction(BEGIN);
                filter.addAction(END);
            }
            home.registerReceiver(this,filter);
            registered = true;
            request();
        }
        home.board.invalidate();
    }

    void pause() {
        hide();
        if (registered) {
            home.unregisterReceiver(this);
            registered = false;
        }
        clear();
    }

    void onExpandedSizeChanged(int width,int height) {
        expandedWidth=width;
        expandedHeight=height;
        request();
    }

    void request() {
        if (!home.resumed || !installed || lendingFocus || !home.hasWindowFocus() || home.board.page!=0) return;
        home.ui.removeCallbacks(show);
        // AMap's onActivityPaused and our focus callback cross processes.
        // One bounded retry handles that race without polling in the background.
        home.ui.post(show);
        home.ui.postDelayed(show,950);
    }

    private void sendBounds(boolean guideChange) {
        boolean guide=visible()!=null;
        // A guide update can only reposition an already requested compact map.
        // It must never reopen the overlay or schedule a second show request.
        if (guideChange && (!requested || denied || guide==sentGuide || !DEFAULT_PACKAGE.equals(target))) return;
        if (!home.resumed || lendingFocus || !home.hasWindowFocus() || !home.board.mapBounds(bounds)) return;
        boolean crop=DEFAULT_PACKAGE.equals(target) && !home.prefs.getBoolean(THREE_PREF,true)
                && home.prefs.getBoolean(CROP_PREF,true);
        if (guideChange && (!crop || bounds.right-bounds.left>=expandedWidth)) return;
        try {
            // Despite their names, w and h are absolute screen coordinates.
            Intent intent=new Intent(SHOW).setPackage(target)
                    .putExtra("x",bounds.left).putExtra("y",bounds.top)
                    .putExtra("w",bounds.right).putExtra("h",bounds.bottom);
            // The crop-enabled build keeps the same rendering size in both modes.
            // Older builds ignore these extras and use the original window bounds.
            if (DEFAULT_PACKAGE.equals(target)) {
                intent.putExtra("lr_crop",crop?1:0).putExtra("lr_guide",guide?1:0)
                        .putExtra("lr_width",expandedWidth).putExtra("lr_height",expandedHeight);
                if (paired) {
                    if (imeToken==null) imeToken=UUID.randomUUID().toString();
                    intent.putExtra("lr_ime_token",imeToken);
                }
            }
            home.mapOverlay.show(intent,bounds);
            sentGuide = guide;
            if(!requested && home.daylight.automatic()){
                // Give the overlay time to start. Never start a map just to ask for a theme.
                home.ui.removeCallbacks(queryDaylight);
                home.ui.postDelayed(queryDaylight,1600);
            }
            requested = true;
        } catch (SecurityException e) {
            home.ui.removeCallbacks(show);
            home.mapOverlay.hide();
            denied = true;
            home.board.invalidate();
        }
    }

    void hide() {
        home.mapOverlay.hide();
        home.ui.removeCallbacks(queryDaylight);
        clearInput();
        imeToken=null;
        cancelDestination();
        home.ui.removeCallbacks(show);
        if (!requested) return;
        requested = false;
        try { home.sendBroadcast(new Intent(CLOSE).setPackage(target)); }
        catch (SecurityException rejected) { home.toast("请在高德内关闭浮窗"); }
    }

    void dismissInput() {
        if (lendingFocus || (requested && !home.hasWindowFocus())) hide();
    }

    void focusChanged(boolean focused) {
        if (focused) {
            clearInput();
            // Re-showing an already visible map can restart its search input.
            if (!requested) request();
        } else if (lendingFocus && requested && home.resumed && home.board.page==0) {
            home.ui.removeCallbacks(inputTimeout);
        } else hide();
    }

    private void clearInput() {
        lendingFocus=false;
        home.ui.removeCallbacks(inputTimeout);
    }

    private void checkInputFocus() {
        // BEGIN without a handoff, or END without restoring our window.
        if (home.hasWindowFocus()) clearInput();
        else hide();
    }

    private void input(Intent intent) {
        if (!requested || denied || home.board.page!=0 || !paired || imeToken==null
                || !home.getPackageName().equals(intent.getPackage())) return;
        try {
            if (!imeToken.equals(intent.getStringExtra("token"))) return;
        } catch (RuntimeException malformed) { return; }
        if (BEGIN.equals(intent.getAction()) && isOrderedBroadcast()) {
            if (!lendingFocus && !home.hasWindowFocus()) return;
            lendingFocus=true;
            home.ui.removeCallbacks(show);
            home.ui.removeCallbacks(inputTimeout);
            if (home.hasWindowFocus()) home.ui.postDelayed(inputTimeout,2500);
            setResultCode(Activity.RESULT_OK);
        } else if (END.equals(intent.getAction()) && lendingFocus) {
            clearInput();
            // END and the window manager callback can arrive in either order.
            if (!home.hasWindowFocus()) home.ui.postDelayed(inputTimeout,1000);
        }
    }

    Turn visible() {
        return SystemClock.elapsedRealtime() < validUntil ? turn : null;
    }

    String cruiseRoad() {
        return road != null && SystemClock.elapsedRealtime() < validUntil
                && home.prefs.getBoolean("nav_road",true) ? road : null;
    }

    Signal signal() {
        return signal != null && SystemClock.elapsedRealtime() < signalUntil
                && visible() != null && home.prefs.getBoolean("nav_countdown",false) ? signal : null;
    }

    // Only a direct tap on a live AMap card can send a stop request. A broadcast
    // from the map cannot dispatch this command, or clear the card preemptively.
    void endNavigation() {
        if (!registered || !home.resumed || visible()==null) return;
        if (!DEFAULT_PACKAGE.equals(target)) {
            home.toast("请在当前导航应用中结束导航");
            return;
        }
        try {
            home.sendBroadcast(command(10010));
            home.toast("已请求高德结束导航");
        } catch (RuntimeException unavailable) {
            home.toast("请在高德中结束导航");
        }
    }

    private Intent command(int type) {
        return new Intent("AUTONAVI_STANDARD_BROADCAST_RECV")
                .setClassName(target,DEFAULT_PACKAGE+".adapter.internal.AmapAutoBroadcastReceiver")
                .putExtra("KEY_TYPE",type);
    }

    // The activity may have missed a change in the foreground map while paused.
    void resetDaylightQuery(){
        nextDaylightQuery=0;
        retryDaylight=true;
    }

    void requestDaylight(){
        if(!requested || !registered || !home.resumed || !DEFAULT_PACKAGE.equals(target)
                || !home.daylight.automatic())return;
        long now=SystemClock.elapsedRealtime();
        if(now<nextDaylightQuery)return;
        // One early retry if the engine was still starting. Otherwise rely on
        // change notifications with an occasional refresh on the home clock.
        nextDaylightQuery=now+(retryDaylight?10000L:30*60000L);
        retryDaylight=false;
        // 13030 is a read request. 10048 would change AMap's own settings.
        try{home.sendBroadcast(command(13030).addFlags(Intent.FLAG_EXCLUDE_STOPPED_PACKAGES));}
        catch(RuntimeException unavailable){ /* Continue using guide frames or the system theme. */ }
    }

    // The car edition already owns the addresses. Only send a home/company enum.
    void navigateTo(int place) {
        if(!registered || !DEFAULT_PACKAGE.equals(target) || visible()!=null)return;
        if(destination>=0){home.toast("正在等待高德响应");return;}
        destination=place;
        try {
            Intent request=command(10040)
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra("DEST",place).putExtra("IS_START_NAVI",2);
            home.sendBroadcast(request);
            home.ui.postDelayed(unanswered,6000);
            home.toast(place==0?"已请求高德导航回家":"已请求高德导航去公司");
        } catch(RuntimeException unavailable) {
            cancelDestination();
            home.toast("无法发送导航请求，请打开高德");
        }
    }

    private void cancelDestination() {
        destination=-1;
        home.ui.removeCallbacks(unanswered);
    }

    private void finishDestination(int code) {
        if(destination<0)return;
        cancelDestination();
        switch(code) {
            case 0:break; // Acknowledged, but wait for a guide frame to draw a turn.
            case 1:home.toast("请先在高德地图中设置家");break;
            case 2:home.toast("请先在高德地图中设置公司");break;
            case 3:home.toast("请在高德中确认当前位置");break;
            case 4:home.toast("请在高德中确认目的地");break;
            case 5:home.toast("起点和终点相同");break;
            case -1:home.toast("未收到导航结果，请打开高德确认");break;
            default:home.toast("高德未能规划路线，请打开高德查看");
        }
    }

    private void renew() {
        validUntil = SystemClock.elapsedRealtime() + TTL;
        home.ui.removeCallbacks(expire);
        home.ui.postDelayed(expire,TTL);
    }

    private void cruise(Bundle data) {
        if (!home.prefs.getBoolean("nav_road",true)) { clear(); return; }
        String next=Turn.clean(data.getString("CUR_ROAD_NAME"));
        if (next.isEmpty()) { clear(); return; }
        boolean changed=!next.equals(cruiseRoad());
        resetSignal();
        turn=null;
        road=next;
        renew();
        sendBounds(true);
        if (changed) home.board.redrawTop();
    }

    // This AMap build uses redLightCountDownSeconds for the current phase,
    // including status 4 (green). greenLightLastSecond can be a fixed threshold.
    private void readSignal(Bundle data) {
        if (visible()==null || !home.prefs.getBoolean("nav_countdown",false)) return;
        int color=data.getInt("trafficLightStatus",-1);
        int seconds=data.getInt("redLightCountDownSeconds",-1);
        if ((color!=1 && color!=4) || seconds<=0 || seconds>300) {
            if (signal!=null) { resetSignal(); home.board.redrawTop(); }
            return;
        }
        long now=SystemClock.elapsedRealtime();
        signalEnd=now+seconds*1000L;
        signalUntil=Math.min(signalEnd,now+SIGNAL_TTL);
        home.ui.removeCallbacks(tickSignal);
        refreshSignal(color==1);
    }

    private void refreshSignal(boolean red) {
        long now=SystemClock.elapsedRealtime();
        if (now>=signalUntil || visible()==null || !home.prefs.getBoolean("nav_countdown",false)) {
            resetSignal();
            home.board.redrawTop();
            return;
        }
        int seconds=(int)((signalEnd-now+999)/1000);
        if (signal==null || signal.red!=red || signal.seconds!=seconds) {
            signal=new Signal(red,seconds);
            home.board.redrawTop();
        }
        // Only tick while fresh. Never predict a change to a different colour.
        home.ui.postDelayed(tickSignal,Math.min(signalUntil,signalEnd-(seconds-1)*1000)-now);
    }

    private void resetSignal() {
        if (signal!=null) home.ui.removeCallbacks(tickSignal);
        signal=null;
        signalUntil=0;
    }

    private void clear() {
        home.ui.removeCallbacks(expire);
        validUntil=0;
        resetSignal();
        if (turn != null || road != null) {
            turn = null;
            road = null;
            sendBounds(true);
            home.board.redrawTop();
        }
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!registered || !home.resumed) return;
        if (!GUIDE.equals(intent.getAction())) {
            input(intent);
            return;
        }
        // Legacy broadcast senders cannot be authenticated. Only update display state.
        try {
            Bundle data = intent.getExtras();
            if (data == null) return;
            int key=data.getInt("KEY_TYPE",-1);
            if(DEFAULT_PACKAGE.equals(target) && (key==10019 || key==10001))
                home.daylight.frame(key,data);
            switch (key) {
                case 60073:
                    readSignal(data);
                    break;
                case 60074:
                    finishDestination(data.getInt("EXTRA_RESPONSE_CODE",6));
                    break;
                case 10019:
                    switch (data.getInt("EXTRA_STATE",-1)) {
                        case 37: case 38:
                            nextDaylightQuery=SystemClock.elapsedRealtime()+30*60000L;
                            break;
                        case 8: case 10:cancelDestination();clear();break;
                        case 2: case 9: case 12: case 24: case 39:
                            clear();
                    }
                    break;
                case 10001:
                    int type = data.getInt("TYPE",-1);
                    if (type==2) { cruise(data); return; }
                    if (type != 0 && type != 1) { clear(); return; }
                    int segment = data.getInt("SEG_REMAIN_DIS",-1);
                    if (segment < 0) { clear(); return; }
                    cancelDestination();
                    Turn next = new Turn(type == 1,data.getInt("NEW_ICON",-1),
                            data.getInt("ICON",-1),segment,data.getString("NEXT_ROAD_NAME"),
                            data.getString("CUR_ROAD_NAME"),data.getInt("ROUTE_REMAIN_DIS",-1),
                            data.getInt("ROUTE_ALL_DIS",-1),data.getInt("ROUTE_REMAIN_TIME",-1),
                            data.getString("SEG_REMAIN_DIS_AUTO"),data.getString("ROUTE_REMAIN_DIS_AUTO"),
                            data.getString("ROUTE_REMAIN_TIME_AUTO"),data.getString("ETA_TEXT"),
                            data.getString("endPOIName"),data.getInt("NEXT_NEXT_TURN_ICON",-1),
                            data.getInt("NEXT_SEG_REMAIN_DIS",-1),data.getString("NEXT_NEXT_ROAD_NAME"));
                    Turn previous=visible();
                    if (previous==null || previous.simulated!=next.simulated) resetSignal();
                    road=null;
                    renew();
                    if (!next.matches(previous)) {
                        turn = next;
                        sendBounds(true);
                        home.board.redrawTop();
                    }
                    break;
            }
        } catch (RuntimeException malformed) {
            clear();
        }
    }
}
