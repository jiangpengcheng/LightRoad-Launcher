package cn.lightroad.home;

import android.graphics.*;

/** Same rail and touch targets on the home, grid and embedded pages. */
final class Dock {
    static final int FULL=7, QUICK=24;
    private static final int WHITE=0xfff8fbff;
    private static final int[] DOCK={0xff397afa,0xfff55472,0xff16b996,0xff33435a,0xff24334b};
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final RectF rect=new RectF();
    private final RectF[] hits=new RectF[8];
    Dock(){for(int i=0;i<hits.length;i++)hits[i]=new RectF();}
    int hit(float x,float y,int page) {
        if(x<0||x>=106)return -1;
        if(y<=32)return QUICK;
        for(int i=0;i<5;i++)if(hits[i].contains(x,y))return i;
        return page<=0 && hits[FULL].contains(x,y)?FULL:-1;
    }
    private void box(Canvas c,float l,float t,float x,float y,float rad,int color) {
        rect.set(l,t,x,y);p.setColor(color);c.drawRoundRect(rect,rad,rad,p);
    }
    private void dot(Canvas c,float x,float y,float radius,int color) {
        p.setColor(color);c.drawCircle(x,y,radius,p);
    }
    private void shape(Canvas c,int color,float... xy) {
        path.reset();path.moveTo(xy[0],xy[1]);
        for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);
        path.close();p.setColor(color);c.drawPath(path,p);
    }
    private void image(Canvas c,Bitmap icon,float x,float y,float size) {
        rect.set(x-size/2,y-size/2,x+size/2,y+size/2);
        p.setFilterBitmap(true);p.setColor(WHITE);
        c.drawBitmap(icon,null,rect,p);
    }

    void draw(Canvas c,float h,int page,int down,boolean expanded,boolean light,QuickPanel quick,Catalog catalog,Catalog.App[] shortcuts) {
        quick.draw(c,53,16,light);
        float x=53;
        for(int i=0;i<5;i++){
            float y=72+i*(h-138)/5;
            hits[i].set(x-43,y-43,x+43,y+43);
            if(i<3) {
                Bitmap icon=catalog.icon(shortcuts[i]);
                if(icon!=null){
                    if(down==i)box(c,x-37,y-37,x+37,y+37,20,0xff294474);
                    image(c,icon,x,y,63);
                    continue;
                }
            }
            box(c,x-29,y-29,x+29,y+29,18,down==i?0xff78afff:DOCK[i]);
            c.save();c.translate(x,y);
            switch(i){
                case 0:shape(c,WHITE,14,-16,6,17,-2,4,-17,-2);break;
                case 1:
                    dot(c,-9,10,6,WHITE);dot(c,9,6,6,WHITE);
                    shape(c,WHITE,-7,10,-7,-11,13,-16,13,6,9,6,9,-8,-3,-5,-3,10);break;
                case 2:
                    shape(c,WHITE,-16,-12,-9,-16,-3,-6,-7,-2,-3,4,3,8,7,3,16,9,13,16,6,16,-4,11,-12,3,-16,-6);break;
                case 3:
                    for(int j=0;j<8;j++){box(c,-3,-17,3,-10,1,WHITE);c.rotate(45);}
                    dot(c,0,0,13,WHITE);dot(c,0,0,6,DOCK[i]);break;
                case 4:
                    if(page!=0)shape(c,WHITE,-18,-1,0,-17,18,-1,14,-1,14,15,4,15,4,3,-4,3,-4,15,-14,15,-14,-1);
                    else for(int j=0;j<4;j++){box(c,2,2,15,15,4,WHITE);c.rotate(90);}break;
            }
            c.restore();
        }
        // Stay entirely to the left of the external, touchable map window.
        if(page<0) {
            float y=h-66;
            hits[FULL].set(4,y-49,102,y+49);
            box(c,x-30,y-30,x+30,y+30,18,down==FULL?0xff78afff:0xff33435a);
            c.save();c.translate(x,y);
            for(int j=0;j<4;j++){box(c,2,2,15,15,4,WHITE);c.rotate(90);}
            c.restore();
            return;
        }
        if(page!=0)return;
        float y=h-66;
        hits[FULL].set(4,y-49,102,y+49);
        box(c,x-31,y-31,x+31,y+31,19,down==FULL?0xff87bcff:expanded?0xff225ebf:0xff3575f5);
        c.save();c.translate(x,y);
        p.setStrokeWidth(3.6f);p.setStrokeCap(Paint.Cap.ROUND);p.setColor(WHITE);
        for(int i=0;i<4;i++){
            int a=expanded?5:14,b=expanded?15:4;
            c.drawLine(a,a,b,a,p);c.drawLine(a,a,a,b,p);c.rotate(90);
        }
        p.setStrokeCap(Paint.Cap.BUTT);p.setStrokeWidth(0);
        c.restore();
    }

}
