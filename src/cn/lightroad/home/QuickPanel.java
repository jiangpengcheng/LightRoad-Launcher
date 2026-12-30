package cn.lightroad.home;

import android.app.Activity;
import android.app.Dialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothProfile;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

/** Event-driven radio indicators. No scan, location access, device names or background service. */
final class QuickPanel extends BroadcastReceiver {
    private static final int UNAVAILABLE=0, OFF=1, TURNING=2, ON=3, CONNECTED=4;
    private static final String[] STATUS={"不可用","已关闭","切换中","已开启","已连接"};
    private final Activity owner;
    private final View dock;
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc=new RectF();
    private final WifiManager wifi;
    private final BluetoothAdapter bt;
    private int wireless,bluetooth;
    private boolean registered;
    private Dialog panel;
    private Tile wifiTile,btTile;
    private float scale;
    private int text,muted,surface,tile,accent;

    QuickPanel(Activity owner,View dock) {
        this.owner=owner;this.dock=dock;
        Context app=owner.getApplicationContext();
        wifi=(WifiManager)app.getSystemService(Context.WIFI_SERVICE);
        BluetoothAdapter adapter=null;
        try { adapter=BluetoothAdapter.getDefaultAdapter(); } catch(RuntimeException ignored) {}
        bt=adapter;
        ink.setStrokeCap(Paint.Cap.ROUND);
    }

    void resume() {
        if(!registered){
            IntentFilter f=new IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION);
            f.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
            f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
            f.addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED);
            owner.registerReceiver(this,f);
            registered=true;
        }
        refresh();
    }
    void pause() {
        dismiss();
        if(registered){owner.unregisterReceiver(this);registered=false;}
    }
    void dismiss() { if(panel!=null)panel.dismiss(); }
    @Override public void onReceive(Context c,Intent i) { if(registered)refresh(); }

    private int wifiState() {
        if(wifi==null)return UNAVAILABLE;
        try {
            switch(wifi.getWifiState()){
                case WifiManager.WIFI_STATE_DISABLED:return OFF;
                case WifiManager.WIFI_STATE_ENABLED:break;
                case WifiManager.WIFI_STATE_UNKNOWN:return UNAVAILABLE;
                default:return TURNING;
            }
        } catch(RuntimeException unavailable){return UNAVAILABLE;}
        try {
            ConnectivityManager cm=(ConnectivityManager)owner.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo info=cm.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
            if(info!=null && info.isConnected())return CONNECTED;
        } catch(RuntimeException ignored){}
        return ON;
    }
    private int btState() {
        if(bt==null)return UNAVAILABLE;
        try {
            switch(bt.getState()){
                case BluetoothAdapter.STATE_OFF:return OFF;
                case BluetoothAdapter.STATE_ON:break;
                default:return TURNING;
            }
        } catch(RuntimeException unavailable){return UNAVAILABLE;}
        try {
            if(bt.getProfileConnectionState(BluetoothProfile.A2DP)==BluetoothProfile.STATE_CONNECTED ||
               bt.getProfileConnectionState(BluetoothProfile.HEADSET)==BluetoothProfile.STATE_CONNECTED)return CONNECTED;
        } catch(RuntimeException ignored){}
        return ON;
    }
    private void refresh() {
        int w=wifiState(),b=btState();
        if(w!=wireless || b!=bluetooth){wireless=w;bluetooth=b;dock.invalidate();}
        if(panel!=null){wifiTile.update(w);btTile.update(b);}
    }
    private static int tint(int state,boolean light) {
        if(state==CONNECTED)return light?0xff02775f:0xff69e7c7;
        if(state>=ON)return light?0xff1852b3:0xffeef6ff;
        return light?0xff758299:0xff8295b0;
    }
    void draw(Canvas c,float x,float y,boolean light) {
        c.save();c.translate(x,y);
        ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(2.3f);
        ink.setColor(tint(wireless,light));
        for(int r=15;r>=5;r-=5){
            arc.set(-20-r,7-r,-20+r,7+r);
            c.drawArc(arc,224,92,false,ink);
        }
        ink.setStrokeWidth(3.5f);c.drawPoint(-20,7,ink);
        ink.setColor(tint(bluetooth,light));ink.setStrokeWidth(2.1f);
        c.drawLine(-2,-6,11,4,ink);
        c.drawLine(-2,6,11,-4,ink);
        c.drawLine(11,-4,5,-9,ink);c.drawLine(11,4,5,9,ink);
        c.drawLine(5,-9,5,9,ink);
        ink.setColor(tint(OFF,light));
        c.drawLine(21,-2,26,3,ink);c.drawLine(26,3,31,-2,ink);
        c.restore();
    }

    private int px(float value){return Math.round(scale*value);}
    private GradientDrawable rounded(int color,int radius){
        GradientDrawable bg=new GradientDrawable();
        bg.setCornerRadius(px(radius));bg.setColor(color);
        return bg;
    }
    private void button(View view,int color){
        StateListDrawable bg=new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed},rounded(0xff6188c6,17));
        bg.addState(new int[0],rounded(color,17));
        view.setBackgroundDrawable(bg);
    }
    private TextView label(String value,int size,int color){
        TextView t=new TextView(panel.getContext());
        t.setText(value);t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        t.setGravity(Gravity.CENTER);t.setSingleLine();
        return t;
    }
    private LinearLayout row(LinearLayout parent,int height){
        LinearLayout r=new LinearLayout(panel.getContext());
        r.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(r,-1,px(height));
        return r;
    }
    private class Tile extends LinearLayout {
        final TextView title,state;
        int last=-1;
        Tile(LinearLayout row,String name,String subtitle){
            super(row.getContext());
            setGravity(Gravity.CENTER);setOrientation(VERTICAL);
            title=label(name,22,text);state=label(subtitle,16,muted);
            addView(title,-1,px(37));addView(state,-1,px(29));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,px(99),1);
            if(row.getChildCount()>0)lp.leftMargin=px(12);
            row.addView(this,lp);button(this,tile);
        }
        void update(int value){
            if(last==value)return;
            last=value;
            state.setText(STATUS[value]);
            title.setTextColor(value>=ON?Color.WHITE:text);
            state.setTextColor(value>=ON?0xffe6f1ff:muted);
            button(this,value>=ON?accent:tile);
        }
    }
    private void message(String msg){Toast.makeText(owner,msg,Toast.LENGTH_SHORT).show();}
    private boolean launch(Intent intent){
        try {owner.startActivity(intent);dismiss();return true;}
        catch(RuntimeException unsupported){return false;}
    }
    private void settings(String action){
        if(!launch(new Intent(action)) && !launch(new Intent(Settings.ACTION_SETTINGS)))
            message("此车机未提供系统设置入口");
    }
    private void toggle(boolean isWifi){
        int s=isWifi?wifiState():btState();
        if(s==TURNING)return;
        if(s!=UNAVAILABLE)try {
            boolean ok=isWifi?wifi.setWifiEnabled(s==OFF):(s==OFF?bt.enable():bt.disable());
            if(ok){refresh();return;}
        }catch(RuntimeException denied){}
        settings(isWifi?Settings.ACTION_WIFI_SETTINGS:Settings.ACTION_BLUETOOTH_SETTINGS);
    }

    // Dragging previews the window brightness. Commit only on release or a key step.
    private static void preview(Window window,float brightness){
        WindowManager.LayoutParams attrs=window.getAttributes();
        attrs.screenBrightness=brightness;window.setAttributes(attrs);
    }
    private void applyBrightness(int level){
        ContentResolver cr=owner.getContentResolver();
        try {
            if(Settings.System.putInt(cr,Settings.System.SCREEN_BRIGHTNESS,level) &&
                    (Settings.System.getInt(cr,Settings.System.SCREEN_BRIGHTNESS_MODE,0)==
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL ||
                     Settings.System.putInt(cr,Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL))){
                preview(owner.getWindow(),-1f);return;
            }
        }catch(RuntimeException denied){}
        preview(owner.getWindow(),level/255f);
        message("系统限制亮度写入，仅调整当前页面");
    }
    private void slider(LinearLayout parent,boolean volume){
        LinearLayout r=row(parent,78);
        TextView name=label(volume?"媒体音量":"屏幕亮度",20,text);
        name.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        name.setOnClickListener(v->settings(volume?Settings.ACTION_SOUND_SETTINGS:Settings.ACTION_DISPLAY_SETTINGS));
        r.addView(name,px(111),-1);
        AudioManager audio=(AudioManager)owner.getSystemService(Context.AUDIO_SERVICE);
        int stream=AudioManager.STREAM_MUSIC;
        int min=volume?0:12;
        int max=0,current=0;
        try {
            if(volume){
                max=audio.getStreamMaxVolume(stream);
                current=audio.getStreamVolume(stream);
            }else{
                float local=owner.getWindow().getAttributes().screenBrightness;
                current=local<0?Settings.System.getInt(owner.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,128)
                        :Math.round(local*255);
                max=255;
            }
        }catch(RuntimeException ignored){max=0;}
        SeekBar seek=new SeekBar(panel.getContext());
        seek.setContentDescription(name.getText());
        // KitKat positions the thumb relative to its intrinsic track height.
        r.addView(seek,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        TextView value=label("—",20,text);r.addView(value,px(92),-1);
        if(max<=min){seek.setEnabled(false);return;}
        seek.setMax(max-min);seek.setProgress(Math.max(0,current-min));
        SeekBar.OnSeekBarChangeListener listener=new SeekBar.OnSeekBarChangeListener(){
            boolean dragging;
            @Override public void onProgressChanged(SeekBar bar,int n,boolean user){
                int level=n+min;
                value.setText(volume?level+" / "+bar.getMax():Math.round(level*100/255f)+"%");
                if(!user)return;
                if(volume){
                    try {audio.setStreamVolume(stream,n,0);}
                    catch(RuntimeException denied){bar.setEnabled(false);message("请通过原车控制调节音量");}
                }else if(panel!=null){
                    preview(panel.getWindow(),level/255f);
                    if(!dragging)applyBrightness(level);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar){dragging=true;}
            @Override public void onStopTrackingTouch(SeekBar bar){
                dragging=false;
                if(!volume)applyBrightness(bar.getProgress()+min);
            }
        };
        seek.setOnSeekBarChangeListener(listener);
        listener.onProgressChanged(seek,seek.getProgress(),false);
        if(volume){
            panel.setVolumeControlStream(stream);
            Runnable readVolume=()->{
                try {seek.setProgress(audio.getStreamVolume(stream));}
                catch(RuntimeException unavailable){seek.setEnabled(false);}
            };
            // Let Android handle the keys. Only sync the thumb after a change.
            panel.setOnKeyListener((dialog,key,event)->{
                if(key==KeyEvent.KEYCODE_VOLUME_DOWN || key==KeyEvent.KEYCODE_VOLUME_UP ||
                        key==KeyEvent.KEYCODE_VOLUME_MUTE){
                    seek.removeCallbacks(readVolume);
                    seek.postDelayed(readVolume,100);
                }
                return false;
            });
        }
    }

    void show(boolean light,Runnable onDismiss) {
        if(panel!=null || owner.isFinishing())return;
        View root=owner.getWindow().getDecorView();
        scale=Math.min(root.getWidth()/1080f,root.getHeight()/576f);
        if(scale<=0)return;
        surface=light?0xfff4f8ff:0xff132238;
        text=light?0xff102344:0xfff7fbff;
        muted=light?0xff52688a:0xffb7cbe4;
        tile=light?0xffe1ebf9:0xff243b59;
        accent=light?0xff215ed0:0xff2a66cc;
        Dialog d=new Dialog(owner,light?android.R.style.Theme_Holo_Light_Dialog_NoActionBar:
                android.R.style.Theme_Holo_Dialog_NoActionBar);
        panel=d;
        LinearLayout body=new LinearLayout(d.getContext());
        body.setOrientation(LinearLayout.VERTICAL);
        body.setBackgroundDrawable(rounded(surface,26));
        body.setPadding(px(29),px(15),px(29),px(22));
        LinearLayout header=row(body,70);
        TextView title=label("快捷控制",27,text);
        title.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        header.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        TextView close=label("收起",19,text);button(close,tile);
        header.addView(close,px(100),px(50));close.setOnClickListener(v->d.dismiss());
        LinearLayout radios=row(body,130);
        wifiTile=new Tile(radios,"Wi-Fi","");
        btTile=new Tile(radios,"蓝牙","");
        wifiTile.setOnClickListener(v->toggle(true));
        btTile.setOnClickListener(v->toggle(false));
        wifiTile.setOnLongClickListener(v->{settings(Settings.ACTION_WIFI_SETTINGS);return true;});
        btTile.setOnLongClickListener(v->{settings(Settings.ACTION_BLUETOOTH_SETTINGS);return true;});
        new Tile(radios,"个人热点","共享设置").setOnClickListener(v->{
            if(!launch(new Intent().setClassName("com.android.settings","com.android.settings.TetherSettings")) &&
               !launch(new Intent().setClassName("com.android.settings","com.android.settings.Settings$TetherSettingsActivity")))
                settings(Settings.ACTION_WIRELESS_SETTINGS);
        });
        new Tile(radios,"系统设置","更多选项").setOnClickListener(v->settings(Settings.ACTION_SETTINGS));
        refresh();
        slider(body,true);slider(body,false);
        TextView hint=label("长按 Wi-Fi 或蓝牙进入设置　·　拖动亮度条切换为手动亮度",16,muted);
        body.addView(hint,-1,px(40));
        d.setContentView(body);d.setCanceledOnTouchOutside(true);
        d.setOnDismissListener(dialog->{
            if(panel==d){panel=null;wifiTile=btTile=null;}
            if(onDismiss!=null)onDismiss.run();
        });
        Window w=d.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setLayout(px(800),WindowManager.LayoutParams.WRAP_CONTENT);
        w.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        WindowManager.LayoutParams p=w.getAttributes();p.y=px(32);w.setAttributes(p);
        w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        d.show();
    }
}
