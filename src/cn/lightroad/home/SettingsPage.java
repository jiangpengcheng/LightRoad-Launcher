package cn.lightroad.home;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import io.github.yuntumusic.qq.MusicAccount;

/** In-place settings. Only the selected section has views. No playback service binding. */
final class SettingsPage extends LinearLayout implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final int DESKTOP=0, MAP=1, MUSIC=2, SYSTEM=3, QUICK=4;
    private static final String[] SECTIONS={"桌面与应用","导航","音乐","系统与帮助","快捷控制"};
    private static final String[] THEMES={"夜间","日间","自动"};
    private static final String[] SOURCES={MusicAccount.NETEASE,MusicAccount.QQ,MusicAccount.BLUETOOTH};
    private static final String[] QUALITIES={"standard","higher","exhigh","lossless"};
    private static final int[] COUNTS={10,20,30,50};
    private final Home home;
    private final SharedPreferences prefs,player;
    private final float unit;
    private final ScrollView scroll;
    private final LinearLayout body,menu;
    private LinearLayout group,sourceStrip;
    private int section,ink,soft,surface,well,accent,divider,pressed;
    private boolean day;
    private TextView account;
    private static final int BLUE=0xff3476ef;

    SettingsPage(Home host) {
        super(host);
        home=host;
        prefs=host.prefs;
        player=home.getSharedPreferences("yuntu_settings",0);
        Point screen=new Point();
        host.getWindowManager().getDefaultDisplay().getSize(screen);
        unit=Math.min(screen.x/1200f,screen.y/640f);
        setOrientation(HORIZONTAL);
        setClickable(true);
        setPadding(0,px(20),px(20),px(20));
        menu=column();
        menu.setPadding(px(14),px(12),px(14),px(16));
        addView(menu,px(236),-1);
        scroll=new ScrollView(home);
        scroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setFadingEdgeLength(0);
        body=column();
        scroll.addView(body,-1,-2);
        LayoutParams content=new LayoutParams(0,-1,1);
        content.leftMargin=px(20);
        addView(scroll,content);
        refresh();
    }

    void selectMusic(){select(MUSIC);}

    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        player.registerOnSharedPreferenceChangeListener(this);
    }
    @Override protected void onDetachedFromWindow(){
        player.unregisterOnSharedPreferenceChangeListener(this);
        super.onDetachedFromWindow();
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences settings,String key){
        // The source and account must reflect the same confirmed service state.
        if(sourceStrip!=null && "playbackSource".equals(key))refresh();
    }

    private int sourceIndex(){
        String source=MusicAccount.source(home);
        for(int i=0;i<SOURCES.length;i++)if(SOURCES[i].equals(source))return i;
        return 1;
    }

    private void select(int index){
        if(index==QUICK){home.controls();return;}
        if(section==index)return;
        section=index;
        scroll.scrollTo(0,0);
        refresh();
    }

    void refresh(){
        day=Home.light(prefs);
        ink=day?0xff132745:0xfff5f9ff;
        soft=day?0xff536e90:0xffacc0db;
        surface=day?0xfffafcff:0xff17283f;
        well=day?0xffe6eef9:0xff243954;
        accent=day?0xff175bc6:0xff8ebfff;
        divider=day?0xffdbe7f6:0xff29405b;
        pressed=day?0xffd3e5fb:0xff2b476b;
        setBackgroundColor(day?0xffe8eff9:0xff0b1322);
        menu.removeAllViews();
        body.removeAllViews();
        account=null;
        sourceStrip=null;
        GradientDrawable side=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                day?new int[]{0xfff7fcff,0xffd3e5fc}:new int[]{0xff213e65,0xff12243b});
        side.setCornerRadius(px(24));
        menu.setBackground(side);
        TextView heading=text("设置",32,ink);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setPadding(px(18),0,0,0);
        menu.addView(heading,-1,px(92));
        for(int i=0;i<SECTIONS.length;i++){
            if(i==QUICK)menu.addView(new View(home),new LayoutParams(-1,0,1));
            boolean current=section==i;
            int color=current?Color.WHITE:ink;
            LinearLayout tab=row();
            tab.setSelected(current);
            tab.setContentDescription(SECTIONS[i]);
            tab.addView(new Symbol(i,current?Color.WHITE:accent),px(64),-1);
            tab.addView(text(SECTIONS[i],i==QUICK?20:22,color),new LayoutParams(0,-1,1));
            final int which=i;
            clickable(tab,current?BLUE:i==QUICK?well:Color.TRANSPARENT,()->select(which));
            LayoutParams lp=new LayoutParams(-1,px(i==QUICK?64:78));
            lp.topMargin=px(8);
            menu.addView(tab,lp);
        }
        switch(section){
            case DESKTOP:desktop();break;
            case MAP:navigation();break;
            case MUSIC:music();break;
            case SYSTEM:system();break;
        }
    }

    private void desktop(){
        heading("桌面主题",home.daylight.description());
        LinearLayout choices=row();
        body.addView(choices,-1,px(174));
        for(int i=0;i<THEMES.length;i++){
            LayoutParams lp=new LayoutParams(0,-1,1);
            if(i>0)lp.leftMargin=px(14);
            choices.addView(new Preview(i),lp);
        }
        start("布局与外观");
        link("静态壁纸","选择或移除图片",96,home.wallpaper::choose);
        LinearLayout rail=entry("左侧快捷应用","可设置 "+Home.SHORTCUT_COUNT+" 个常用应用",96);
        for(Catalog.App app:home.shortcuts)icon(rail,app);
        arrow(rail,home::dockSettings);
        link("应用页","隐藏与恢复",96,home::visibility);
    }

    private boolean supportsMapCrop(){
        if(!AmapLink.DEFAULT_PACKAGE.equals(home.navigationPackage()))return false;
        try(java.io.InputStream marker=home.getPackageManager().getResourcesForApplication(
                AmapLink.DEFAULT_PACKAGE).getAssets().open("lightroad-crop-v1")){
            return true;
        }catch(PackageManager.NameNotFoundException | java.io.IOException | RuntimeException unavailable){
            return false;
        }
    }

    private void navigation(){
        boolean three=prefs.getBoolean(AmapLink.THREE_PREF,true);
        start("首页布局");
        choices("非全屏地图",null,new String[]{"竖屏三栏","横屏双栏"},three?0:1,i->{
            if((i==0)==three)return;
            prefs.edit().putBoolean(AmapLink.THREE_PREF,i==0).apply();
            home.board.layoutCards();
            refresh();
        });
        start("地图应用");
        application("导航",100);
        link("高德浮窗","重新连接",100,()->{
            if(!AmapLink.DEFAULT_PACKAGE.equals(home.navigationPackage())){
                home.toast("请先选择支持浮窗的高德车机版");return;
            }
            home.map.resume(home.navigationPackage());
            home.onBackPressed();
        });
        if(Build.VERSION.SDK_INT>=23)
            link("地图圆角与全屏按钮",home.mapOverlay.allowed()?"已允许轻途显示悬浮窗":"允许轻途显示悬浮窗",84,()->{
                try{
                    home.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.fromParts("package",home.getPackageName(),null)));
                }catch(RuntimeException unavailable){
                    home.toast("请在系统设置中允许轻途桌面显示悬浮窗");
                }
            });
        if(!three && supportsMapCrop())
            toggle("分屏保持全屏字号","分屏只显示地图，展开后可操作",prefs,AmapLink.CROP_PREF,true,84);
        start("导航卡片");
        toggle("巡航路名",three?"在日期下方显示当前道路":"巡航时用当前道路名称替换日期",prefs,"nav_road",true,108);
        toggle("红绿灯倒计时","高德提供秒数时显示，地图已有倒计时可关闭",prefs,"nav_countdown",false,108);
    }

    private void music(){
        start("音乐与账号");
        Catalog.App selected=application("音乐",54);
        start("内置播放器");
        int index=sourceIndex();
        boolean bluetooth=MusicAccount.BLUETOOTH.equals(SOURCES[index]);
        sourceStrip=choices("播放音源",bluetooth?"请先在系统中连接手机":"切换音源会停止当前播放",
                new String[]{"网易云","QQ 音乐","蓝牙"},
                index,i->{if(i!=sourceIndex())MusicAccount.selectSource(home,SOURCES[i]);});
        if(bluetooth){
            toggle("蓝牙歌名作为歌词显示",null,player,"bluetoothTitleLyrics",false,54);
        }else{
            String title=MusicAccount.NETEASE.equals(SOURCES[index])?"网易云音乐账号":"QQ 音乐账号";
            account=link(title,accountLabel(),54,()->MusicAccount.manage(home));
            choices("播放音质","下一首生效",new String[]{"128k","192k","320k","无损"},
                    indexOfQuality(),i->player.edit().putString("quality",QUALITIES[i]).apply());
            choices("每批歌曲数",MusicAccount.NETEASE.equals(SOURCES[index])?"私人 FM 和心动播放":"私人 FM 和雷达模式",new String[]{"10 首","20 首","30 首","50 首"},
                    indexOfCount(),i->player.edit().putInt("fmCount",COUNTS[i]).apply());
            if(MusicAccount.legacyAudio())
                toggle("强制播放","手动点播被拒时仍尝试出声，可能与其他音源同时播放",
                        player,MusicAccount.FORCE_MEDIA,true,68);
        }
        toggle("桌面启动时自动续播","关闭后仅恢复上次队列",player,"autoPlay",false,59);
        toggle("音乐页保持常亮",null,player,"screen",false,54);
        link("音频诊断","查看播放状态",54,()->MusicAccount.audioStatus(home));
        link("停止播放","",54,()->MusicAccount.stop(home));

        String pkg=selected==null?"":selected.component.getPackageName();
        if(MusicLink.PACKAGE.equals(pkg) || MusicLink.BRIDGE.equals(pkg)){
            start("独立播放器");
            if(MusicLink.BRIDGE.equals(pkg)){
                link("歌词同步","使用说明",72,home::bridgeHelp);
            }else{
                link("本地歌词","选择 LRC 文件",72,home.local::configure);
            }
            link("歌名显示","通知使用权",72,()->MusicLink.configure(home));
        }
    }

    private int indexOfQuality(){
        String quality=player.getString("quality","exhigh");
        for(int i=0;i<QUALITIES.length;i++)if(QUALITIES[i].equals(quality))return i;
        return 2;
    }
    private int indexOfCount(){
        int count=player.getInt("fmCount",20);
        for(int i=0;i<COUNTS.length;i++)if(COUNTS[i]==count)return i;
        return 1;
    }

    private String accountLabel(){return MusicAccount.signedIn(home)?"已登录":"扫码登录";}
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused && account!=null)account.setText(accountLabel());
    }

    private void system(){
        start("设备");
        link("快捷控制","连接、音量和亮度",98,home::controls);
        link("系统设置","打开 Android 设置",98,()->{
            try{home.startActivity(new Intent(Settings.ACTION_SETTINGS));}
            catch(RuntimeException unavailable){home.toast("无法打开系统设置");}
        });
        // Keep a way to revoke access after switching away from the legacy external player.
        if(home.getPackageManager().getComponentEnabledSetting(new android.content.ComponentName(
                home,MusicLink.class.getName()+"$Notices"))==PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            link("独立播放器通知使用权","管理授权",78,()->MusicLink.configure(home));
        start("工具与帮助");
        link("轻途管家","应用与进程管理",98,()->home.launchApp(home.catalog.module(Catalog.MANAGER)));
        link("使用说明","桌面操作与地图连接",98,home::guide);
    }

    private int px(float n){return Math.round(n*unit);}
    private GradientDrawable tile(int color,int radius){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);d.setCornerRadius(px(radius));
        return d;
    }
    private void clickable(View v,int color,Runnable click){
        StateListDrawable bg=new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed},tile(pressed,16));
        bg.addState(new int[]{android.R.attr.state_focused},tile(pressed,16));
        bg.addState(new int[0],tile(color,16));
        v.setBackground(bg);
        v.setOnClickListener(button->click.run());
    }
    private LinearLayout column(){
        LinearLayout l=new LinearLayout(home);l.setOrientation(VERTICAL);return l;
    }
    private LinearLayout row(){
        LinearLayout l=new LinearLayout(home);
        l.setOrientation(HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private TextView text(String title,int size,int color){
        TextView t=new TextView(home);
        t.setText(title);t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        t.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        return t;
    }
    private void heading(String label,String note){
        LinearLayout header=row();
        LayoutParams lp=new LayoutParams(-1,px(36));
        lp.bottomMargin=px(4);
        if(body.getChildCount()!=0)lp.topMargin=px(8);
        header.setPadding(px(8),0,px(8),0);
        header.addView(text(label,20,accent));
        if(note!=null){
            TextView description=text(note,16,soft);
            description.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
            header.addView(description,new LayoutParams(0,-1,1));
        }
        body.addView(header,lp);
    }
    private void start(String label){
        heading(label,null);
        group=column();group.setBackground(tile(surface,22));
        body.addView(group,-1,-2);
    }
    private LinearLayout entry(String title,String note,int height){
        if(group.getChildCount()>0){
            View line=new View(home);line.setBackgroundColor(divider);
            LayoutParams lp=new LayoutParams(-1,1);
            lp.leftMargin=lp.rightMargin=px(25);
            group.addView(line,lp);
        }
        LinearLayout item=row();
        item.setPadding(px(25),0,px(23),0);
        group.addView(item,-1,px(height));
        if(note==null)item.addView(text(title,21,ink),new LayoutParams(0,-1,1));
        else {
            LinearLayout labels=column();
            labels.addView(text(title,21,ink),-1,px(28));
            labels.addView(text(note,15,soft),-1,px(21));
            item.addView(labels,new LayoutParams(0,-2,1));
        }
        return item;
    }
    private void icon(LinearLayout item,Catalog.App app){
        Bitmap b=home.catalog.icon(app);
        if(b==null)return;
        ImageView iv=new ImageView(home);
        iv.setImageBitmap(b);
        LayoutParams lp=new LayoutParams(px(40),px(40));lp.rightMargin=px(12);
        item.addView(iv,lp);
    }
    private void arrow(LinearLayout item,Runnable action){
        TextView indicator=text("›",29,soft);
        indicator.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        item.addView(indicator,px(33),-1);
        clickable(item,Color.TRANSPARENT,action);
    }
    private TextView value(LinearLayout item,String title){
        TextView t=text(title,19,soft);
        t.setMaxWidth(px(425));
        item.addView(t,-2,-1);
        return t;
    }
    private TextView link(String title,String right,int height,Runnable action){
        LinearLayout item=entry(title,null,height);
        TextView t=value(item,right);
        arrow(item,action);
        return t;
    }
    private Catalog.App application(String role,int height){
        Catalog.App app=home.catalog.role(role);
        LinearLayout item=entry("音乐".equals(role)?"默认播放器":"导航应用",null,height);
        icon(item,app);
        value(item,app==null?"选择应用":home.catalog.internal(app.component)?"内置音乐":app.name);
        arrow(item,()->home.pick(role,-1));
        return app;
    }
    private void toggle(String title,String note,SharedPreferences settings,String key,boolean fallback,int height){
        LinearLayout item=entry(title,note,height);
        FrameLayout track=new FrameLayout(home);
        View thumb=new View(home);
        thumb.setBackground(tile(Color.WHITE,14));
        track.addView(thumb,px(26),px(26));
        item.addView(track,px(58),px(34));
        Runnable update=()->{
            boolean checked=settings.getBoolean(key,fallback);
            track.setBackground(tile(checked?BLUE:day?0xffa0b2c8:0xff435974,17));
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)thumb.getLayoutParams();
            lp.gravity=(checked?Gravity.RIGHT:Gravity.LEFT)|Gravity.CENTER_VERTICAL;
            lp.leftMargin=lp.rightMargin=px(4);
            thumb.setLayoutParams(lp);
            item.setContentDescription(title+(checked?"，已打开":"，已关闭"));
        };
        update.run();
        clickable(item,Color.TRANSPARENT,()->{
            settings.edit().putBoolean(key,!settings.getBoolean(key,fallback)).apply();
            update.run();
            if(settings==prefs)home.board.redrawTop();
        });
    }
    private interface Selection {void choose(int index);}
    private LinearLayout choices(String title,String note,String[] names,int selected,Selection action){
        LinearLayout item=entry(title,note,59);
        LinearLayout strip=row();
        strip.setBackground(tile(well,15));
        strip.setPadding(px(3),px(3),px(3),px(3));
        item.addView(strip,px(425),px(49));
        for(int i=0;i<names.length;i++){
            TextView option=text(names[i],18,soft);option.setGravity(Gravity.CENTER);
            strip.addView(option,new LayoutParams(0,-1,1));
            final int index=i;
            option.setOnClickListener(v->{
                action.choose(index);
                // Source changes are confirmed by PlaybackService, including a stop from Bluetooth.
                if(strip!=sourceStrip)highlight(strip,index);
            });
        }
        highlight(strip,selected);
        return strip;
    }
    private void highlight(LinearLayout strip,int index){
        for(int i=0;i<strip.getChildCount();i++){
            TextView child=(TextView)strip.getChildAt(i);
            child.setSelected(index==i);child.setTextColor(index==i?Color.WHITE:soft);
            child.setBackground(index==i?tile(BLUE,13):null);
        }
    }

    /** Simple line icons with no drawable resources or bitmap caches. */
    private final class Symbol extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF rect=new RectF();
        final int icon;
        Symbol(int icon,int tint){
            super(home);
            this.icon=icon;
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.4f);
            p.setColor(tint);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        }
        @Override protected void onDraw(Canvas c){
            c.translate(getWidth()/2f,getHeight()/2f);
            c.scale(unit,unit);
            switch(icon){
                case DESKTOP:
                    rect.set(-13,-11,13,11);c.drawRoundRect(rect,4,4,p);
                    c.drawLine(2,-11,2,11,p);c.drawLine(2,0,13,0,p);break;
                case MAP:
                    c.drawLine(-12,-1,13,-12,p);c.drawLine(13,-12,3,13,p);
                    c.drawLine(3,13,-1,3,p);c.drawLine(-1,3,-12,-1,p);break;
                case MUSIC:
                    c.drawLine(-6,8,-6,-9,p);c.drawLine(-6,-9,11,-12,p);c.drawLine(11,-12,11,5,p);
                    c.drawCircle(-10,8,4,p);c.drawCircle(7,5,4,p);break;
                case QUICK:
                    for(int i=-1;i<=1;i++){
                        int y=i*9,x=i==0?6:-5;
                        c.drawLine(-13,y,x-4,y,p);c.drawCircle(x,y,3.3f,p);c.drawLine(x+4,y,13,y,p);
                    }
                    break;
                case SYSTEM:
                    c.drawCircle(0,0,10,p);c.drawCircle(0,0,3.5f,p);
                    for(int i=0;i<8;i++){c.drawLine(10,0,13,0,p);c.rotate(45);}
            }
        }
    }

    /** Tiny schematic of the real home layout. Automatic mode shows both palettes. */
    private final class Preview extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF r=new RectF();
        final int mode;
        Preview(int mode){
            super(home);
            this.mode=mode;
            setSelected(prefs.getInt("theme",0)==mode);
            setContentDescription(THEMES[mode]+"主题");
            setOnClickListener(v->{
                if(isSelected())return;
                prefs.edit().putInt("theme",mode).apply();
                if(mode==2){
                    home.daylight.update();
                    home.map.resetDaylightQuery();
                    home.map.requestDaylight();
                }else home.daylight.resetMap();
                home.board.refreshClock();
                refresh();
            });
        }
        void box(Canvas c,float x,float y,float w,float h,float radius,int color){
            p.setColor(color);r.set(x,y,x+w,y+h);c.drawRoundRect(r,radius,radius,p);
        }
        void palette(Canvas c,float width,boolean bright){
            boolean three=prefs.getBoolean(AmapLink.THREE_PREF,true);
            float w=width-32,cut=three?(w-28)*.41f+7:w*.63f;
            box(c,16,15,w,101,12,bright?0xffdae6f7:0xff0b1425);
            box(c,24,23,cut-7,85,8,bright?0xffb1d8f6:0xff234573);
            p.setStrokeWidth(5);p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(bright?0xff397afa:0xff79aeff);
            float x=24+(cut-7)*.42f;
            c.drawLine(x,90,x,61,p);c.drawLine(x,61,x+29,61,p);c.drawLine(x+29,61,x+29,39,p);
            p.setColor(Color.WHITE);c.drawCircle(x,90,6,p);
            float col=23+cut,side=w-cut-15;
            if(three){
                side=(side-6)/2;
                box(c,col,23,side,85,8,bright?0xfff4faff:0xff325686);
                box(c,col+side*.24f,35,side*.52f,6,2,bright?0xff345d8c:0xffe4f3ff);
                for(int j=0;j<3;j++){
                    p.setColor(bright?0xff6c95c6:0xffbdd7fb);
                    c.drawCircle(col+side*.26f,56+j*18,3.5f,p);
                    box(c,col+side*.44f,54+j*18,side*.32f,4,2,p.getColor());
                }
                col+=side+6;
                box(c,col,23,side,85,8,bright?0xfff8f4ff:0xff443657);
                p.setColor(0xff181628);c.drawCircle(col+side/2,49,15,p);
                p.setColor(0xffff8398);c.drawCircle(col+side/2,49,6,p);
                box(c,col+side*.19f,73,side*.62f,3,1,bright?0xff758396:0xffcedbf1);
                for(int j=1;j<=3;j++)c.drawCircle(col+side*j/4,92,j==2?5:2.5f,p);
                return;
            }
            box(c,col,23,side,34,8,bright?0xfff4faff:0xff325686);
            box(c,col,63,side,45,8,bright?0xfff8f4ff:0xff443657);
            for(int i=1;i<=3;i++){
                p.setColor(bright?0xff6c95c6:0xffbdd7fb);
                c.drawCircle(col+side*i/4,40,3.5f,p);
            }
            p.setColor(0xffff8398);c.drawCircle(col+side*.34f,85,9,p);
            box(c,col+side*.58f,81,side*.27f,3,1,bright?0xff758396:0xffcedbf1);
            box(c,col+side*.58f,88,side*.18f,3,1,bright?0xff758396:0xffcedbf1);
        }
        @Override protected void onDraw(Canvas c){
            c.scale(unit,unit);
            float w=getWidth()/unit,h=getHeight()/unit;
            boolean selected=isSelected();
            box(c,0,0,w,h,20,isPressed()?pressed:surface);
            palette(c,w,mode==1);
            if(mode==2){
                c.save();c.clipRect(w/2,0,w,h);palette(c,w,true);c.restore();
            }
            if(selected){
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3);
                box(c,1.5f,1.5f,w-3,h-3,19,BLUE);
                p.setStyle(Paint.Style.FILL);
            }
            float y=(116+h)/2;
            p.setTextSize(21);p.setColor(ink);
            c.drawText(THEMES[mode],22,y-(p.ascent()+p.descent())/2,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);
            p.setColor(selected?BLUE:soft);
            c.drawCircle(w-31,y,10,p);
            p.setStyle(Paint.Style.FILL);
            if(selected)c.drawCircle(w-31,y,6,p);
        }
    }
}
