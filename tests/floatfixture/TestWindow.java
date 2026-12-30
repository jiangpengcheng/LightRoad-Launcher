package cn.lightroad.fixture;

import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;

public final class TestWindow extends Service {
    private RouteView panel;
    private final Handler timer=new Handler();
    private final Runnable expire=()->stopSelf();
    @Override public IBinder onBind(Intent ignored){return null;}

    @Override public int onStartCommand(Intent intent,int flags,int id){
        WindowManager wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        LayoutParams bounds=new LayoutParams(intent.getIntExtra("width",1),
                intent.getIntExtra("height",1),LayoutParams.TYPE_PHONE,
                LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        bounds.x=intent.getIntExtra("x",0);
        bounds.y=intent.getIntExtra("y",0);
        bounds.gravity=Gravity.TOP|Gravity.LEFT;
        boolean first=panel==null;
        if(first){
            panel=new RouteView(this);
            // A touchable map can intercept a tap even when the arrow is drawn above it.
            panel.setOnTouchListener((view,event)->{
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN)
                    Log.i(Commands.TAG,"ACTION_DOWN x="+Math.round(event.getRawX())
                            +" y="+Math.round(event.getRawY()));
                return true;
            });
            wm.addView(panel,bounds);
            timer.postDelayed(expire,120000);
        }else wm.updateViewLayout(panel,bounds);
        Log.i(Commands.TAG,(first?"attached ":"updated ")+bounds.width+"x"+bounds.height+" at "+bounds.x+","+bounds.y);
        return START_NOT_STICKY;
    }

    @Override public void onDestroy(){
        timer.removeCallbacks(expire);
        if(panel!=null){
            ((WindowManager)getSystemService(WINDOW_SERVICE)).removeViewImmediate(panel);
            panel=null;
            Log.i(Commands.TAG,"removed");
        }
        super.onDestroy();
    }
}
