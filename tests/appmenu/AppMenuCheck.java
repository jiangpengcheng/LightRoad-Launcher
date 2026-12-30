package cn.lightroad.home;

import android.app.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashSet;
import java.util.concurrent.FutureTask;

/** Empty x86 AVD only. Never confirms a package change. */
public final class AppMenuCheck extends Instrumentation {
    private static final String FIXTURE="cn.lightroad.menufixture";
    private static final String SHOW_DISABLED=Catalog.SHOW_DISABLED;
    private Home home;
    private Catalog catalog;
    private long down;
    private boolean disabled;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        disabled=args!=null && "true".equals(args.getString("disabled"));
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
        for(Catalog.App a:catalog.grid())if(pkg.equals(a.pkg))return a;
        throw new AssertionError("missing launcher entry "+pkg);
    }
    private void exercise() throws Exception {
        main(()->{
            catalog.resetOrder();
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
    private void toggleDisabled() {
        event(MotionEvent.ACTION_DOWN,880,69);
        event(MotionEvent.ACTION_UP,880,69);
        settle();
    }
    private void expectEnabledOnly() {
        check(!home.prefs.getBoolean(SHOW_DISABLED,false),"disabled filter should be off");
        for(Catalog.App a:catalog.grid())
            check(!a.disabled() && !FIXTURE.equals(a.pkg),"disabled package visible with filter off");
    }
    private void checkDisabledIcon(int slot) {
        Bitmap icon=catalog.icon(app(FIXTURE));
        check(icon!=null,"missing disabled icon");
        for(int y=0;y<icon.getHeight();y+=4)for(int x=0;x<icon.getWidth();x+=4){
            int pixel=icon.getPixel(x,y);
            if(Color.alpha(pixel)<240)continue;
            check(Math.abs(Color.red(pixel)-Color.green(pixel))<=1
                    && Math.abs(Color.green(pixel)-Color.blue(pixel))<=1,"disabled icon has color");
        }
        // Sample the badge on the rendered grid, independent of the cached icon.
        Bitmap badge=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(badge);
        canvas.translate(16-(279+222*(slot%5)),16-(130+170*(slot/5)));
        home.board.draw(canvas);
        int center=badge.getPixel(16,16),top=badge.getPixel(16,8);
        check(Color.red(top)>200 && Color.green(top)<90 && Color.blue(top)<90,"missing red badge");
        check(center==Color.WHITE && badge.getPixel(21,16)==Color.WHITE,"missing white minus");
        badge.recycle();
    }
    private void exerciseDisabled() throws Exception {
        main(()->{
            expectEnabledOnly();
            home.board.navigate(1);
        });
        settle();
        toggleDisabled();
        int[] slot={-1};
        main(()->{
            check(home.prefs.getBoolean(SHOW_DISABLED,false),"filter not saved");
            for(Catalog.App a:catalog.all())
                check(!a.disabled() && !FIXTURE.equals(a.pkg),"disabled package in app picker");
            int first=catalog.all().size();
            check(home.board.page==first/15+1,"did not jump to first disabled package");
            HashSet<String> seen=new HashSet<>();
            for(int i=0;i<catalog.grid().size();i++) {
                Catalog.App a=catalog.grid().get(i);
                check(a.disabled()==(i>=first),"unexpected disabled section");
                if(a.disabled())check(seen.add(a.pkg),"duplicate disabled package "+a.pkg);
            }
            Catalog.App target=app(FIXTURE);
            check(target.disabled() && catalog.launch(target)==null,"disabled fixture launchable");
            check(new Catalog(home).grid().size()==catalog.grid().size(),"filter lost on catalog recreation");
            int index=catalog.grid().indexOf(target);
            catalog.move(target,0);
            catalog.move(catalog.grid().get(0),index);
            check(catalog.grid().get(index)==target,"disabled entry moved");
            slot[0]=index%15;
            home.board.navigate(index/15+1);
        });
        settle();
        main(()->checkDisabledIcon(slot[0]));
        for(boolean longPress:new boolean[]{true,false}) {
            if(longPress)hold(slot[0]);else cell(MotionEvent.ACTION_DOWN,slot[0]);
            cell(MotionEvent.ACTION_UP,slot[0]);
            settle();
            main(()->{
                check(item("恢复启用")!=null && item("应用信息")!=null,"missing restore menu");
                check(item("打开应用")==null && item("停用应用")==null && item("卸载应用")==null,
                        "unsafe disabled menu");
            });
            if(longPress) {
                sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                settle();
                main(()->check(item("恢复启用")==null,"restore menu still open"));
            }
        }
        click("恢复启用");
        Field field=Home.class.getDeclaredField("dialog");
        field.setAccessible(true);
        AlertDialog dialog=(AlertDialog)field.get(home);
        main(()->{
            check(dialog!=null && dialog.isShowing(),"missing restore confirmation");
            check(find(dialog.getWindow().getDecorView(),FIXTURE)!=null,"wrong restore target");
            check("确认恢复启用".contentEquals(dialog.getButton(DialogInterface.BUTTON_POSITIVE).getText()),
                    "wrong restore action");
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
        });
        settle();
        main(()->check(!dialog.isShowing() && app(FIXTURE).disabled(),"restore cancel failed"));
        check(!home.getPackageManager().getApplicationInfo(FIXTURE,PackageManager.GET_DISABLED_COMPONENTS).enabled,
                "cancel changed package state");
        toggleDisabled();
        main(this::expectEnabledOnly);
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
            ApplicationInfo app=c.getPackageManager().getApplicationInfo(FIXTURE,PackageManager.GET_DISABLED_COMPONENTS);
            check(app.enabled!=disabled && (app.flags&ApplicationInfo.FLAG_SYSTEM)==0,
                    disabled?"disabled user fixture required":"enabled user fixture required");
            SharedPreferences prefs=c.getSharedPreferences("road",0);
            restore=prefs.edit().putString("order",prefs.getString("order",null));
            if(prefs.contains(SHOW_DISABLED))restore.putBoolean(SHOW_DISABLED,prefs.getBoolean(SHOW_DISABLED,false));
            else restore.remove(SHOW_DISABLED);
            prefs.edit().remove(SHOW_DISABLED).apply();
            home=(Home)startActivitySync(new Intent(c,Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            catalog=home.catalog;
            if(home.prefs.contains("hidden"))restore.putStringSet("hidden",new HashSet<>(catalog.hidden()));
            else restore.remove("hidden");
            main(()->{
                check(home.board.getWidth()==1280 && home.board.getHeight()==672,"1280x672 required");
                catalog.setHidden(Collections.emptySet());
            });
            if(disabled) {
                exerciseDisabled();
                result.putString("test","PASS disabled toggle, persistence, grayscale, minus badge, order, picker, tap, hold and restore cancel");
            }else{
                exercise();
                result.putString("test","PASS app menus, back, outside tap, module and system guards, cancel, drag, tap move, cross-page order and hide/restore");
            }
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
