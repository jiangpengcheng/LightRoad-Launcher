package cn.lightroad.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;

/** AMap draws in a separate window. Cover only the four scraps outside the card. */
final class MapCorners {
    private final Home home;
    private final WindowManager wm;
    private final Corner[] corners=new Corner[4];
    private final int[] origin=new int[2];
    private final Paint cut=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int generation;

    MapCorners(Home home){
        this.home=home;
        wm=home.getWindowManager();
        cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
    }

    boolean allowed(){
        return Build.VERSION.SDK_INT<23 || Settings.canDrawOverlays(home);
    }

    void show(Intent intent,Rect bounds){
        if(!allowed()){
            hide();
            home.sendBroadcast(intent);
            return;
        }
        // From Oreo both windows use the same layer. Add ours after AMap's
        // receiver runs. A page change or a newer request cancels this callback.
        if(Build.VERSION.SDK_INT>=26 && corners[0]==null){
            int request=++generation;
            Rect target=new Rect(bounds);
            home.sendOrderedBroadcast(intent,null,new BroadcastReceiver(){
                @Override public void onReceive(Context context,Intent result){
                    if(request==generation && home.resumed)place(target);
                }
            },home.ui,0,null,null);
        }else{
            home.sendBroadcast(intent);
            place(bounds);
        }
    }

    @SuppressWarnings("deprecation")
    private void place(Rect bounds){
        home.board.getLocationOnScreen(origin);
        int side=(int)Math.ceil(home.board.cardRadiusPx());
        int type=Build.VERSION.SDK_INT>=26 ? LayoutParams.TYPE_APPLICATION_OVERLAY
                : LayoutParams.TYPE_SYSTEM_OVERLAY;
        int flags=LayoutParams.FLAG_NOT_TOUCHABLE | LayoutParams.FLAG_NOT_FOCUSABLE
                | LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        try{
            for(int i=0;i<4;i++){
                boolean right=(i&1)!=0, bottom=(i&2)!=0;
                int x=right?bounds.right-side:bounds.left;
                int y=bottom?bounds.bottom-side:bounds.top;
                Corner view=corners[i];
                if(view==null){
                    view=new Corner(right,bottom);
                    LayoutParams p=new LayoutParams(side,side,type,flags,PixelFormat.TRANSLUCENT);
                    p.gravity=Gravity.TOP|Gravity.LEFT;
                    p.x=x;p.y=y;
                    p.setTitle("LightRoad.MapCorner"+i);
                    wm.addView(view,p);
                    corners[i]=view;
                }else{
                    LayoutParams p=(LayoutParams)view.getLayoutParams();
                    if(p.x==x && p.y==y && p.width==side)continue;
                    p.x=x;p.y=y;p.width=p.height=side;
                    wm.updateViewLayout(view,p);
                    view.invalidate();
                }
            }
        }catch(RuntimeException unavailable){
            // A head unit can reject the overlay even after a permission check.
            hide();
            Log.w("MapCorners","Could not display map corners",unavailable);
        }
    }

    void refresh(){
        for(Corner view:corners)if(view!=null)view.invalidate();
    }

    void hide(){
        generation++;
        for(int i=0;i<4;i++){
            Corner view=corners[i];
            if(view==null)continue;
            corners[i]=null;
            try{wm.removeViewImmediate(view);}
            catch(IllegalArgumentException alreadyRemoved){ /* Window was revoked. */ }
        }
    }

    private final class Corner extends View {
        final boolean right,bottom;
        Corner(boolean right,boolean bottom){
            super(home);
            this.right=right;
            this.bottom=bottom;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas c){
            LayoutParams p=(LayoutParams)getLayoutParams();
            c.save();
            c.translate(origin[0]-p.x,origin[1]-p.y);
            home.board.drawBackdrop(c);
            c.restore();
            float r=home.board.cardRadiusPx();
            c.drawCircle(right?getWidth()-r:r,bottom?getHeight()-r:r,r,cut);
        }
    }
}
