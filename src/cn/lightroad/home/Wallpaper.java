package cn.lightroad.home;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.*;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import java.io.*;

/** A single small, private background. The original URI is never retained. */
final class Wallpaper {
    static final int PICK=42;
    private static final int LIMIT=8*1024*1024, MAX_W=800, MAX_H=480;
    private final Home home;
    private final File saved;
    private final Paint brush=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF dst=new RectF();
    private Bitmap image;
    private boolean active,busy;

    Wallpaper(Home home){
        this.home=home;
        saved=new File(home.getFilesDir(),"wallpaper.jpg");
    }

    void choose(){
        if(busy){home.toast("正在处理壁纸，请稍候");return;}
        AlertDialog.Builder d=new AlertDialog.Builder(home).setTitle("静态壁纸")
                .setMessage("建议选择横向照片，支持 8 MB、2400 万像素以内的 JPG 和 PNG。轻途会居中裁剪，只保留一张小图。")
                .setNegativeButton("取消",null)
                .setPositiveButton(saved.isFile()?"更换图片":"选择图片",(dialog,i)->{
                    if(Build.VERSION.SDK_INT>=19 && pick(Intent.ACTION_OPEN_DOCUMENT))return;
                    if(!pick(Intent.ACTION_GET_CONTENT))home.toast("未找到本地图片选择器");
                });
        if(saved.isFile())d.setNeutralButton("移除壁纸",(dialog,i)->{
            if(saved.exists() && !saved.delete()){home.toast("暂时无法移除壁纸");return;}
            image=null;
            home.board.backgroundChanged();
        });
        d.show();
    }

    private boolean pick(String action){
        try {
            home.startActivityForResult(new Intent(action).setType("image/*")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),PICK);
            return true;
        }catch(RuntimeException unavailable){return false;}
    }

    void picked(Uri uri){
        if(uri==null)return;
        if(!"content".equals(uri.getScheme()) && !"file".equals(uri.getScheme())){
            home.toast("请选择本地图片");return;
        }
        if(!busy)load(uri);
    }

    void resume(){
        active=true;
        if(image==null && !busy && saved.isFile())load(null);
    }

    void release(){
        active=false;
        // The hardware display list may still hold the last frame.
        if(image!=null){image=null;home.board.backgroundChanged();}
    }

    private void load(Uri uri){
        busy=true;
        int width=home.board.getWidth(),height=home.board.getHeight();
        float aspect=width>0 && height>0?(float)width/height:16f/9f;
        new Thread(()->{
            Bitmap result=null;
            try {
                result=uri==null?decode(saved,true,aspect):prepare(uri,aspect);
            }catch(Exception | OutOfMemoryError ignored){
                // Leave a previously saved background untouched on failed import.
            }
            final Bitmap ready=result;
            home.runOnUiThread(()->{
                busy=false;
                if(!active || home.isFinishing()){
                    if(ready!=null)ready.recycle();
                    return;
                }
                if(ready!=null){
                    image=ready;
                    home.board.backgroundChanged();
                }else if(uri!=null){
                    home.toast("无法加载壁纸，请检查图片格式、大小或文件权限");
                    if(image==null && saved.isFile())load(null);
                }
            });
        },"LightRoad-Wallpaper").start();
    }

    // A provider may return a pipe or different data on each call. Copy once to
    // bounded temporary storage so bounds checking and decoding see the same bytes.
    private Bitmap prepare(Uri uri,float aspect) throws IOException {
        File source=File.createTempFile("wall-",".in",home.getCacheDir());
        Bitmap scaled;
        try {
            try(InputStream in=home.getContentResolver().openInputStream(uri);
                FileOutputStream out=new FileOutputStream(source)){
                if(in==null)throw new IOException();
                byte[] buf=new byte[16384];
                for(int n,total=0;(n=in.read(buf))!=-1;){
                    if(n==0 || (total+=n)>LIMIT)throw new IOException();
                    out.write(buf,0,n);
                }
            }
            scaled=decode(source,false,aspect);
        }finally {source.delete();}

        // Same-directory rename preserves the last valid image even on low storage.
        File tmp=File.createTempFile("wall-",".new",home.getFilesDir());
        try {
            try(FileOutputStream out=new FileOutputStream(tmp)){
                if(!scaled.compress(Bitmap.CompressFormat.JPEG,87,out))throw new IOException();
                out.getFD().sync();
            }
            if(!tmp.renameTo(saved))throw new IOException();
            return scaled;
        }finally {tmp.delete();}
    }

    private static Bitmap decode(File file,boolean cached,float aspect) throws IOException {
        String path=file.getPath();
        BitmapFactory.Options o=new BitmapFactory.Options();
        o.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(path,o);
        int w=o.outWidth,h=o.outHeight;
        boolean jpeg="image/jpeg".equals(o.outMimeType);
        if((!jpeg && !"image/png".equals(o.outMimeType)) || w<1 || h<1 ||
                w>8192 || h>8192 || (long)w*h>24000000L ||
                (cached && (w>MAX_W || h>MAX_H)))throw new IOException();
        // In particular, a translucent PNG may ignore RGB_565 and use four bytes per pixel.
        int sample=1;
        while((long)((w+sample-1)/sample)*((h+sample-1)/sample)>750000 ||
                Math.max(w,h)>1536*sample)sample*=2;
        o.inJustDecodeBounds=false;
        o.inSampleSize=sample;
        o.inPreferredConfig=Bitmap.Config.RGB_565;
        o.inScaled=false;
        int orientation=1;
        if(jpeg && !cached){
            try {orientation=new ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);}
            catch(IOException malformed){/* Missing EXIF is normal for exported images. */}
        }
        Bitmap b=BitmapFactory.decodeFile(path,o);
        if(b==null)throw new IOException();
        if(cached)return b;
        try {return crop(b,aspect,orientation);}
        finally {b.recycle();}
    }

    // Apply EXIF orientation and center crop in one draw, without a rotation bitmap.
    private static Bitmap crop(Bitmap input,float aspect,int orientation){
        int w=Math.max(1,Math.min(MAX_W,Math.round(MAX_H*aspect)));
        int h=Math.max(1,Math.min(MAX_H,Math.round(w/aspect)));
        Bitmap target=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565);
        Canvas c=new Canvas(target);
        c.drawColor(0xff122038);
        float iw=input.getWidth(),ih=input.getHeight();
        boolean swap=orientation>=5 && orientation<=8;
        boolean flip=orientation==2 || orientation==4 || orientation==5 || orientation==7;
        float scale=Math.max(w/(swap?ih:iw),h/(swap?iw:ih));
        Matrix m=new Matrix();
        m.setTranslate(-iw/2,-ih/2);
        if(orientation==3 || orientation==4)m.postRotate(180);
        if(orientation==5 || orientation==6)m.postRotate(90);
        if(orientation==7 || orientation==8)m.postRotate(-90);
        m.postScale(flip?-scale:scale,scale);
        m.postTranslate(w*.5f,h*.5f);
        c.drawBitmap(input,m,new Paint(Paint.FILTER_BITMAP_FLAG|Paint.DITHER_FLAG));
        return target;
    }

    private static void cover(RectF r,Bitmap b,int width,int height){
        float scale=Math.max((float)width/b.getWidth(),(float)height/b.getHeight());
        float x=(width-b.getWidth()*scale)*.5f,y=(height-b.getHeight()*scale)*.5f;
        r.set(x,y,width-x,height-y);
    }

    boolean draw(Canvas c,int width,int height,boolean light){
        if(image==null || width<=0 || height<=0)return false;
        cover(dst,image,width,height);
        c.drawBitmap(image,null,dst,brush);
        c.drawColor(light?0x8ceef5ff:0x88071121);
        return true;
    }
}
