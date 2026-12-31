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

/** Small windows above AMap. Only the expand/restore button receives touches. */
final class MapOverlay {
    private final Home home;
    private final WindowManager wm;
    private final Corner[] corners=new Corner[4];
    private MapButton button;
    private final int[] origin=new int[2];
    private final Paint cut=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int generation;

    MapOverlay(Home home){
        this.home=home;
        // An Activity window token can put the button behind AMap in KitKat's
        // input list even when the compositor draws it above the map.
        wm=(WindowManager)home.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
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
        // From Oreo both windows use the same layer. Attach after AMap.
        if(Build.VERSION.SDK_INT>=26 && button==null && corners[0]==null){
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

    private void position(View view,int size,int x,int y,int type,int flags,String title){
        LayoutParams p=(LayoutParams)view.getLayoutParams();
        if(p==null){
            p=new LayoutParams(size,size,type,flags,PixelFormat.TRANSLUCENT);
            p.gravity=Gravity.TOP|Gravity.LEFT;
            p.x=x;p.y=y;
            p.setTitle(title);
            wm.addView(view,p);
        }else if(p.x!=x || p.y!=y || p.width!=size){
            p.x=x;p.y=y;p.width=p.height=size;
            wm.updateViewLayout(view,p);
            view.invalidate();
        }
    }

    @SuppressWarnings("deprecation")
    private void place(Rect bounds){
        home.board.getLocationOnScreen(origin);
        int side=(int)Math.ceil(home.board.cardRadiusPx());
        boolean modern=Build.VERSION.SDK_INT>=26;
        int flags=LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        try{
            for(int i=0;i<4;i++){
                boolean right=(i&1)!=0, bottom=(i&2)!=0;
                int x=right?bounds.right-side:bounds.left;
                int y=bottom?bounds.bottom-side:bounds.top;
                if(corners[i]==null)corners[i]=new Corner(right,bottom);
                position(corners[i],side,x,y,modern?LayoutParams.TYPE_APPLICATION_OVERLAY:LayoutParams.TYPE_SYSTEM_OVERLAY,
                        flags|LayoutParams.FLAG_NOT_TOUCHABLE,"LightRoad.MapCorner"+i);
            }
        }catch(RuntimeException unavailable){
            removeCorners();
            Log.w("MapOverlay","Could not display map corners",unavailable);
        }
        try{
            // KitKat's TYPE_SYSTEM_OVERLAY cannot receive input. Use a touchable
            // layer above AMap's TYPE_PHONE, limited to the button's own bounds.
            int size=home.board.pixels(60),inset=home.board.pixels(16);
            if(button==null)button=new MapButton();
            button.setExpanded(home.board.expanded);
            position(button,size,bounds.left+inset,bounds.bottom-inset-size,
                    modern?LayoutParams.TYPE_APPLICATION_OVERLAY:LayoutParams.TYPE_SYSTEM_ALERT,
                    flags|LayoutParams.FLAG_NOT_TOUCH_MODAL,"LightRoad.MapButton");
        }catch(RuntimeException unavailable){
            remove(button);
            button=null;
            Log.w("MapOverlay","Could not display map button",unavailable);
        }
    }

    void refresh(){
        for(Corner view:corners)if(view!=null)view.invalidate();
    }

    void hide(){
        generation++;
        remove(button);
        button=null;
        removeCorners();
    }

    private void remove(View view){
        if(view==null)return;
        try{wm.removeViewImmediate(view);}
        catch(IllegalArgumentException alreadyRemoved){ /* Window was revoked. */ }
    }

    private void removeCorners(){
        for(int i=0;i<4;i++){
            remove(corners[i]);
            corners[i]=null;
        }
    }

    private final class MapButton extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path corner=new Path();

        MapButton(){
            super(home);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            setOnClickListener(v->{
                if(button==this && home.resumed)home.board.toggleMap();
            });
        }
        void setExpanded(boolean wide){
            int a=wide?6:16,b=wide?17:5;
            corner.reset();
            corner.moveTo(a,b);corner.lineTo(a,a);corner.lineTo(b,a);
            setContentDescription(wide?"还原地图":"展开地图");
            invalidate();
        }
        @Override protected void onDraw(Canvas c){
            c.save();
            c.translate(getWidth()/2f,getHeight()/2f);
            c.scale(getWidth()/60f,getHeight()/60f);
            // Only stroke the glyph so the roads beneath the button remain visible.
            for(int i=0;i<4;i++){
                paint.setColor(0xe6152947);paint.setStrokeWidth(7);
                c.drawPath(corner,paint);
                paint.setColor(isPressed()?0xff74bbff:Color.WHITE);paint.setStrokeWidth(3.8f);
                c.drawPath(corner,paint);
                c.rotate(90);
            }
            c.restore();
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
