package cn.lightroad.fixture;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** A fixed synthetic scene to detect clipping, bad offsets and stale windows. */
final class RouteView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private static final int WHITE=0xffffffff, INK=0xff536577, BORDER=0xffcbd7dd;

    RouteView(Context context){
        super(context);
        // Old GPU canvas versions lack clipPath.
        setLayerType(LAYER_TYPE_SOFTWARE,null);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setTextAlign(Paint.Align.CENTER);
    }
    private void line(Canvas c,int color,float width){
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        c.drawPath(path,paint);
        paint.setStyle(Paint.Style.FILL);
    }
    private void road(Canvas c,int width,int fill,float... xy){
        path.reset();path.moveTo(xy[0],xy[1]);
        for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);
        line(c,BORDER,width+3);
        line(c,fill,width);
    }
    private void rect(Canvas c,float x,float y,float w,float h,float radius,int fill){
        paint.setColor(fill);
        c.drawRoundRect(new RectF(x,y,x+w,y+h),radius,radius,paint);
    }
    private void label(Canvas c,String title,float x,float y,int size,int color){
        paint.setColor(color);
        paint.setTextSize(size);
        c.drawText(title,x,y-(paint.ascent()+paint.descent())/2,paint);
    }
    private void point(Canvas c,float x,float y,float r,int color){
        paint.setColor(color);c.drawCircle(x,y,r,paint);
    }
    @Override protected void onDraw(Canvas c){
        c.scale(getWidth()/740f,getHeight()/677f);
        path.reset();
        path.addRoundRect(new RectF(0,0,740,677),26,26,Path.Direction.CW);
        c.clipPath(path);
        c.drawColor(0xffe8eef3);
        for(int i=0;i<740;i+=82)for(int j=0;j<680;j+=70){
            rect(c,i+4,j+5,73,60,8,0xffdee6ec);
            rect(c,i+11,j+11,36,47,5,0xffe8edf2);
        }
        rect(c,383,297,140,127,15,0xffb8e5ca);
        rect(c,99,46,160,132,13,0xffb6e1c8);
        rect(c,87,482,168,131,18,0xffc4e8ce);
        rect(c,631,14,113,160,15,0xffbae6d3);
        for(int x=82;x<740;x+=164)road(c,8,WHITE,x,-5,x,680);
        for(int y=57;y<680;y+=140)road(c,9,WHITE,-5,y,745,y);
        path.reset();path.moveTo(28,-70);
        path.cubicTo(40,140,218,208,190,353);
        path.cubicTo(164,490,-30,589,40,720);
        line(c,0xff9ed7c3,110);line(c,0xff9ad1f0,86);
        road(c,17,WHITE,-10,134,148,134,196,170,740,170);
        road(c,16,WHITE,282,-5,282,376,233,472,233,690);
        road(c,16,WHITE,509,-5,509,110,548,170,548,690);
        road(c,18,WHITE,640,-10,640,322,716,410,755,436);
        road(c,22,WHITE,-14,590,99,545,176,500,275,478,755,478);
        road(c,27,0xffffe6a1,-5,275,746,275);
        road(c,20,WHITE,370,-5,370,690);

        label(c,"北岸公园",186,92,18,0xff3f8b6a);
        label(c,"湖心街",293,274,16,INK);
        label(c,"绿洲广场",454,356,18,0xff367f60);
        label(c,"环城南路",531,478,18,INK);
        label(c,"滨河路",188,557,16,0xff3c865f);
        label(c,"科创园",645,583,18,INK);
        label(c,"中央车站",660,122,18,INK);
        label(c,"东街",469,170,16,INK);
        label(c,"清溪河",105,330,18,0xff377eae);
        c.save();c.rotate(-90,370,560);label(c,"中山大道",370,560,17,INK);c.restore();
        path.reset();path.moveTo(370,432);
        path.lineTo(370,297);path.quadTo(370,275,392,275);
        path.lineTo(526,275);path.quadTo(548,275,548,253);
        path.lineTo(548,191);path.quadTo(548,170,569,170);path.lineTo(656,170);
        line(c,WHITE,21);line(c,0xff225abf,16);line(c,0xff3984fa,11);
        path.reset();path.moveTo(370,340);path.lineTo(370,297);
        path.quadTo(370,275,392,275);path.lineTo(430,275);
        line(c,0xff143e79,12);line(c,WHITE,8);
        path.reset();path.moveTo(448,275);path.lineTo(426,261);path.lineTo(426,289);path.close();
        paint.setColor(WHITE);c.drawPath(path,paint);
        point(c,656,170,17,WHITE);point(c,656,170,13,0xffee5c65);point(c,656,170,5,WHITE);
        point(c,370,432,51,0x29488afa);point(c,370,432,30,WHITE);point(c,370,432,26,0xff245cdb);
        path.reset();path.moveTo(370,412);path.lineTo(355,447);path.lineTo(370,440);path.lineTo(385,447);path.close();
        paint.setColor(WHITE);c.drawPath(path,paint);
        rect(c,236,22,268,48,24,0xf21a344f);
        point(c,264,46,6,0xffffc15e);
        label(c,"协议测试 · 模拟路线",382,46,21,WHITE);
    }
}
