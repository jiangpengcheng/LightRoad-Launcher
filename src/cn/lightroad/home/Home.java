package cn.lightroad.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.*;
import android.widget.*;
import java.util.List;
import java.util.ArrayList;
import java.util.HashSet;

public final class Home extends Activity {
    SharedPreferences prefs;
    QuickPanel quick;
    Wallpaper wallpaper;
    private AlertDialog dialog;
    private AppMenu menu;
    final Handler ui=new Handler();
    private AudioManager audio;
    Dashboard board;
    ModuleHost pages;
    AmapLink map;
    MapOverlay mapOverlay;
    Daylight daylight;
    MusicLink music;
    LocalLyrics local;
    Favorites favorites;
    Catalog catalog;
    static final int SHORTCUT_COUNT=4;
    private static final String[] ROLES={"导航","音乐","电话"};
    final Catalog.App[] shortcuts=new Catalog.App[SHORTCUT_COUNT];
    private final String[] bindings=new String[SHORTCUT_COUNT];
    private Catalog.App nav, player;
    String musicTitle;
    boolean resumed;

    private final Runnable tick=new Runnable() {
        public void run() {
            refreshTheme();
            map.requestDaylight();
            ui.postDelayed(this,60000-System.currentTimeMillis()%60000);
        }
    };
    private final Runnable playerChanged=()->board.refreshPlayer();
    private final BroadcastReceiver packages=new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            catalog.forget();
            if(resumed) reconnect();
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences("road",MODE_PRIVATE);
        daylight=new Daylight(this);
        daylight.update();
        audio=(AudioManager)getSystemService(AUDIO_SERVICE);
        catalog=new Catalog(this);
        catalog.migrate();
        map=new AmapLink(this);
        mapOverlay=new MapOverlay(this);
        music=new MusicLink(this);
        local=new LocalLyrics(this);
        favorites=new Favorites(this);
        board=new Dashboard(this);
        quick=new QuickPanel(this,board);
        wallpaper=new Wallpaper(this);
        pages=new ModuleHost(this);
        FrameLayout root=new FrameLayout(this);
        // A second finger must not press a newly shown menu during a drag.
        root.setMotionEventSplittingEnabled(false);
        root.addView(board,new FrameLayout.LayoutParams(-1,-1));
        root.addView(pages,new FrameLayout.LayoutParams(-1,-1,Gravity.RIGHT));
        setContentView(root);
        route(getIntent());
        IntentFilter f=new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packages,f);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed=true;
        catalog.reloadList();
        reconnect();
        quick.resume();
        wallpaper.resume();
        pages.resume();
        tick.run();
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if(map==null)return;
        map.focusChanged(focus);
    }
    @Override protected void onPause() {
        resumed=false;
        board.cancelMove();
        pages.pause();
        board.settle();
        board.closeFavorites();
        map.pause();
        music.pause();
        quick.pause();
        ui.removeCallbacksAndMessages(null);
        super.onPause();
    }
    @Override protected void onStop() {
        pages.stop();
        wallpaper.release();
        catalog.forget();
        super.onStop();
    }
    @Override protected void onDestroy() {
        pages.destroy();
        wallpaper.release();
        local.forget();
        unregisterReceiver(packages);
        super.onDestroy();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==Wallpaper.PICK)wallpaper.picked(result==RESULT_OK && data!=null?data.getData():null);
        if(request==LocalLyrics.PICK)local.picked(result==RESULT_OK && data!=null?data.getData():null);
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if(level>=TRIM_MEMORY_UI_HIDDEN || level==TRIM_MEMORY_RUNNING_CRITICAL){
            catalog.forget();
            wallpaper.release();
        }
    }
    @Override public void finishFromChild(Activity child) {
        if(pages.owns(child))pages.close();
    }
    @Override public void onBackPressed() {
        if(pages.active()){pages.back();return;}
        if(board.cancelMove())return;
        if(board.page!=0)board.navigate(0);
        else if(board.closeFavorites())return;
        else if(board.expanded)board.toggleMap();
        else if(getIntent().hasCategory(Intent.CATEGORY_LAUNCHER))finish();
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        map.dismissInput();
        setIntent(intent);
        if(dialog!=null)dialog.dismiss();
        quick.dismiss();
        board.closeFavorites();
        board.cancelMove();
        if(!ModuleHost.MUSIC.equals(intent.getAction())){
            if(pages.active())pages.close();else board.navigate(0);
        }
        route(intent);
        map.request();
    }
    private void route(Intent intent) {
        if(ModuleHost.MUSIC.equals(intent.getAction()))board.post(()->{
            if(intent==getIntent() && !isFinishing())pages.show(Catalog.MUSIC);
        });
    }
    void toast(String text) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }

    private Intent defaultMusic() { return new Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.APP_MUSIC"); }
    String navigationPackage() { return nav==null?AmapLink.DEFAULT_PACKAGE:nav.component.getPackageName(); }

    private void reconnect() {
        nav=catalog.role("导航");
        player=catalog.role("音乐");
        musicTitle=player==null?"我的音乐":player.name;
        for(int i=0;i<SHORTCUT_COUNT;i++) {
            String fallback=i<ROLES.length?ROLES[i]:new ComponentName(this,Catalog.MANAGER).flattenToString();
            bindings[i]=prefs.getString("侧栏"+i,fallback);
            shortcuts[i]=catalog.binding(bindings[i]);
        }
        board.closeFavorites();
        board.catalogChanged();
        map.resume(navigationPackage());
        music.resume(player==null?"":player.component.getPackageName());
        board.refreshPlayer();
        pages.refresh();
    }

    private boolean launch(Intent intent) {
        if(intent==null)return false;
        try { startActivity(intent); return true; }
        catch(RuntimeException missing) { return false; }
    }
    void launchApp(Catalog.App app) {
        if(app!=null && catalog.internal(app.component)){
            pages.show(app.component.getClassName());
            return;
        }
        if(app==null || !launch(catalog.launch(app)))toast("无法启动该应用，请检查是否已停用");
    }
    void openRole(boolean navigation) {
        Catalog.App app=navigation?nav:player;
        if(app!=null)launchApp(app);
        else if(navigation || !launch(defaultMusic()))pick(navigation?"导航":"音乐",-1);
    }
    void destination(int place) {
        if(!map.installed || !AmapLink.DEFAULT_PACKAGE.equals(navigationPackage())) {
            if(nav!=null)toast("常用地点需要高德车机版，已转到所选导航应用");
            openRole(true);
        }else if(place==2)board.openFavorites();
        else map.navigateTo(place);
    }
    void favoriteResult(List<Favorites.Place> places,String error) {
        board.favoriteResult(places,error);
    }
    void confirmFavorite(Favorites.Place p) {
        if(p.background()){
            board.closeFavorites();
            favorites.navigate(p);
            return;
        }
        dialog=new AlertDialog.Builder(this).setTitle("导航到「"+p.name+"」")
            .setMessage((p.address.isEmpty()?"":p.address+"\n\n")+"开始导航时，高德可能切到前台。按 HOME 可返回轻途。")
            .setNegativeButton("取消",null).setPositiveButton("开始导航",(d,i)->{
                if(board.closeFavorites())favorites.navigate(p);
            }).show();
    }
    void shortcut(int i) {
        if(shortcuts[i]!=null)launchApp(shortcuts[i]);
        else if("导航".equals(bindings[i]))openRole(true);
        else if("音乐".equals(bindings[i]))openRole(false);
        else if(!"电话".equals(bindings[i]) || !launch(new Intent(Intent.ACTION_DIAL)))dockSettings();
    }

    private String label(Catalog.App a,String fallback) { return a==null?fallback:a.name; }
    public static boolean light(SharedPreferences prefs) {
        int mode=prefs.getInt("theme",0);
        return mode==2?prefs.getBoolean("auto_day",false):mode==1;
    }
    void refreshTheme(){
        boolean previous=board.isLight();
        boolean changed=daylight.update();
        board.refreshClock();
        if(previous!=board.isLight() || changed)pages.refresh();
    }
    void controls(){
        map.hide();
        quick.show(light(prefs),map::request);
    }
    void settings(){
        if(Catalog.MUSIC.equals(pages.page()))pages.musicSettings();
        else pages.show(ModuleHost.SETTINGS);
    }
    void visibility(){
        List<Catalog.App> all=catalog.all();
        HashSet<String> hidden=new HashSet<>(catalog.hidden());
        String[] rows=new String[all.size()];
        boolean[] flags=new boolean[rows.length];
        for(int i=0;i<rows.length;i++){
            Catalog.App a=all.get(i);
            rows[i]=a.name+(catalog.internal(a.component)?" · 内置":"");
            flags[i]=hidden.contains(a.component.flattenToString());
        }
        dialog=new AlertDialog.Builder(this).setTitle("勾选要隐藏的应用 · 仅影响应用页")
            .setMultiChoiceItems(rows,flags,(d,i,checked)->{
                String key=all.get(i).component.flattenToString();
                if(checked)hidden.add(key);else hidden.remove(key);
            }).setPositiveButton("保存",(d,i)->{catalog.setHidden(hidden);board.catalogChanged();})
            .setNeutralButton("全部显示",(d,i)->{hidden.clear();catalog.setHidden(hidden);board.catalogChanged();})
            .setNegativeButton("取消",null).show();
    }
    void organize(Catalog.App app,float x,float y){
        dismissMenu();
        menu=new AppMenu(this,app,x,y);
        ((ViewGroup)board.getParent()).addView(menu,-1,-1);
    }
    boolean dismissMenu(){
        if(menu==null)return false;
        ((ViewGroup)board.getParent()).removeView(menu);
        menu=null;
        return true;
    }
    void changeEnabled(Catalog.App app,cn.lightroad.manager.PackageActions actions){
        dialog=actions.confirmChange(()->{
            // Some head units delay PACKAGE_CHANGED. Skip a second refresh if it already ran.
            if(resumed && catalog.grid().contains(app)){
                catalog.forget();
                reconnect();
            }
        });
    }
    void hide(Catalog.App app){
        HashSet<String> items=new HashSet<>(catalog.hidden());
        items.add(app.component.flattenToString());
        catalog.setHidden(items);
        board.catalogChanged();
        toast("已隐藏，可在应用页右上角恢复");
    }
    void bridgeHelp() {
        if(music.internal){pages.musicSettings();return;}
        dialog=new AlertDialog.Builder(this).setTitle("外部播放器 · 歌词")
            .setMessage("在音乐页选择歌曲，用左栏小房子回首页。带时间信息的歌词会自动显示，暂停时保留当前两行。无需开启浮窗或通知使用权。\n\n内置版与独立版分别保存登录信息和播放队列。")
            .setPositiveButton("打开播放器",(d,i)->openRole(false)).setNegativeButton("返回",null).show();
    }
    void guide() {
        dialog=new AlertDialog.Builder(this).setTitle("桌面与地图")
            .setMessage("请停车操作。在右侧卡片左滑进入应用页，左右滑动翻页，点击左栏的小房子返回首页。音乐、管家和设置页面都可以向右滑动回首页。长按左栏任一应用图标，可设置四个常用应用。点左上角或从右侧顶部下滑，调节连接、音量和亮度。长按应用页图标，松手可管理应用，继续拖动可排序，在左右边缘停留可翻页。\n\n先打开支持浮窗的改版高德，等地图加载后按 HOME 返回。点地图左下角的悬浮按钮展开或还原地图，也可长按首页左下角的四宫格。地图上的拖动留给高德。\n\n当前导航  "+navigationPackage())
            .setPositiveButton("知道了",null).show();
    }
    void dockSettings() {
        String[] rows=new String[SHORTCUT_COUNT];
        for(int j=0;j<rows.length;j++) {
            String b=bindings[j];
            boolean follow="导航".equals(b)||"音乐".equals(b)||"电话".equals(b);
            rows[j]="位置 "+(j+1)+"　 ·　"+label(shortcuts[j],follow?b:"应用不可用")+(follow?"    〔跟随"+b+"〕":"");
        }
        dialog=new AlertDialog.Builder(this).setTitle("左侧快捷应用　从上到下")
                .setItems(rows,(d,i)->pick("侧栏"+i,i))
                .setNeutralButton("恢复默认",(d,i)->{
                    SharedPreferences.Editor edit=prefs.edit();
                    for(int j=0;j<SHORTCUT_COUNT;j++)edit.remove("侧栏"+j);
                    edit.apply();
                    reconnect();
                }).setNegativeButton("返回",null).show();
    }

    void pick(String slot,int position) {
        List<Catalog.App> choices=new ArrayList<>();
        for(Catalog.App a:catalog.all()){
            if(catalog.internal(a.component) && position<0 &&
                    (!"音乐".equals(slot)||!Catalog.MUSIC.equals(a.component.getClassName())))continue;
            choices.add(a);
        }
        int offset=position<0?0:ROLES.length;
        String[] names=new String[choices.size()+offset];
        for(int i=0;i<offset;i++)names[i]="跟随"+ROLES[i]+"应用";
        for(int i=0;i<choices.size();i++) {
            Catalog.App a=choices.get(i);
            boolean same=(i>0 && a.name.equals(choices.get(i-1).name))
                    ||(i+1<choices.size() && a.name.equals(choices.get(i+1).name));
            names[i+offset]=catalog.internal(a.component)?a.name+" · 内置":
                same?a.name+" · "+a.component.getPackageName():a.name;
        }
        ArrayAdapter<String> adapter=new ArrayAdapter<String>(this,android.R.layout.select_dialog_item,names){
            @Override public View getView(int index, View old, ViewGroup parent) {
                TextView t=(TextView)super.getView(index,old,parent);
                Bitmap icon=index<offset?null:catalog.icon(choices.get(index-offset));
                android.graphics.drawable.Drawable d=null;
                if(icon!=null) {
                    d=new android.graphics.drawable.BitmapDrawable(getResources(),icon);
                    int side=(int)(getResources().getDisplayMetrics().density*36);
                    d.setBounds(0,0,side,side);
                }
                t.setCompoundDrawables(d,null,null,null); t.setCompoundDrawablePadding(18);
                return t;
            }
        };
        String title=position>=0?"侧栏位置 "+(position+1):"导航".equals(slot)?"导航应用 · 地图需支持高德浮窗协议":"音乐播放器";
        AlertDialog.Builder picker=new AlertDialog.Builder(this).setTitle(title)
            .setAdapter(adapter,(d,i)->{
                String value=i<offset?ROLES[i]:choices.get(i-offset).component.flattenToString();
                prefs.edit().putString(slot,value).apply();
                reconnect();
                toast("已选择 "+names[i]);
                if(position>=0)dockSettings();
            }).setNegativeButton("返回",(d,i)->{ if(position>=0)dockSettings(); });
        if(position<0)picker.setNeutralButton("导航".equals(slot)?"恢复默认高德":"使用内置音乐",(d,i)->{
            prefs.edit().remove(slot).remove(slot+"名称").apply();
            reconnect();
        });
        dialog=picker.show();
    }

    boolean playing() { return music.playing!=null?music.playing:!music.internal && audio!=null && audio.isMusicActive(); }
    void media(int code) {
        try {
            if(!music.send(code)) {
                for(int action=0;action<=1;action++) {
                    KeyEvent event=new KeyEvent(action,code);
                    if(Build.VERSION.SDK_INT>=19)audio.dispatchMediaKeyEvent(event);
                    else sendOrderedBroadcast(new Intent(Intent.ACTION_MEDIA_BUTTON)
                            .putExtra(Intent.EXTRA_KEY_EVENT,event),null);
                }
            }
            ui.removeCallbacks(playerChanged);
            ui.postDelayed(playerChanged,350);
        } catch(RuntimeException unavailable) { toast("播放器不支持系统媒体按键"); }
    }
}
