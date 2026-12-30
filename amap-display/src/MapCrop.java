package floatapp;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.*;
import android.os.Build;
import android.view.*;
import android.widget.FrameLayout;
import android.util.Log;

/** Optional, single-window viewport for the supplied AMap build. Called on the UI thread. */
public final class MapCrop {
    private static final String TAG="MapCrop";
    private static int renderWidth,renderHeight;
    private static boolean guiding;

    public static void mode(Intent i) {
        boolean crop=Build.VERSION.SDK_INT>=19 && i.getIntExtra("lr_crop",0)==1;
        renderWidth=crop?i.getIntExtra("lr_width",0):0;
        renderHeight=crop?i.getIntExtra("lr_height",0):0;
        guiding=crop && i.getIntExtra("lr_guide",0)==1;
    }
    private static SurfaceHolder.Callback owner(View v){
        if(v instanceof SurfaceHolder.Callback)return (SurfaceHolder.Callback)v;
        Context c=v.getContext();
        for(int i=0;i<6;i++){
            if(c instanceof SurfaceHolder.Callback)return (SurfaceHolder.Callback)c;
            if(!(c instanceof ContextWrapper))break;
            c=((ContextWrapper)c).getBaseContext();
        }
        return null;
    }

    // Called immediately before addView or updateViewLayout. Never enlarge the touch window.
    public static void apply(FrameLayout f,WindowManager.LayoutParams lp) {
        if(f.getChildCount()!=2)return;
        int w=renderWidth,h=renderHeight;
        boolean enabled=w>0 && h>0 && lp.width>0 && lp.height>0 && lp.width<=w && lp.height<=h;
        if(enabled){
            Point size=new Point();
            ((WindowManager)f.getContext().getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealSize(size);
            enabled=w<=size.x && h<=size.y && w<=2L*lp.width && h<=2L*lp.height;
        }
        if(f.getChildAt(0) instanceof SurfaceView) {
            // Keep AMap's unmodified SurfaceView path for nonparticipating desktops and devices.
            if(!enabled || f.getWindowToken()!=null || !(f.getChildAt(1) instanceof SurfaceView)) return;
            SurfaceView map=(SurfaceView)f.getChildAt(0);
            SurfaceView ui=(SurfaceView)f.getChildAt(1);
            SurfaceHolder.Callback mapOwner=owner(map),uiOwner=owner(ui);
            if(mapOwner==null || uiOwner==null)return;
            Layer base=new Layer(map,mapOwner,false);
            Layer controls=new Layer(ui,uiOwner,true);
            lp.flags|=WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
            f.removeAllViews();
            f.addView(base);
            f.addView(controls);
        }
        if(!(f.getChildAt(0) instanceof Layer) || !(f.getChildAt(1) instanceof Layer))return;
        if(!enabled){w=lp.width;h=lp.height;}
        boolean cropped=w>lp.width;
        int left=-(w-lp.width)/2,top=-(h-lp.height)/2;
        if(cropped && guiding){
            // This 9.1 layout offsets the car to the right next to its own guidance
            // panel. Measured 162 px at 1169 x 672. Never pan past the actual image.
            int shift=Math.round(162f*Math.min(w/1169f,h/672f));
            left=Math.max(lp.width-w,left-shift);
        }
        for(int i=0;i<2;i++){
            Layer layer=(Layer)f.getChildAt(i);
            FrameLayout.LayoutParams old=(FrameLayout.LayoutParams)layer.getLayoutParams();
            if(old.width!=w || old.height!=h || old.leftMargin!=left || old.topMargin!=top){
                FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(w,h,Gravity.TOP|Gravity.LEFT);
                p.leftMargin=left;
                p.topMargin=top;
                layer.setLayoutParams(p);
            }
            if(i==1)layer.hideControls(cropped);
        }
    }

    // TextureView lets Android clip both producers together on API 19. No bitmap copies,
    // second map engine, polling or frame processing. The original views stay detached.
    @SuppressWarnings("deprecation")
    static final class Layer extends TextureView implements TextureView.SurfaceTextureListener, SurfaceHolder {
        final SurfaceView original;
        final SurfaceHolder.Callback callback;
        final boolean ui;
        final Rect rect=new Rect();
        Surface surface;
        boolean controlsHidden,creating;
        Layer(SurfaceView v,SurfaceHolder.Callback cb,boolean ui) {
            super(v.getContext()); original=v; this.ui=ui; callback=cb;
            setOpaque(!ui);
            setSurfaceTextureListener(this);
        }
        void hideControls(boolean hide) {
            if(hide==controlsHidden)return;
            controlsHidden=hide;
            // Keep consuming UI buffers so expansion doesn't require restarting the renderer.
            // Unlike View.setAlpha(0) this leaves the TextureView attached and drawing.
            Paint blend=new Paint();
            blend.setAlpha(hide?0:255);
            setLayerPaint(blend);
            invalidate();
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            return ui && (controlsHidden || original.dispatchTouchEvent(e));
        }
        private void layoutOriginal(int w,int h){
            rect.set(0,0,w,h);
            original.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
            original.layout(0,0,w,h);
        }
        public void onSurfaceTextureAvailable(SurfaceTexture st,int w,int h){
            Log.i(TAG,"available "+ui+" "+w+"x"+h);
            layoutOriginal(w,h);
            surface=new Surface(st);
            creating=true;
            try{callback.surfaceCreated(this);}finally{creating=false;}
            callback.surfaceChanged(this,PixelFormat.RGBA_8888,w,h);
        }
        public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h){
            Log.i(TAG,"resize "+ui+" "+w+"x"+h);
            layoutOriginal(w,h);
            callback.surfaceChanged(this,PixelFormat.RGBA_8888,w,h);
        }
        public boolean onSurfaceTextureDestroyed(SurfaceTexture st){
            Log.d(TAG,"destroy "+ui);
            if(surface!=null){
                callback.surfaceDestroyed(this);
                surface.release();
                surface=null;
            }
            return true;
        }
        public void onSurfaceTextureUpdated(SurfaceTexture st){}
        public Surface getSurface(){return surface;}
        public Rect getSurfaceFrame(){return rect;}
        public void addCallback(Callback cb){}
        public void removeCallback(Callback cb){}
        public boolean isCreating(){return creating;}
        public void setType(int t){}
        public void setFixedSize(int w,int h){}
        public void setSizeFromLayout(){}
        public void setFormat(int f){}
        public Canvas lockCanvas(){return surface.lockCanvas(null);}
        public Canvas lockCanvas(Rect r){return surface.lockCanvas(r);}
        public void unlockCanvasAndPost(Canvas canvas){surface.unlockCanvasAndPost(canvas);}
    }
}
