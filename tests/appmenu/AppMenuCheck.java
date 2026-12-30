package cn.lightroad.home;

import android.app.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.os.*;
import android.view.*;
import android.widget.TextView;
import java.util.Collections;
import java.util.HashSet;
import java.util.concurrent.FutureTask;

/** Empty x86 AVD only. Neither uninstall nor disable is clicked by this test. */
public final class AppMenuCheck extends Instrumentation {
    private static final String FIXTURE="cn.lightroad.menufixture";
    private Home home;
    private Catalog catalog;
    private long down;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    private static void check(boolean ok,String message) {
        if(!ok)throw new AssertionError(message);
    }
    private void main(Runnable action) throws Exception {
        FutureTask<Void> call=new FutureTask<>(action,null);
        runOnMainSync(call);
        call.get();
    }
    private void settle() {
        SystemClock.sleep(310);
        waitForIdleSync();
    }
    private void event(int action,int x,int y) {
        long now=SystemClock.uptimeMillis();
        if(action==MotionEvent.ACTION_DOWN)down=now;
        MotionEvent e=MotionEvent.obtain(down,now,action,x,y,0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try { sendPointerSync(e); } finally { e.recycle(); }
    }
    private void cell(int action,int slot) {
        event(action,240+222*(slot%5),168+170*(slot/5));
    }
    private void hold(int slot) {
        cell(MotionEvent.ACTION_DOWN,slot);
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout()+200);
    }
    private void drag(int from,int to,boolean edge,boolean cancel) {
        hold(from);
        cell(MotionEvent.ACTION_MOVE,2);
        SystemClock.sleep(80);
        if(edge) {
            event(MotionEvent.ACTION_MOVE,1260,168);
            SystemClock.sleep(900);
        }
        cell(MotionEvent.ACTION_MOVE,to);
        SystemClock.sleep(100);
        cell(cancel?MotionEvent.ACTION_CANCEL:MotionEvent.ACTION_UP,to);
        settle();
    }
    private TextView find(View v,String label) {
        if(!v.isShown())return null;
        if(v instanceof TextView && ((TextView)v).getText().toString().contains(label))return (TextView)v;
        if(v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) {
                TextView child=find(group.getChildAt(i),label);
                if(child!=null)return child;
            }
        }
        return null;
    }
    private TextView item(String label) {
        return find(home.getWindow().getDecorView(),label);
    }
    private void menu(int slot) throws Exception {
        hold(slot);
        cell(MotionEvent.ACTION_UP,slot);
        settle();
        main(()->check(item("打开应用")!=null && item("隐藏应用")!=null,"missing menu at "+slot));
    }
    private void click(String label) throws Exception {
        main(()->{
            View v=item(label);
            while(v!=null && !v.isClickable() && v.getParent() instanceof View)v=(View)v.getParent();
            check(v!=null && v.isEnabled() && v.performClick(),"menu item "+label);
        });
        settle();
    }
    private void expect(int page,int index) throws Exception {
        main(()->{
            check(home.board.page==page && home.hasWindowFocus() && !home.pages.active(),"unexpected page "+page);
            check(item("打开应用")==null,"menu still open");
            check(FIXTURE.equals(catalog.grid().get(index).component.getPackageName()),"expected fixture at "+index);
        });
    }
    private Catalog.App app(String pkg) {
        for(Catalog.App a:catalog.grid())if(pkg.equals(a.component.getPackageName()))return a;
        throw new AssertionError("missing launcher entry "+pkg);
    }
    private void exercise() throws Exception {
        main(()->{
            check(home.board.getWidth()==1280 && home.board.getHeight()==672,"1280x672 required");
            catalog.resetOrder();
            catalog.setHidden(Collections.emptySet());
            check(catalog.grid().size()>15,"two pages required");
            catalog.move(app(FIXTURE),0);
            home.board.navigate(1);
        });
        settle();
        expect(1,0);
        menu(0);
        main(()->{
            for(String name:new String[]{"应用信息","卸载应用","停用应用","移动到指定位置"})
                check(item(name)!=null,"fixture missing "+name);
        });
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        settle();
        expect(1,0);
        for(int slot:new int[]{1,2}) {
            main(()->check(catalog.internal(catalog.grid().get(slot).component),"expected built-in"));
            menu(slot);
            main(()->check(item("卸载应用")==null && item("停用应用")==null,"unsafe built-in menu"));
            event(MotionEvent.ACTION_DOWN,1190,620);
            event(MotionEvent.ACTION_UP,1190,620);
            settle();
            expect(1,0);
        }
        main(()->{catalog.move(app("com.android.settings"),3);home.board.catalogChanged();});
        menu(3);
        main(()->check(item("卸载应用")==null,"uninstall on system app"));
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        settle();
        expect(1,0);
        drag(0,6,false,true);
        expect(1,0);
        drag(0,6,false,false);
        expect(1,6);
        menu(6);
        click("移动到指定位置");
        cell(MotionEvent.ACTION_DOWN,0);
        cell(MotionEvent.ACTION_UP,0);
        settle();
        expect(1,0);
        drag(0,0,true,false);
        main(()->catalog.reloadList());
        expect(2,15);
        menu(0);
        click("隐藏应用");
        main(()->{
            check(catalog.grid().size()+1==catalog.all().size(),"hide count");
            for(Catalog.App a:catalog.grid())check(!FIXTURE.equals(a.component.getPackageName()),"wrong item hidden");
            catalog.setHidden(Collections.emptySet());
            catalog.reloadList();
            home.board.catalogChanged();
            home.board.navigate(2);
        });
        settle();
        expect(2,15);
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        int code=Activity.RESULT_CANCELED;
        SharedPreferences.Editor restore=null;
        try {
            Context c=getTargetContext();
            check(("ranchu".equals(Build.HARDWARE)||"goldfish".equals(Build.HARDWARE))
                    && Build.CPU_ABI.startsWith("x86") && "cn.lightroad.home".equals(c.getPackageName())
                    && !c.getSharedPreferences("qq-session",0).contains("credential")
                    && !c.getSharedPreferences("native-session",0).contains("cookie")
                    && !c.getFileStreamPath("queue.json").exists() && !c.getFileStreamPath("queue-netease.json").exists(),
                    "requires empty x86 emulator");
            ApplicationInfo app=c.getPackageManager().getApplicationInfo(FIXTURE,0);
            check(app.enabled && (app.flags&ApplicationInfo.FLAG_SYSTEM)==0,"user fixture required");
            home=(Home)startActivitySync(new Intent(c,Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            catalog=home.catalog;
            restore=home.prefs.edit().putString("order",home.prefs.getString("order",null));
            if(home.prefs.contains("hidden"))restore.putStringSet("hidden",new HashSet<>(catalog.hidden()));
            else restore.remove("hidden");
            exercise();
            result.putString("test","PASS app menus, back, outside tap, module and system guards, cancel, drag, tap move, cross-page order and hide/restore");
            code=Activity.RESULT_OK;
        }catch(Throwable t) {
            result.putString("test",android.util.Log.getStackTraceString(t));
        }finally{
            if(restore!=null && !restore.commit()) {
                result.putString("test","Failed to restore app order and visibility");
                code=Activity.RESULT_CANCELED;
            }
            finish(code,result);
        }
    }
}
